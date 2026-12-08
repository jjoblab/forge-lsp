# forge-lsp — serveurs LSP Java, Kotlin et XML indépendants

> **Promesse** : un utilisateur a déjà son IDE et son Gradle. Il installe
> `forge-lsp` (+ un script d'initialisation Gradle), et obtient complétion,
> diagnostics et navigation **Java, Kotlin et XML (Android)** — sur JVM au
> poste de travail comme sur ART (Android). Il n'installe **ni Forge ni son
> moteur**, et ne dépend **jamais de `code-lsp`**.

**État (0.1.0 — mission terminée)** : les serveurs Java, Kotlin et XML
sont ASSEMBLÉS, DISTRIBUTABLES et FUMÉS — `java -jar` suffit. Le Kotlin
porte DEUX étages : le moteur léger réactif (grammaire vendorée) et
l'étage 2 — le compilateur K2 VÉRITABLE consulté en sous-processus à la
sauvegarde (`--no-k2` le coupe). Le modèle d'espace de travail est un
FAIT PUBLÉ : Forge l'ÉMET (dépôt frère, D-43) ou le script Gradle
l'écrit — le serveur le découvre et le surveille. Le démarrage en 5
minutes : `docs/editeurs/` (VS Code, Neovim, Helix, Emacs, CodeIDE) ;
le bilan : `docs/rapport-final.md`.

## Architecture en une carte

```
fournisseur (Gradle / Forge / fichier statique) --écrit--> workspace.json
        |                                                    |
   notification                                    lecture + validation
        v                                                    v
 lsp-core (WorkspaceService) --instantané immuable--> moteurs
   engine-java (ECJ patché)   engine-kotlin (2 étages)   engine-xml (générique + Android)
```

- **`workspace-model`** : le contrat neutre entre outils de build et
  serveurs (schéma JSON versionné + bibliothèque Kotlin).
- **`lsp-core`** : protocole LSP 3.17, cycle de vie, documents, annulation,
  index, budget mémoire.
- **`provider-*`** : les fournisseurs du modèle (script Gradle, fichier
  `.forge/workspace.json` écrit par Forge, conventions statiques).
- **`engine-*`** : les moteurs — ils ne se connaissent pas entre eux.
- **`server-*`** : les points d'entrée (un langage chacun, ou les trois).

## Règles d'or (le build les vérifie)

1. Aucune dépendance, à la compilation comme à l'exécution, vers `code-lsp`
   ou vers le moteur Forge (`jo.forge.engine.*`). L'unique lien avec Forge :
   l'artefat binaire `ecj-art` (ECJ patché pour ART), consommé par
   `engine-java`.
2. Java 17 uniquement (toolchain, bytecode, `--release 17`).
3. Kotlin à 100 %, `explicitApi()`, identifiants anglais, documentation
   française.

## Licence

Apache-2.0 — voir `LICENSE` et `NOTICE`.
