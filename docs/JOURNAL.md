# Journal de travail — forge-lsp

> Règle §2bis.5 du prompt : chaque push est consigné (lot, commit, date).

## Lot L0 — les fondations (2026-12-07)

- Commit `33415e2` sur `main` (dépôt inauguré), poussé le 2026-12-07.
- Squelette 15 modules, ADR 0001 (architecture + garde `checkArchitecture`
  vérifiant dépendances, coordonnées, bytecode, cycles), CI GitHub Actions
  (tests + architecture + test négatif d'injection), inventaire code-lsp,
  matrice de parité (vide), registre de provenance, AGENTS.md.
- CI verte (run 1).

## Lot L1 — `workspace-model` (2026-12-08)

- Branche `lot/L1-workspace-model`, commit `d44895a`, PR #1 fusionnée
  dans `main` (`8f048a0`), CI verte.
- ADR 0002 : bibliothèque JSON = kotlinx-serialization-json 1.9.0 en mode
  DOM (aucun codegen, aucune réflexion).
- ADR 0003 : politique erreurs bloquantes / avertissements tolérés / notes
  (champs inconnus ignorés mais comptés).
- Schéma `schemas/workspace-model.schema.json` (2020-12, famille 1.x)
  embarqué en ressource du jar ; bibliothèque complète (lecture,
  validation à pointeurs JSON, écriture déterministe — point fixe prouvé
  par les golden, migrations, E/S atomique) ; CLI `model validate` ;
  6 échantillons golden générés par le rédacteur ; 34 tests verts ;
  `checkArchitecture` vert.

## Lot L2 — `lsp-core` + `testing` + providers (2026-12-08)

- Branche `lot/L2-lsp-core`, commit `44ff9c6`, PR #2 fusionnée dans
  `main` (`6daa13f`), CI verte (runs 4 et 5).
- ADR 0004 : **lsp4j 0.21.2** après mesure — jars 1,55 Mo (lsp4j 1,13 +
  jsonrpc 0,14 + gson 0,28), dexage d8 sans erreur : 695 Ko (min-api 26),
  704 Ko (min-api 19) ; preuve de famille : code-lsp livre déjà
  lsp4j+gson dexés. Moteurs libres de lsp4j (API de lsp-core).
- ADR 0005 : source de modèle NEUTRE injectée (`ModelSource`) — lsp-core
  ne dépend d'aucun fournisseur (règles ADR 0001), l'adaptation vivra
  dans server-* (L8) ; ordonnanceur priorisé (SAISIE > DIAGNOSTICS >
  INDEX), annulation coopérative.
- `lsp-core` : ForgeLspServer (LanguageServer + TextDocumentService +
  WorkspaceService + ForgeLspRequests @JsonSegment), client étendu
  ForgeLspClient (notification `forgeLsp/workspace/changed`), requêtes
  `forgeLsp/workspace/status|refresh`, DocumentStore (incrémental UTF-16,
  emoji = 2 unités, repli disque), LineIndex (bornes tolérantes),
  Scheduler (priorités, `-32800`, jeton), Logger (puits + rotation),
  MemoryBudget (LRU, basse mémoire), SymbolIndex/CrossLanguageSymbolIndex
  (contrats), LspServerFactory (stdio + socket, crochet de sous-classe),
  ServerOptions (--workspace/--stdio/--socket/--max-heap/--low-memory/
  --cache-dir/--log-level/--no-k2).
- `provider-api` : SPI ModelProvider (découverte, chargement, surveillance,
  fichiers de build) + FileWatching (amortissement d'rafale) +
  BuildFilesHash (algorithme-contrat pour Forge I-B et le script L7).
- `provider-static` : `.forge-lsp.json` (assouplissements signalés en
  notes) + Conventions (mode sans modèle annoncé, pas de kind Android
  prétendu sans namespace) ; repli conventions sur fichier invalide.
- `provider-file` : `.forge/workspace.json` (validation complète,
  fraîcheur par empreinte).
- `testing` : harnais en processus (deux lanceurs lsp4j sur tubes croisés
  — le VRAI filage JSON-RPC), client capturant, source scriptée.
- **Acceptation L2 prouvée (6/6)** : démarre ; initialize **74 ms**
  (< 300 ms) ; charge le modèle (statut + notification) ; recharge sur
  modification (amorti 150 ms, modules touchés annoncés) ; annule une
  requête par le VRAI `$/cancelRequest` (réponse -32800, arrêt
  coopératif) ; arrêt propre (source arrêtée).
- Leçons : Kotlin = commentaires IMBRIQUÉS (un « forgeLsp/test/* » dans
  un KDoc ouvre un commentaire — compilation cassée) ; lsp4j rejette les
  services locaux à délégation multiple (« Duplicate RPC method exit ») —
  sous-classer ForgeLspServer à la place ; les ids de requête lsp4j
  partent de 1 (incrementAndGet) ; `RemoteEndpoint` intercepte
  nativement `$/cancelRequest` (annulation du future → whenComplete →
  jeton) ; ids de `ServerCapabilities.textDocumentSync` en Either.
- 16 tests lsp-core + 5 provider-static + 5 provider-file + 6
  acceptation testing, `checkArchitecture` vert.

## Hors lot — diagnostics Forge appareil reçus et archivés (2026-12-08)

- Quatre rapports de diagnostic appareil (coquille 0.4.9, moteur 0.4.10,
  Samsung SM-A235M, Android 14 / SDK 34) : `kotlin-simple`,
  `application-kotlin` et `application-bibliotheque` échouent sur
  `compileKotlin` — *Failed resolution of: Ljava/lang/management/
  ManagementFactory;* (API JVM absente d'ART, référencée par
  kotlin-compiler-embeddable dexé) ; `application-android` (Java pur)
  construit jusqu'à l'APK signé. Tout le reste du pipeline
  (resolveDependencies, processResources, compileJava ECJ, dex,
  packageApk, signApk) est sain sur l'appareil.
- Archivage : `jjoblab/forge` — rapports bruts + synthèse dans
  `docs/diagnostics/2026-12-07-kotlin-managementfactory/` (PR #3
  fusionnée, commit `c165e50`) ; suivi ouvert dans l'issue forge #2.
- Décision du mainteneur : la correction Forge sera faite **plus tard ou
  en parallèle des lots L3 / L4 / L7** — L3 (`ecj-art`) publie précisément
  le savoir-faire « bibliothèques compilateur patchées pour ART » qui
  s'appliquera au compilateur Kotlin. Aucun travail moteur engagé
  maintenant.
- CI Forge vérifiée au passage : run 177 (tag v0.4.10) — les 4 jobs
  verts (tests, banc, hygiène, publication) ; `main` vert (run 176). Le
  run cache-precompile n° 2 (13:31 UTC, 2026-12-07) a échoué AVANT le
  correctif `9e25fee` (CWD du publieur) ; la prochaine exécution
  programmée (créneau du lundi) validera le correctif.

## Lot L7 — `provider-gradle` (2026-12-08)

- Branche `lot/L7-provider-gradle` ; le script Groovy
  `forge-lsp-model.init.gradle` (977 lignes) vit en RESSOURCE
  (`src/main/resources/forge-lsp/`), aucune dépendance de projet (ADR 0001) ;
  seule dépendance EXTERNE et de TEST : kotlinx-serialization-json-jvm
  (relire le JSON produit) — `checkArchitecture` VERT.
- ADR 0006 : Groovy (et non `.kts` — le KDoc de `BuildFilesHash` gravé au
  L2 le disait déjà), `generator` = `forge-lsp-gradle-init` 0.1.0,
  `freshness.modelHash` omis (fraîcheur gérée par provider-file),
  `buildFilesHash` = réimplémentation EXACTE de l'algorithme-contrat,
  erreurs de résolution → modèle PARTIEL + `diagnostics` (jamais de build
  cassée, jamais d'échec muet), périmètre AGP concentré, champs non fiables
  omis plutôt que devinés.
- La tâche `forgeLspModel` (projet racine) parcourt rootProject +
  subprojects : kinds `java-library`/`kotlin-jvm`/`android-application`/
  `android-library`, sourceSets (java/kotlin/resources/générées KSP/
  ViewBinding/BuildConfig), `language` (javaRelease, Kotlin complet),
  `dependencies` (compile/test lents, `aar-exploded` avec classes/rTxt/
  resDir/manifeste, modules projet, annotationProcessors, kspProcessors),
  bloc `android` (namespace, IDs, SDKs, platformJar, manifeste,
  resourceDirs, buildFeatures, variantes), écriture ATOMIQUE et CANONIQUE
  (listes triées, ordre des clés du schéma, indentation 2 — déterminisme).
- **Acceptation L7 prouvée (7/7 tests, tous exécutés en local)** :
  « Fixtures Gradle : modèle golden identique à l'attendu »
  (ProjetJavaSimpleTest — comparaison octet pour octet, empreinte
  `buildFilesHash` recalculée par double implémentation) ; « mode hors
  ligne » (ModeleHorsLigneTest — second passage `--offline`, MÊME modèle
  octet pour octet) ; « modèle partiel + `diagnostics` en cas d'erreur de
  résolution » (ResolutionEchoueeTest — dépendance introuvable, la tâche
  RÉUSSIT, diagnostic error) ; ET : multi-modules imbriqués `:a:b` +
  dépendance `:a:b` (MultiModulesImbriquesTest), Kotlin JVM (KotlinJvmTest),
  **Android réel AGP 8.5.2 avec SDK local** (ApplicationAndroidTest —
  kind, namespace, compileSdk/minSdk, platformJar, aar-exploded androidx ;
  `assumeTrue` sur le SDK : sauté honnêtement dans la CI GitHub sans SDK,
  exécuté pour de vrai ici), `--configuration-cache`
  (CacheConfigurationTest).
- Leçons : `Assume` n'existe pas dans kotlin.test (jupiter
  `Assumptions.assumeTrue`) ; les extensions kotlinx DOM (`.jsonArray`,
  `.jsonPrimitive.int`) exigent leurs imports ; `Process` n'expose pas
  `environment()` (sur le `ProcessBuilder`, avant `start()`) ; les tests
  sous-processus exigent `JAVA_HOME` dans l'environnement enfant.
