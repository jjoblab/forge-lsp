# ADR 0009 — Le portage du moteur Kotlin étage 1 (lot L6) : grammaire vendorée exemptée, options de sauvegarde fusionnées, guichet de nourrissage

## Contexte

Le lot L6 porte `engine-kotlin` (étage 1) ← `lsp-kotlin/moteur` de code-lsp
(module `:kotlin`, voie C hybride : code neuf clean-room + grammaire JetBrains
vendorée, 690 tests verts déclarés). Le moteur arrive avec sa grammaire
OFFICIELLE vendorée dans les sources (`src/main/vendor`, tag amont `v2.3.0`,
octet pour octet) et une suite de tests qui mesure des PROPRIÉTÉS sur le
corpus du dépôt lui-même. Quatre décisions de portage sont consignées ici.

## Options et décisions

### 1. La grammaire vendorée : compilation séparée, exemption explicitApi locale

Le dépôt forge-lsp pose `explicitApi()` sur l'EXTENSION Kotlin de chaque
module (build racine) — toutes les compilations en héritent. Les sources
amont de la grammaire (`org.jetbrains.kotlin.kmp.*`) n'utilisent pas les
modificateurs de visibilité explicites : les compiler en strict échouerait.
Le build de code-lsp les exemptait via une compilation SÉPARÉE (source set
`vendor`).

**Décision : même architecture.** `engine-kotlin` crée le source set
`vendor` (compilation séparée, classpath syntax-api propre) et la tâche
`compileVendorKotlin` désactive LOCALEMENT l'explicitApi (le build racine
n'est pas touché). Le jar embarque la grammaire + les notices
`META-INF/vendor-kotlin` (Apache-2.0 : la licence accompagne la
redistribution). La dépendance `org.jetbrains:syntax-api:0.3.340` vit dans
`intellij-dependencies` (PAS sur Central) : le dépôt
`cache-redirector.jetbrains.com` rejoint `settings.gradle.kts`, filtré au
groupe `org.jetbrains` (Central reste devant pour ce qui s'y trouve).

### 2. `textDocumentSync` : les OPTIONS du moteur traversent la fusion

Le catalogue Kotlin annonce une sync PLEIN TEXTE avec OPTIONS (`save
includeText`, `willSaveWaitUntil` — « optimize imports on save », chantier F
de code-lsp) ; le serveur lsp-core est maître du GENRE et annonce
`Incremental` (ADR 0007 : le merger n'écrasait JAMAIS textDocumentSync).

**Décision : le genre reste au serveur, les options traversent.** Le
`CapabilitiesMerger` (lsp-core) fusionne désormais : si la contribution
porte des `TextDocumentSyncOptions`, elles sont adoptées en forçant
`change` au genre du serveur — `willSaveWaitUntil`/`save` sont annoncés,
le serveur reste maître du genre. L'adaptateur Kotlin applique les
changements à PLAGE (même écart assumé que l'adaptateur XML, ADR 0008).

### 3. Le nourrissage : le guichet exige ENGINE **et** SESSION

Le moteur Kotlin sert TOUTES ses requêtes par un guichet (`indexSiPret`)
qui s'ouvre à l'issue d'une PASSE d'indexation : sans nourrissage, la
complétion et les diagnostics rendent le silence honnête. Contrairement au
moteur XML, la session du moteur Kotlin a un `definirClasspath` qui n'est
PAS un no-op même moteur-nourricier : il pose les RACINES de son PROPRE
scanneur (la palette d'espace inter-fichiers) et le classpath courant de la
vue ; seul l'index est épargné (le moteur est nourricier).

**Décision : `EngineKotlin.onSnapshot` nourrit les DEUX** —
`engine.definirClasspath` (la passe partagée) ET `session.definirClasspath`
(les racines de la vue) — miroir du `EngineXml.onSnapshot`. Le
LIVE-REPUBLISH s'appuie sur l'observateur d'indexation : un accès public
`recordObserverIndexation` est AJOUTÉ au cœur porté (4 lignes, miroir du
contrat XML — consigné dans PROVENANCE).

### 4. Les corpus de mesure : re-signés contre le dépôt forge-lsp

La suite de parité (fiche 010) signe un digeste structurel du corpus du
DÉPÔT (tous les `.kt` remontant jusqu'à `settings.gradle.kts`) : c'est un
DÉTECTEUR DE CHANGEMENT du parseur, la baseline est propre au dépôt qui la
porte. Les bancs de cohérence P1–P9 localisent l'auto-corpus et les mondes
de fidélité par des chemins du layout code-lsp.

**Décision : les chemins adaptés au layout forge-lsp
(`lsp-kotlin/moteur/…` → `engine-kotlin/…`), le digeste RE-SIGNÉ contre le
corpus forge-lsp** (583 fichiers — la procédure `-Dparite.majBase=true` du
contrat d'origine). Le corpus Android externe (jamais committé) reste une
porte de sortie : `bancs/corpus-android-kotlin` + `-Dparite.racineCorpus`.

## Conséquences

- Le descripteur de pack est GÉNÉRÉ au build (contrat D6) avec l'identité
  neuve `jo.forge.lsp.engine.kotlin` (fiche 001 porte l'assertion) ; la
  version de grammaire reste épinglée `v2.3.0` (unique point de vérité).
- L'oracle K2 du banc de fidélité tourne en SOUS-PROCESSUS
  (`kotlin-compiler-embeddable` en test seul — aucune empreinte dex) ; ses
  sorties (`engine-kotlin/mondes/`, `META-INF/`) sont gitignorées (miroir
  du .gitignore de code-lsp).
- Les suites `protocol/` (10 fichiers : les scénarios « cas dorés »,
  chantiers A/F/K/L, styles de formatage, l'utilisateur Android Compose)
  sont REPORTÉES : elles éprouvaient `ServerLanguageKotlin` en direct — la
  réécrire contre l'adaptateur est le travail du portage des suites
  protocoles (suivi dans `docs/parite.md`, miroir du report L4).
- Les suites `launcher/` (distribution autonome) renaîtront au lot L8.
- 638 tests portés verts (3 sauts honnêtes : corpus Android absent ×3) +
  6 tests d'assemblage au vrai filage JSON-RPC.
