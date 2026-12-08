# ADR 0010 — Les distributions des serveurs (lot L8)

## Contexte

Le lot L8 du prompt livre « `server-*`, empaquetage JVM et ART, docs
éditeurs ». À son arrivée : les assemblages `server-java`/`server-kotlin`/
`server-xml` (et le squelette `server-all`) sont TESTÉS en processus
(harnais `testing`), mais aucun n'a de point d'entrée, de découverte des
fournisseurs, de transport autre que stdio/socket, ni d'artefact
distribuable. Quatre limites documentées pointent L8 : assemblage
fournisseurs → serveur, tuyau nommé, empaquetage (JVM + ART), reprise
après crash d'un moteur.

## Options

1. **Un `main()` complet par serveur** (4 copies) — le motif de code-lsp
   (lspjava/lspkotlin/lspxml, chacun son lanceur) : éprouvé, mais la
   colle (CLI, découverte, transports) serait quadruplée — et le prompt
   exige « server-* : assemblage uniquement, aucune logique métier ».
2. **Un module partagé du socle des lanceurs** (`server-common`) : la
   colle vit UNE fois, chaque serveur n'apporte que son nom, ses moteurs
   et trois lignes de `main()`. Coût : une ligne de plus dans la table
   ADR 0001.
3. Pousser la découverte dans `lsp-core` — refusé d'office : l'ADR 0001
   interdit à lsp-core de voir les fournisseurs.

## Décision

**L'option 2** — un module `server-common`, dépendant de
`provider-api`, `provider-file`, `provider-static`, `lsp-core` et
`workspace-model` (table ADR 0001 amendée ci-dessous), qui porte :

- **`DecouverteModeles`** : la chaîne de priorités §6 — fichier Forge
  (`.forge/workspace.json`, priorité 100) > fichier à la main
  (`.forge-lsp.json`, 50) > conventions (mode limité annoncé) > mode
  vide honnête. Sans cache : deux `Files.exists` valent mieux qu'un
  modèle fantôme.
- **`SourceModeleFournisseurs`** : l'adaptateur fournisseur →
  `ModelSource` (ADR 0005) — chargement par le fournisseur, fraîcheur
  par empreinte des fichiers de build (`BuildFilesHash`, l'empreinte
  attendue vit DANS le modèle), surveillance du fichier par le
  fournisseur. La racine se résout paresseusement : `--workspace`
  PRIME, sinon le `rootUri` annoncé à `initialize` (capté par
  `ForgeLspServer.racineAnnoncee`), sinon le répertoire de travail.
- **`LanceurServeur`** : la ligne de commande §9 (`--workspace`,
  `--stdio|--socket|--pipe`, `--max-heap`, `--low-memory`, `--cache-dir`,
  `--log-level`, `--no-k2`, `--aide`, `--version`), les codes de sortie
  0/1/2, la bannière sur STDERR (stdout porte le protocole), le niveau
  JUL, et le branchement du transport. Les moteurs passent en
  **FABRIQUES** (`Map<langage, () -> LanguageEngine>`) : l'instance de
  démarrage en sort, la reprise après crash en sort d'autres.

### Les transports

`stdio` et `socket` existaient (L2). Le **tuyau nommé** (`--pipe`) est
une socket de domaine Unix (AF_UNIX, Java 16+) : l'adaptateur `socket()`
de la JVM ne fournit PAS de flux pour AF_UNIX (`getInputStream` lève
« Not supported ») — le canal bloquant se lit et s'écrit directement
(`FluxEntrantCanal`/`FluxSortantCanal`), et la fermeture du handle
SUPPRIME l'entrée du système de fichiers. Sous Windows, la JVM ne sait
pas ouvrir de socket de domaine : refus honnête à l'ouverture, dégradation
documentée (limites.md) — stdio et socket restent universels.

### La reprise après crash d'un moteur

`EngineRegistry` tient chaque moteur dans un SLOT avec sa fabrique. Un
`onSnapshot` fautif déclenche la reprise : arrêt de l'ancien (au mieux),
recréation par la fabrique, rebranchement du dernier client, renourrissage
par l'instantané FAUTIF (le modèle n'a pas changé : c'est le moteur qui a
brûlé), puis le serveur y REJOUE les didOpen des documents ouverts du
langage (`DocumentStore.openDocuments()`) — sans ce rejeu, le moteur neuf
servirait des diagnostics sur un vide. Sans fabrique (tests, harnais),
l'isolement des lots précédents tient : le serveur survit, le moteur
reste muet.

### L'empaquetage

- **JVM** : miroir du `jarLanceur` de code-lsp — un jar lanceur par
  serveur (contenu exact de l'artefact du module, manifeste `Main-Class`
  + `Class-Path` vers `lib/`) dans une distribution `bin/` + `lib/` +
  `LISEZMOI` + `LICENSE` + `NOTICE`, archivée en
  `build/distributions/<serveur>-<version>.zip`. Les jars de `lib/`
  gardent leurs `META-INF/services` respectifs (pas de fat jar : pas de
  fusion de services à faire). `assemble` produit les distributions ; la
  suite de tests les construit d'abord (les fumées les exigent).
- **ART** : la tâche racine `packsArt` dexe les quatre distributions par
  d8 (`--release --min-api 26`, la combinaison mesurée par l'ADR 0004)
  et les archive en `<serveur>-art-<version>.zip` avec LISEZMOI et
  licences. L'outil d8 vient de `com.android.tools:r8:8.6.27` (Google
  Maven, dépôt filtré, version épinglée, résolution paresseuse) : le pack
  se construit SANS SDK local, sur le runner CI nu ; `android.jar` sert
  de `--lib` quand un SDK existe (désucrage mieux informé). La tâche est
  auto-vérifiée : d8 doit réussir et livrer des dex non vides.

### Les corrections que L8 a prises de face

- **`ModuleInfo` sans paquet** : les 16 `ModuleInfo.kt` (L0) n'avaient
  PAS de déclaration de paquet — 16 classes `ModuleInfo` dans le paquet
  par défaut. La JVM tolère (premier jar du classpath), **d8 non**
  (« Type ModuleInfo is defined multiple times ») : le dexage a révélé
  le défaut. Paquets posés partout.
- **Le routage des notifications de documents** : `didOpen`/`didChange`/
  `didClose`/`didSave` allaient à TOUS les moteurs — dans `server-all`,
  le moteur Kotlin publiait du `kt.syntax` sur les `.java` ouverts. Les
  notifications suivent maintenant la règle des requêtes (ADR 0007) :
  le moteur du LANGAGE du document, sinon silence honnête.
- **`server-all` sans ecj-art** : seul `server-java` embarquait le
  compagnon ECJ ; l'assemblage trois-langages l'a reçu en `runtimeOnly`
  — sans lui, le moteur Java y était muet.

### La table ADR 0001 (amendée)

```
server-common → provider-api, provider-file, provider-static, lsp-core, workspace-model
server-java   → server-common, engine-java, provider-api, provider-file, provider-static, lsp-core, workspace-model, testing
server-kotlin → server-common, engine-kotlin, provider-api, provider-file, provider-static, lsp-core, workspace-model, testing
server-xml    → server-common, engine-xml, provider-api, provider-file, provider-static, lsp-core, workspace-model, testing
server-all    → server-common, engine-java, engine-kotlin, engine-xml, provider-api, provider-file, provider-static, lsp-core, workspace-model, testing
```

`provider-file`/`provider-static` sont des arêtes TRANSITIVES de
`server-common` (la découverte embarque les deux fournisseurs) : la
garde voit le graphe RÉSOLU, la table le décrit tel quel.

## Conséquences

- `java -jar <serveur>.jar` suffit ; les fumées (FumeeDistributionTest,
  un par serveur) le prouvent en SOUS-PROCESSUS : version, usage (code
  2), découverte du modèle par `--workspace`, initialize → didOpen →
  diagnostics publiés → shutdown → exit (code 0). Le harnais
  `ProcessusLsp` (testing) parle JSON-RPC cadré Content-Length en OCTETS
  — la leçon : un lecteur en caractères désynchronise sur un « é »
  multioctet et perd les cadres suivants.
- Les éditeurs ont leur documentation de démarrage (`docs/editeurs/`) :
  VS Code, Neovim, Helix, Emacs, CodeIDE.
- La CI construit les packs ART (`packsArt`) : le runner nu prouve que
  le pack ne dépend d'aucun SDK local.
- Les moteurs qui échouent en REQUÊTE ne sont pas redémarrés (lsp4j
  répond -32603, le serveur survit) : la reprise ne couvre que le crash
  d'`onSnapshot` — la limite est documentée (limites.md).
