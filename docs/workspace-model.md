# Le modèle d'espace de travail (`workspace-model`)

> Le contrat neutre entre un outil de build et les serveurs LSP forge-lsp.
> Référence structurelle : [`../schemas/workspace-model.schema.json`](../schemas/workspace-model.schema.json)
> (JSON Schema 2020-12, famille 1.x). Bibliothèque : module `workspace-model`
> (lecture, validation, écriture, migrations). ADR 0002 (JSON en DOM) et
> 0003 (politique de validation).

## Principes

- **Des faits, jamais des commandes** : le modèle décrit chemins, versions,
  drapeaux. Un serveur n'exécute jamais rien à partir du modèle.
- **Compatibilité ascendante** : les champs inconnus sont ignorés (et
  signalés en note) ; au sein de la famille 1, tout mineur/patch supérieur
  est accepté. Une rupture = famille 2 + migration documentée.
- **Chemins absolus POSIX** : séparateur `/`, pas d'antislash, pas de
  segment `..`, pas de segment vide. `workspaceRoot` fait foi.
- **Déterminisme** : toutes les listes sont triées par le producteur
  (modules par id, source sets par nom, racines par chemin…). Exception :
  `freeCompilerArgs` dont l'ordre est signifiant. La bibliothèque
  réordonne à l'écriture : `forge-lsp model validate` et les golden
  reposent sur ce point fixe.
- **Un variant actif par module**, les autres listées sans détail.

## Découverte et mise à jour (côté serveur)

- Découverte : `--workspace <dir>`, ou `initializationOptions.workspaceModel`
  (chemin ou contenu — ADR 0012 : la voix explicite du client PRIME sur la
  découverte ; une chaîne est un chemin, sauf accolade ouvrante qui dit le
  modèle en ligne ; un objet JSON est le modèle lui-même), puis
  `.forge/workspace.json`, puis `.forge-lsp.json`.
- Surveillance du fichier de modèle : relecture + validation + nouvel
  instantané immuable ; notification `forgeLsp/workspace/changed` (modules
  touchés). Un modèle client CHEMIN se surveille pareil ; un modèle client
  CONTENU ne se surveille pas (le client en possède le cycle de vie —
  nouvelle session ou `forgeLsp/workspace/refresh`).
- Fraîcheur : si `freshness.buildFilesHash` ne correspond plus aux fichiers
  de build présents, le serveur affiche « modèle périmé » (information) et
  continue. Un modèle CONTENU n'a pas d'avis de fraîcheur (`freshnessUpToDate`
  null dans `forgeLsp/workspace/status`).
- Mode sans modèle : conventions `src/main/java`, `src/main/kotlin`,
  `res/` (voir `provider-static`), message d'information explicite.

## La commande `forge-lsp model validate`

```
forge-lsp model validate <fichier>
```

- Sortie **0** : modèle valide (avertissements et notes listés).
- Sortie **1** : modèle refusé — chaque erreur avec sa gravité, son
  **pointeur JSON** (`/modules/2/dir`) et son message.
- Sortie **2** : usage incorrect ou fichier illisible.

## Table des champs

Gravités de la bibliothèque : **E** = erreur (fichier refusé),
**A** = avertissement (accepté, signalé), **N** = note (ignoré, compté).
« Produit par » : qui écrit normalement le champ ( Forge = le moteur,
Gradle = le script d'initialisation, Main = la main de l'utilisateur).

### Racine

| Champ | Type | Obligatoire | Produit par | Sémantique |
|---|---|---|---|---|
| `schemaVersion` | semver | oui | les deux | Version du contrat. Famille 1 acceptée ; autre famille → **E** ; mal formée → **E** |
| `generator` | objet | non | les deux | Qui a produit le fichier (`name`, `version` requis si présent ; `buildTool`, `buildToolVersion` optionnels) |
| `workspaceRoot` | chemin | oui | les deux | Racine de l'espace de travail |
| `generatedAt` | ISO-8601 | non | les deux | Instant de génération ; non ISO → **A** |
| `freshness.modelHash` | `sha256:…` | non | les deux | Empreinte du modèle ; mal formée → **A** |
| `freshness.buildFilesHash` | `sha256:…` | non | les deux | Empreinte des fichiers de build (permet « modèle périmé ») |
| `jdk.release` | entier | non | les deux | Release Java de compilation |
| `jdk.home` | chemin | non | les deux | JDK utilisé (le serveur peut prendre le sien) |
| `modules` | tableau | oui | les deux | Les modules ; peut être vide |
| `diagnostics` | tableau | non | les deux | Messages du générateur (dégradation honnête) |
| *(autre)* | — | — | — | Champ inconnu → **N**, ignoré |

### Module (`modules[]`)

| Champ | Type | Obligatoire | Produit par | Sémantique |
|---|---|---|---|---|
| `id` | `:nom` ou `:a:b` | oui | Gradle | Chemin logique unique ; mal formé → **E** ; dupliqué → **E** |
| `dir` | chemin | oui | Gradle | Répertoire du module ; hors `workspaceRoot` → **A** (composite légitime) |
| `kind` | énum | oui | Gradle | `java-library`, `kotlin-jvm`, `android-application`, `android-library`, `kotlin-multiplatform` (réservé → **N**) ; inconnue → **E** |
| `variant.active` | chaîne | si `variant` | Gradle | Variante détaillée dans ce modèle |
| `variant.available` | tableau | non | Gradle | Variantes connues ; `active` absente → **A** |
| `language.javaRelease` | entier | non | Gradle | Release Java |
| `language.kotlin.languageVersion` | `X.Y` | non | Gradle | Mal formée → **A** |
| `language.kotlin.apiVersion` | `X.Y` | non | Gradle | Mal formée → **A** |
| `language.kotlin.jvmTarget` | nombre | non | Gradle | Mal formé → **A** |
| `language.kotlin.freeCompilerArgs` | tableau | non | Gradle | Ordre conservé (signifiant) |
| `sourceSets` | tableau | non | Gradle | Triés par nom ; doublon de nom → **E** |
| `dependencies` | objet | non | Gradle | Voir ci-dessous |
| `compilerPlugins` | tableau | non | Gradle | Plugins compilateur actifs (`id`, `jar`, `options`) |
| `android` | objet | si kind `android-*` | Gradle | Voir ci-dessous ; absent pour un module Android → **E** ; présent sinon → **A** (ignoré) |

### Source set (`modules[].sourceSets[]`)

| Champ | Type | Obligatoire | Sémantique |
|---|---|---|---|
| `name` | chaîne | oui | `main`, `test`… |
| `javaRoots` / `kotlinRoots` / `resourceRoots` | chemins | non | Racines de sources/ressources |
| `generatedRoots[].path` | chemin | oui | Code généré (ksp, buildconfig, viewbinding…) |
| `generatedRoots[].origin` | chaîne | oui | Origine (libre : `ksp`, `apt`, `buildconfig`, `viewbinding`, `databinding`, `compose`…) |
| `generatedRoots[].language` | `java`\|`kotlin` | non | Langage du code généré |
| `dependsOn` | tableau | non | Autres source sets du MÊME module ; référence inconnue → **E** |

### Dépendances (`modules[].dependencies`)

| Champ | Type | Sémantique |
|---|---|---|
| `compile[]` / `test[]` | entrées | Classpath de compilation / de test (tri par chemin puis coordonnée) |
| `compile[].path` | chemin | Jar direct ou répertoire d'AAR décompressé |
| `compile[].kind` | `jar` \| `aar-exploded` | Inconnue → **E** |
| `compile[].coordinate` | chaîne | Coordonnée Maven d'origine (informative) |
| `compile[].sources` | chemin | Jar des sources (navigation) |
| `compile[].classes[]` | chemins | Pour `aar-exploded` : jars de classes ; vide → **A** |
| `compile[].rTxt`, `resDir`, `manifest` | chemins | Pour `aar-exploded` |
| `modules[].module` | `:id` | Doit exister dans le modèle → sinon **E** |
| `modules[].scope` | chaîne | Portée Gradle (informative) |
| `annotationProcessors[]` / `kspProcessors[]` | chemins | Jars des processeurs (JSR 269 / KSP) |

### Android (`modules[].android`)

| Champ | Type | Obligatoire | Sémantique |
|---|---|---|---|
| `namespace` | chaîne | oui | Espace de noms |
| `applicationId` | chaîne | non | Application uniquement |
| `compileSdk` / `minSdk` / `targetSdk` | entiers | non | `minSdk > targetSdk` ou `targetSdk > compileSdk` → **A** |
| `platformJar` | chemin | non | `android.jar` de compilation |
| `manifest.source` / `manifest.merged` | chemins | non | Manifeste source / fusionné |
| `resourceDirs` / `generatedResourceDirs` / `assetDirs` | chemins | non | Ressources |
| `buildFeatures.viewBinding` / `compose` / `buildConfig` / `dataBinding` | booléens | non | Absent = inconnu (pas « faux ») |
| `rClassJar` | chemin | non | Jar de la classe R compilée |

### Diagnostics du générateur (`diagnostics[]`)

| Champ | Type | Obligatoire | Sémantique |
|---|---|---|---|
| `severity` | `info`\|`warning`\|`error` | oui | Inconnue → **E** |
| `module` | `:id` | non | Module concerné ; inconnu → **A** |
| `message` | chaîne | oui | Le message |

## Les six échantillons golden

`workspace-model/src/test/resources/echantillons/` : `minimal.json`,
`java-seul.json`, `kotlin-jvm.json`, `bibliotheque-android.json`,
`application-android.json` (Compose + KSP + ViewBinding + plugins),
`multi-modules-imbriques.json` (`:a`, `:a:b`, `:app`). Ils sont construits
en Kotlin (`Echantillons.kt`) et écrits par `ModelWriter` — la forme
canonique est un point fixe (relire + réécrire = mêmes octets).

Régénération :
```
./gradlew :workspace-model:test --tests '*Echantillons*' -DforgeLsp.golden.regenerate=true
```

## Migrations

`ContractVersion` (module `workspace-model`) : la famille 1 est
inaugurale, aucune migration n'existe encore. Le jour d'un passage 1.2 →
1.3 : une `ModelMigration` s'inscrit dans la chaîne, chaque étape
transforme l'objet racine parsé, l'ADR correspondante documente le
champ ajouté. Hors famille : rejet clair, jamais de lecture hasardeuse.
