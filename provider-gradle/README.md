# provider-gradle — le fournisseur Gradle du modèle d'espace de travail (lot L7)

Le script d'initialisation `forge-lsp-model.init.gradle` (livré en RESSOURCE,
aucune dépendance de projet — ADR 0001/0006) ajoute la tâche `forgeLspModel`
qui parcourt les projets du build et écrit `<racine>/.forge/workspace.json`
conforme au schéma `workspace-model` 1.0.0.

## Usage

```sh
./gradlew -I <chemin-vers>/forge-lsp-model.init.gradle forgeLspModel
./gradlew -I <script> forgeLspModel --offline              # re-exécution
./gradlew -I <script> forgeLspModel --configuration-cache
```

Le script (extrait de la ressource du jar, ou depuis les sources) tourne dans
la JVM Gradle de l'utilisateur : il ne démarre jamais de serveur, n'exécute
jamais de code du projet, n'écrit jamais hors de la racine.

## Périmètre

- **Java** (`java`, `java-library`) : kind `java-library`, racines
  `javaRoots`/`resourceRoots`, `language.javaRelease`, dépendances
  `compile`/`test` (jar, `coordinate`), `modules` (projets frères).
- **Kotlin JVM** : kind `kotlin-jvm`, `kotlinRoots`, `language.kotlin`
  (languageVersion, apiVersion, jvmTarget, freeCompilerArgs).
- **Android** (application/bibliothèque, AGP) : bloc `android` complet
  (namespace, applicationId, compileSdk/minSdk/targetSdk, platformJar,
  manifeste source, resourceDirs/assetDirs, buildFeatures, variantes),
  dépendances `aar-exploded` (classes, rTxt, resDir, manifeste).
- **Multi-modules** y compris imbriqués `:a:b` ; catalogues de versions ;
  racines générées KSP/ViewBinding/BuildConfig quand accessibles ;
  `annotationProcessors`/`kspProcessors`.
- `freshness.buildFilesHash` : réimplémentation exacte de l'algorithme
  `BuildFilesHash` (parité testée), `generator` = `forge-lsp-gradle-init`.

## Limites (dégradation honnête, jamais de valeur inventée)

Une erreur de résolution ne casse PAS la build : le module est écrit sans son
classpath avec une entrée `diagnostics` (severity error). Les champs non
fiables sont omis. `buildSrc` et les builds composites : hors périmètre.
L'index des sources `sources` (jar -sources) : omis tant que non testé.

## Tests

Sept fixtures Gradle réelles (sous-processus `gradlew`) : projet Java simple
(golden octet pour octet), multi-modules imbriqués, Kotlin JVM, Android
(AGP 8.5.2, exige le SDK — sauté honnêtement sans lui), résolution en échec
(modèle partiel + diagnostics), re-exécution hors ligne (même modèle),
cache de configuration. Voir l'ADR 0006.
