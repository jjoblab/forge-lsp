# ADR 0006 — `provider-gradle` : le script d'initialisation Groovy, ses périmètres et ses dégradations

## Contexte

Le lot L7 doit fournir le fournisseur Gradle du modèle d'espace de travail :
un script d'initialisation Gradle qui ajoute une tâche `forgeLspModel`
parcourant les projets et écrivant `.forge/workspace.json` (contrat 1.0.0 du
schéma `workspace-model`). Le module `provider-gradle` n'a le droit à
**aucune dépendance de projet** (table `checkArchitecture` de l'ADR 0001 :
`provider-gradle → ∅`) : le script vit **en ressource**
(`src/main/resources/forge-lsp/forge-lsp-model.init.gradle`) et tourne dans
la JVM Gradle de l'utilisateur.

## Options

1. **Script Kotlin** (`forge-lsp-model.init.gradle.kts`, nom cité dans le plan
   initial L7) : compilerait du Kotlin dans la JVM de l'utilisateur pour un
   bénéfice nul (le script est autonome, sans bibliothèque du dépôt).
2. **Script Groovy** (`forge-lsp-model.init.gradle`) : interprété tel quel,
   aucune compilation, `groovy.json.JsonOutput` présent dans la distribution
   Gradle. Le KDoc de `BuildFilesHash.kt` (gravé au lot L2) dit déjà
   « le script Gradle (L7, en Groovy, SANS accès à cette bibliothèque) ».
3. Un plugin Gradle publié : exigerait un déploiement versionné et un
   résolveur de plugin chez l'utilisateur — contredit D5 (l'utilisateur garde
   son Gradle, on n'ajoute qu'un script).

## Décision

La **voie 2** : script Groovy livré en ressource, exécuté par
`./gradlew -I <script> forgeLspModel [--offline] [--configuration-cache]`.
L'écart de nom avec le plan initial (`.kts`) est assumé et consigné ici.

Détails tranchés :

- **`generator`** : `{name: "forge-lsp-gradle-init", version: "0.1.0",
  buildTool: "gradle", buildToolVersion: <gradle.gradleVersion>}`.
- **`freshness.modelHash` omis** : la fraîcheur du fichier est gérée par le
  serveur (`provider-file` compare l'empreinte du fichier) ; le script ne
  signe pas ce qu'il ne peut pas garantir. `freshness.buildFilesHash` est
  rempli par la réimplémentation EXACTE de l'algorithme-contrat
  `BuildFilesHash.sha256` (KDoc de `provider-api` : fichiers de build
  conventionnels existants, triés par chemin relatif, ligne chemin + ligne
  `sha256:<hex>`, sha256 de la concaténation) — parité prouvée par les tests.
- **Jamais d'échec muet, jamais de build cassée** : toute erreur (résolution
  impossible, plugin inconnu, API inaccessible) est attrapée et devient une
  entrée `diagnostics` d'un modèle PARTIEL ; la tâche réussit (exit 0).
  Les configurations non résolvables (`isCanBeResolved`) ne sont jamais
  résolues ; les résolutions de classpath passent par le mode lent/lenient.
- **Périmètre Gradle** : `java`, `java-library`, Kotlin JVM
  (`org.jetbrains.kotlin.jvm`), Android application/bibliothèque (AGP —
  `BaseExtension` pour namespace/SDK/features, variantes pour `variant`),
  multi-modules y compris imbriqués `:a:b`, catalogues de versions (rien à
  faire), KSP (racines générées), ViewBinding/BuildConfig (racines générées
  AGP quand accessibles). `buildSrc` et les composites : hors périmètre —
  seuls les projets du build courant sont décrits.
- **Dépendances** : `compile`/`test` par résolution LENTE de
  `compileClasspath`/`testCompileClasspath` (chemins, `kind` jar ou
  `aar-exploded` avec `classes`/`rTxt`/`resDir`/`manifest` quand le type
  d'artefact AGP est accessible), `modules` (dépendances projet détectées
  dans la résolution), `annotationProcessors`/`kspProcessors` (fichiers des
  configurations quand résolvables). Les valeurs non fiables sont omises —
  jamais inventées (dégradation honnête, AGENTS.md).
- **Écriture** : `<racine>/.forge/workspace.json`, écriture atomique
  (temporaire puis `Files.move`), JSON canonique déterministe (ordre des
  clés du schéma, listes triées, scalaires nuls omis, indentation 2, saut
  de ligne final) — prouvé par les comparaisons golden octet pour octet.
- **Sécurité** : le script ne démarre jamais de serveur, n'exécute jamais de
  code du projet, n'écrit jamais hors de la racine de l'espace de travail.

## Conséquences

- Les tests (sous-processus `gradlew -p <fixture> --init-script …`) exécutent
  de VRAIES builds Gradle : Java pur (plugin core, aucune résolution de
  plugin), Kotlin JVM (plugin résolu), multi-modules imbriqués, Android
  (AGP 8.5.2, `assumeTrue` sur la présence du SDK — exécuté réellement en
  local, sauté honnêtement dans la CI GitHub qui n'a pas de SDK), résolution
  en échec (modèle partiel + `diagnostics`), re-exécution `--offline`
  (même modèle octet pour octet), `--configuration-cache` (la build réussit).
- La seule dépendance du module est EXTERNE et de TEST :
  `kotlinx-serialization-json-jvm` (relire le JSON produit) — les dépendances
  de projet restent interdites (checkArchitecture vert).
- La montée de version d'AGP pourra exiger des adaptations : les accès AGP
  sont concentrés et chaque champ non fiable est omis plutôt que deviné.
