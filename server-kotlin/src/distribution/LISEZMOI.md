# forge-lsp-kotlin — serveur de langage kotlin (forge-lsp 0.1.0)

`java -jar` suffit : le jar lanceur de `lib/` embarque son manifeste
(Main-Class + Class-Path vers les jars de `lib/`). La grammaire vendorée voyage dans le jar du moteur (ADR 0009).

## Démarrage en 5 minutes

1. Décompressez l'archive (vous y êtes) — un JDK 17 suffit, rien d'autre.
2. (Recommandé) Générez le modèle d'espace de travail par le script
   d'initialisation Gradle (voir `docs/fournisseurs.md` du dépôt) : il
   écrit `.forge/workspace.json` à la racine du projet.
3. Configurez votre éditeur (VS Code, Neovim, Helix, Emacs, CodeIDE —
   voir `docs/editeurs/` du dépôt) :

   ```
   java -jar <ce dossier>/lib/forge-lsp-kotlin.jar --stdio
   ```

Sans modèle, le serveur continue en mode limité et LE DIT (diagnostic
d'information) — jamais de résultat faux silencieux.

## Les options (extrait)

`--workspace <rép>`, `--stdio`, `--socket <port>`, `--pipe <chemin>`
(socket de domaine Unix, Linux/macOS), `--max-heap <Mo>`, `--low-memory`,
`--cache-dir <rép>`, `--log-level <niveau>`, `--no-k2`, `--version`,
`--aide`. La liste complète vit dans `--aide`.

## L'étage 2 (compilateur K2 embarqué, lot L9)

`lib/` embarque le compilateur Kotlin (`kotlin-compiler-embeddable`) :
à CHAQUE sauvegarde d'un document Kotlin, le serveur consulte le
compilateur VÉRITABLE dans un SOUS-PROCESSUS (son tas est borné, il
n'atteint jamais celui du serveur) et republie ses diagnostics —
étiquetés `forge-lsp-k2` — À CÔTÉ de ceux, sûrs, du moteur léger.
La version de langage, la cible JVM et les plugins compilateur viennent
du modèle d'espace de travail. `--no-k2` coupe l'étage 2 (moteur léger
seul) ; sans compilateur trouvé, le serveur le DIT et continue.

## Licences

Apache-2.0 (forge-lsp et ses dépendances — voir `LICENSE` et `NOTICE`) ;
ECJ (server-java) est couvert par l'EPL-2.0, notice dans `NOTICE`.
