# ADR 0007 — Les moteurs possèdent leur adaptateur ; lsp-core route et fusionne (lot L4)

## Contexte

Le lot L2 avait livré le SPI `LanguageEngine` (assemblage, instantanés,
arrêt) et différé DEUX questions au premier moteur (« consigné dans
docs/limites.md ») :

1. **La contribution de capacités** — comment les moteurs déclarent-ils
   leurs capacités LSP dans `initialize` alors que c'est le serveur
   lsp-core qui répond ?
2. **Le routage des requêtes** — `ForgeLspServer` implémente
   `TextDocumentService` : comment une requête `textDocument/completion`
   atteint-elle le moteur du LANGAGE du document ?

Par ailleurs, la façade protocole du moteur de code-lsp
(`JavaLanguageServer`, 2 546 lignes : complétion, diagnostics, navigation,
renommage, actions de code, symboles, pliage, formatage, requêtes
expérimentales) est une reprise MAJEURE du lot L4 — mais son cycle de vie
(`initialize`/`shutdown`/gardes I2-I3) et son régime « figé » (moteur
autonome construit à initialize) contredisent l'architecture forge-lsp :
le protocole vit dans lsp-core (ADR 0004), le modèle nourrit le moteur par
instantanés (§4.3, un seul régime).

Enfin, l'index persistant des dépendances (§7.2 : « reprendre CIDX ou le
remplacer, ADR ») doit renaître : le `:index` (CIDX) avait été retiré du
socle de code-lsp.

## Options

1. **Réécrire la façade protocole en code neuf** : des semaines pour
   retrouver 890 tests de comportement déjà écrits — contredit « Porter ≠
   copier en vrac, mais reprendre le code qui respecte les frontières ».
2. **Porter `JavaLanguageServer` telle quelle** (serveur LSP autonome dans
   le moteur) : duplique le cycle de vie avec lsp-core, deux machines à
   états, le régime figé revient par la fenêtre.
3. **La chirurgie** : reprendre la façade en lui retirant cycle de vie et
   régime figé (ce qui reste EST l'adaptateur), et étendre lsp-core du
   routage et de la fusion de capacités.

## Décision

**Option 3.**

### Le SPI étendu (`lsp-core`)

`LanguageEngine` gagne : `workspaceService()`, `contributeCapabilities()`,
`onClientCapabilities(capabilities)`, `connect(client)`. L'ADR 0004 tient :
le **cœur** d'un moteur ne voit toujours jamais lsp4j — seule sa couche
**adaptateur** le peut. `checkArchitecture` contrôle 3c le prouve : le
bytecode de tout paquet `engine/<langage>/` hors `adapter/` ne doit citer
`org/eclipse/lsp4j` nulle part (garde attrapée vivante : elle a failli sur
`EngineJava` hors adaptateur avant son déplacement).

`ForgeLspServer` :

- **Routage** : chaque requête riche va à l'engine du LANGAGE du document —
  `languageId` capté à `didOpen` dans `DocumentStore` (repli par extension
  de fichier pour les documents fermés) ; sans engine, la réponse honnête
  est null.
- **Fusion** : `initialize` fusionne les capacités contribées
  (`CapabilitiesMerger`, premier posant gagnant ; le serveur reste maître
  de `textDocumentSync` et du bloc `workspace`) et traverse les capacités
  client vers les moteurs.
- **Diffusion** : le client branché atteint les moteurs (publications de
  diagnostics), les notifications espace de travail traversent
  (fichiers surveillés, renommages, commandes).

### L'adaptateur (`engine-java/…/adapter/`)

`ServiceDocumentsJava` : la reprise chirurgicale de `JavaLanguageServer` —
`connect(client)` / `onClientCapabilities(capacites)` (traversées par
lsp-core), `installer()` (les services dérivés de l'environnement + les
auditeurs de republication — le miroir du régime vivant de code-lsp, fiche
047 : une reconfiguration du modèle traverse SANS réinstallation),
`prechauffage()`, `fermer()`. `EngineJava` (la façade SPI) possède
l'environnement + l'adaptateur et traduit `onSnapshot` en contextes par
module : racines, classpath (jars + classes d'AAR + `platformJar` +
`rClassJar`), niveau Java, contrat Android → classes light
R/BuildConfig/Binding (V-B, ADR 0020/0021 de code-lsp).

### Amendements ADR 0001 (garde mise à jour)

- **`server-*` + `testing` en TEST** : les assemblages testent avec le
  harnais (vrai filage JSON-RPC en processus).
- **`com.github.jjoblab.forge:ecj-art` pour `server-*`** : le binaire
  ECJ patché rejoint le RUNTIME des assemblages (`runtimeOnly` — miroir du
  `jarLanceur` de code-lsp qui posait `lib/ecj-3.40.0-art.jar`). Le CODE
  des `server-*` ne référence jamais les classes ECJ ; le moteur seul les
  charge (`compileOnly` côté engine-java, D2).

### L'index persistant (`engine-java/…/index/`)

`IndexJarPersistant` (code neuf — CIDX avait été retiré, rien à reprendre)
implémente les DEUX contrats : le port `IndexNames` du moteur (fiche 034)
et l'API `SymbolIndex` de lsp-core. Format versionné `index-java-v1.tsv`
dans le répertoire de cache (`forge.lsp.cache.dir`, sinon XDG) ; empreinte
d'un jar = taille + mtime (artefacts immuables de cache) ; écriture
atomique ; le second démarrage sert le cache SANS re-scan (asserté par le
test d'acceptation) ; `membersStatic` lit le `.class` porteur à la demande
par le lecteur ECJ (un jar non consulté ne paie rien). `EngineJava` le
reconstruit si et seulement si l'ensemble des jars du modèle a changé.

## Conséquences

- Le lot L4 atteint ses critères : suite Java portée verte (677 tests du
  cahier + 6 index + 7 assemblage), scénarios Android (R, BuildConfig,
  ViewBinding, plateforme — les deux derniers exécutés pour de vrai avec
  le SDK du bac à sable, sautés honnêtement dans la CI sans SDK), index
  persistant prouvé.
- `DoubleBufferTest` et la méthode href (G-023) de `ComplementCatalogTest`
  restent reportés : ils traversaient `protocol.LspConverter` de code-lsp —
  la réécrire contre l'adaptateur est le travail du portage des suites
  protocoles (suivi dans `docs/parite.md`).
- Le lancement CLI (`server-java` main, empaquetage jar fat) reste au
  lot L8.
