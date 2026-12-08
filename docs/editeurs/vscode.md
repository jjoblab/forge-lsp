# VS Code — démarrer forge-lsp en 5 minutes

## 1. Ce qu'il vous faut

- VS Code et une extension capable de lancer un serveur LSP externe
  (par ex. **LSP** de `vyorsdk`, ou toute extension « generic LSP » qui
  lance une commande et parle LSP stdio).
- Un JDK 17 (`java -version` doit répondre 17+).
- La distribution `forge-lsp-<version>.zip` (le serveur TROIS langages)
  décompressée où vous voulez — appelons-la `/opt/forge-lsp`.

## 2. Le modèle d'espace de travail (recommandé)

À la racine de votre projet :

```sh
./gradlew --init-script init.gradle forgeLspModel
```

(Le script d'initialisation du lot L7 écrit `.forge/workspace.json` :
racines, classpath, contrat Android. Sans lui, le serveur fonctionne
quand même en mode limité et vous le dit.)

## 3. La configuration

Dans `settings.json` (selon votre extension) :

```jsonc
{
  "lsp.command": "java",
  "lsp.args": [
    "-jar", "/opt/forge-lsp/lib/forge-lsp.jar",
    "--stdio",
    "--workspace", "${workspaceFolder}"
  ],
  "lsp.languages": ["java", "kotlin", "xml"]
}
```

Le script `bin/forge-lsp` fait la même chose sans écrire le `java -jar`
à la main (variable `FORGE_LSP_JAVA` pour choisir la JVM).

## 4. Vérifier

Ouvrez un `.java`, `.kt` ou un layout `res/layout/*.xml` : complétion,
diagnostics et navigation arrivent après le premier chargement du modèle
(le serveur annonce `forgeLsp/workspace/changed` quand il est prêt).
`--socket 2089` et `--pipe /tmp/forge-lsp.sock` sont disponibles si
votre client préfère (Linux/macOS pour le tuyau).

## Limites honnêtes

- Sans `.forge/workspace.json`, mode limité : syntaxe et structure
  seulement — un message d'information vous le dit, jamais de silence.
- Ce que `initialize` n'annonce pas n'est pas servi — la matrice honnête
  fait foi (`docs/parite.md`).
