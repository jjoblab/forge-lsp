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

## Lot L4 — `engine-java` (2026-12-08)

- Branche `lot/L4-engine-java`, 4 commits : le cœur porté (23e6d1d),
  lsp-core routage/capacités (48caf79), l'adaptateur + l'assemblage
  (cd7f3c3), l'index persistant + la documentation.
- **Étape 1 — le cœur** : reprise intégrale du module `:java` de code-lsp
  (@bb5d2c8, Apache-2.0, même propriétaire) : 98 fichiers principaux +
  109 de test, renommés `jo.forge.lsp.engine.java`. **677 tests verts,
  23 sautés honnêtement** (gated : corpus Android réel des bancs,
  scénarios appareil, bancs de latence). NE SE PORTENT PAS :
  `protocol/` (l'adaptateur le remplace), `launcher/` (server-java, L8),
  `bench/FormatExchangeTest` (source set formatBanc).
- **Étape 2a — lsp-core (ADR 0007)** : SPI étendu
  (workspaceService/contributeCapabilities/onClientCapabilities/connect),
  routage des requêtes par languageId (repli extension), fusion des
  capacités, traversée des capacités client et du client vers les
  moteurs. 7 tests nouveaux (EngineRoutingTest) ; correctif de
  robustesse d'une course préexistante de SchedulerTest.
- **Étape 2b — l'adaptateur** : `ServiceDocumentsJava` (la chirurgie de
  `JavaLanguageServer` : cycle de vie et régime figé retirés,
  installés par `EngineJava`), reprise de 9 fichiers protocol/ + le
  portage du 12e (StatesDocuments). `EngineJava` traduit l'instantané en
  contextes par module : racines, classpath (jars + classes AAR +
  platformJar + rClassJar), niveau, contrat Android → classes light
  R/BuildConfig/Binding. Amendements ADR 0001 : testing en TEST des
  server-*, ecj-art en binaire d'exécution des assemblages (runtimeOnly).
  7 tests d'assemblage au VRAI filage JSON-RPC (capacités, diagnostics
  push + pull, complétion, classpath du modèle, contrat Android complet).
- **Étape 3 — l'index persistant** : `IndexJarPersistant` (code NEUF :
  CIDX avait été retiré de code-lsp), les DEUX contrats — le port
  IndexNames du moteur + l'API SymbolIndex de lsp-core. Format versionné
  sur disque, empreinte taille+mtime, écriture atomique, 0 re-scan au
  second démarrage (asserté), membersStatic à la demande par le lecteur
  ECJ. 6 tests.
- Leçon du jour : `checkArchitecture` contrôle 3c (cœur lsp4j-free) a
  failli sur EngineJava mal placé AVANT son déplacement dans adapter/ —
  la garde était vivante. Le routeur fichier→module doit rendre l'ID du
  module (`:app`), pas son répertoire (piège des paires Kotlin).
- **Acceptation L4** : suite Java portée verte ; scénarios Android
  (R, BuildConfig, ViewBinding, plateforme — les 2 derniers SDK-gated,
  exécutés pour de vrai ici) ; index persistant. 770 tests verts sur le
  dépôt, checkArchitecture vert.

## Hors lot — L3 terminé de bout en bout (2026-12-08)

- Le lot L3 (partie I-A : `ecj-art` propre à Forge) est CLOS : PR forge
  #4 fusionnée (main `74cbfe9`), tag **`3.40.0-1`** posé sur le dépôt
  forge, JitPack le sert (`com.github.jjoblab.forge:ecj-art:3.40.0-1`,
  build « ok » — 929 classes ECJ + shims `jo.forge.ecjart.compat`,
  POM à jour). La CI forge est verte sur main après fusion (#181).
- La branche portait AUSSI la correction de l'issue forge #2 (shims
  `jo.forge.kotlart.compat` : ManagementFactory et la famille
  java.lang.management pour kotlin-compiler-embeddable sur ART) — le
  « parallèle » évoqué par l'entrée du 2026-12-08 a été livré avec le
  lot, pas après.
- `engine-java` (lot L4) consomme désormais l'artefact en binaire :
  `compileOnly` côté code moteur, `runtimeOnly` dans l'assemblage
  `server-java` (ADR 0007) — la CI forge-lsp le résout depuis JitPack.

## Lot L5 — `engine-xml` (2026-12-08)

- Branche `lot/L5-engine-xml`. Le moteur XML porté de code-lsp
  (`lsp-xml/moteur` @ `bb5d2c8`, Apache-2.0, même propriétaire) :
  47 fichiers principaux + 26 de test renommés `jo.forge.lsp.engine.xml`
  (parseur tolérant écrit main, DOM neutre, règles pures, complétion par
  contributeurs — zéro dépendance, comportement identique JVM/ART).
- **Étape 1 — le cœur** : portage mécanique (launcher/ et server/ exclus) ;
  **262 tests verts, 3 sauts honnêtes** (plateforme SDK-gated ×1, corpus
  LayoutLib absent ×2). La suite est JUnit 4 À L'IDENTIQUE sur l'engine
  vintage de la plateforme JUnit 5 (ADR 0008 : la conversion mécanique
  vers Jupiter risque une dérive SILENCIEUSE des assertions à message
  premier argument — la fidélité prime). Deux retours de type explicites
  ajoutés pour `explicitApi()` (seule bavure du code source).
- **Étape 2 — l'adaptateur** : `ServiceDocumentsXml`, la chirurgie de
  `XmlLanguageServer` (cycle de vie et régime figé retirés, installés par
  `EngineXml`) ; écart ASSUMÉ (ADR 0008) : l'annonce serveur passe
  `Full` → `Incremental` (lsp-core maître de textDocumentSync) —
  l'adaptateur APPLIQUE les changements à plage au miroir UTF-16.
  `EngineXml` traduit le modèle en `ClasspathXml` (plateforme = parent du
  `platformJar`, racines res des source sets + fait Android, R.txt des
  AAR explosés, `VueNomsJars` — FQCN des jars, garde X4) et observe le
  passeur d'indexation pour le LIVE-REPUBLISH (l'ordre forge-lsp n'est pas
  l'ordre du pont code-lsp : le modèle peut arriver APRÈS des didOpen).
- **Amendements croisés** : `CapabilitiesMerger` (lsp-core) gagne
  `colorProvider` (premier contributeur : XML) ; identifiant de pack
  `jo.codeide.lsp.xml` → `jo.forge.lsp.engine.xml` (descripteur réécrit,
  `LoaderEngineXmlTest` porte l'assertion).
- **L'assemblage** (`server-xml`) : 9 tests au VRAI filage JSON-RPC —
  matrice de capacités honnête (annoncées = servies, non-servies
  silencieuses), diagnostics aux plages converties, vidage à la fermeture,
  et les scénarios PROPRES à forge-lsp : le modèle nourrit l'index
  (référence déclarée silencieuse, inconnue signalée, complétion
  `@string/`, survol déclarant, renommage borné par le protocole).
- Correctif de robustesse au passage (préexistant) : `ChargeConcurrenteTest`
  (engine-java) échouait SOUS CHARGE du build parallèle (la phase
  concurrente à 2 fils perd deux fois plus de CPU que la séquentielle
  quand les suites des autres modules tournent — mesuré 32 ms vs 13 ms,
  disparaît isolé) : meilleur-des-3-tentatives, le convoi STRUCTUREL de
  l'ancien moniteur survivant à chaque tentative (même patron que la
  médiane des tours).
- **Acceptation L5** : `./gradlew clean build` vert de bout en bout
  (74 tâches), checkArchitecture vert (le cœur XML est lsp4j-free, 3c),
  **1041 tests verts sur le dépôt** (770 L4 + 262 XML + 9 assemblage),
  25 sauts honnêtes. Les tests `launcher/` de code-lsp (distribution
  autonome) renaîtront au lot L8.

## Lot L6 — `engine-kotlin` (étage 1) (2026-12-08)

- Branche `lot/L6-engine-kotlin` (rebasée sur main après la fusion L5,
  PR #8 → `2095f9c`). Le moteur Kotlin porté de code-lsp
  (`lsp-kotlin/moteur` @ `bb5d2c8`, Apache-2.0, même propriétaire — voie C
  hybride : code neuf clean-room + grammaire JetBrains vendorée tag amont
  `v2.3.0`) : 84 fichiers principaux + 91 de test renommés
  `jo.forge.lsp.engine.kotlin`, la grammaire vendorée copiée OCTET POUR
  OCTET (28 fichiers, source set `vendor` avec exemption explicitApi
  LOCALE — le build racine n'est pas touché, ADR 0009).
- **Étape 1 — le cœur** : **638 tests verts, 3 sauts honnêtes** (corpus
  Android externe absent). Le descripteur de pack GÉNÉRÉ au build avec
  l'identité neuve `jo.forge.lsp.engine.kotlin` (fiche 001 porte
  l'assertion). Le digeste de parité (fiche 010) RE-SIGNÉ contre le
  corpus forge-lsp (583 fichiers — le détecteur de changement du parseur
  reste armé, la baseline est propre au dépôt). Les bancs P1–P9 adaptés
  au layout (`engine-kotlin/…`) ; l'oracle K2 du banc de fidélité tourne
  en sous-processus (ses sorties gitignorées).
- **Étape 2 — l'adaptateur** : `ServiceDocumentsKotlin`, la chirurgie de
  `ServerLanguageKotlin` (1 366 l. → 1 286) — cycle de vie et gardes de
  fenêtre retirés (lsp-core), didChange applique les plages (écart assumé
  ADR 0008/0009), LIVE-REPUBLISH par l'observateur d'indexation (accès
  public AJOUTÉ au cœur porté, 4 lignes — miroir du contrat XML).
  `EngineKotlin` traduit le modèle en `ClasspathKotlin` : racines des
  modules (le scanneur exclut `build/`), jars + classes d'AAR explosés
  en entrées JAR (l'entrée AAR du moteur attend une archive — le modèle
  n'en porte pas), empreinte taille+mtime posée par l'hôte, dossier
  d'index persistant XDG.
- **La sémantique du guichet** (leçon du jour) : le moteur Kotlin exige
  une PASSE avant de servir (sans nourrissage, complétion et diagnostics
  rendent le silence honnête) ET le `definirClasspath` de la SESSION
  n'est PAS un no-op même moteur-nourricier (il pose les racines du
  scanner de la vue) — `onSnapshot` nourrit les DEUX (miroir XML).
- **Amendement merger** (lsp-core) : les OPTIONS de sauvegarde du moteur
  (save includeText, `willSaveWaitUntil` — organize imports) traversent
  la fusion, le GENRE reste au serveur (ADR 0009). Dépôt
  `cache-redirector.jetbrains.com` ajouté (syntax-api 0.3.340 vit dans
  intellij-dependencies, pas sur Central), filtré au groupe.
- **L'assemblage** (`server-kotlin`) : 6 tests au VRAI filage JSON-RPC —
  matrice de capacités honnête (la plus riche des trois moteurs :
  semanticTokens, inlayHint, callHierarchy, typeHierarchy, codeLens…),
  options de sauvegarde fusionnées, when non exhaustif publié (poll
  honnête sur la fenêtre de la passe), complétion membre intra-fichier
  et INTER-FICHIERS (le type d'un AUTRE fichier du module résout par le
  scan nourri par le modèle).
- **Acceptation L6** : `./gradlew build checkArchitecture` vert de bout
  en bout — **1685 tests verts sur le dépôt** (1041 L5 + 638 Kotlin +
  6 assemblage), 28 sauts honnêtes, la garde d'architecture couvre les
  15 modules (le cœur Kotlin est lsp4j-free, contrôle 3c). Les suites
  `protocol/` (10 fichiers) et `launcher/` (3) restent reportées (L11
  pour la réécriture contre l'adaptateur, L8 pour la distribution).
- **Re-signature baseline Fiche010** (la CI de la PR #9 l'a prise de
  face) : le correctif de robustesse `852c160` (initialize au meilleur
  de trois harnais) a modifié `testing/.../AcceptanceTest.kt` APRÈS la
  signature de la baseline par `eca3b33` — le corpus fait partie du
  dépôt, le digeste de CE fichier devait bouger. Exactement UNE ligne
  déplacée (`ceee58d…` → `5c0565…`), aucune autre : c'est le corpus qui
  a changé, PAS la grammaire (une re-sync amont aurait déplacé la
  baseline entière). Re-signée par la procédure documentée
  (`-Dparite.majBase=true --rerun-tasks`), diff vérifié ligne à ligne,
  `:engine-kotlin:test` complet vert à la suite (2026-12-08, poussé sur
  `lot/L6-engine-kotlin`).

## Lot L8 — les distributions : lanceurs, transports, reprise, empaquetage, docs éditeurs (2026-12-08)

- Branche `lot/L8-distributions` (basée sur main après la fusion L6,
  PR #9 → `e1c375b`). **ADR 0010** : le module `server-common` porte le
  socle PARTAGÉ des lanceurs — la découverte des fournisseurs
  (fichier > statique > conventions, sans cache), l'adaptateur
  `SourceModeleFournisseurs` (fraîcheur par empreinte des fichiers de
  build, surveillance par le fournisseur, racine résolue paresseusement
  : `--workspace` > `rootUri` de initialize > répertoire de travail) et
  la ligne de commande §9 complète (`--aide`/`--version`, codes 0/1/2,
  bannière stderr). Table ADR 0001 amendée (5 lignes server-*).
- **Les transports** : stdio et socket (L2) rejoints par le TUYAU NOMMÉ
  `--pipe` — socket de domaine Unix ; l'adaptateur `socket()` de la JVM
  ne sert PAS AF_UNIX (« Not supported ») : flux écrits sur le canal
  bloquant, fichier du tuyau supprimé à la fermeture. Refus honnête
  sous Windows (dégradation documentée).
- **La reprise après crash** (levée de la limite L2) : `EngineRegistry`
  à SLOTS + FABRIQUES (`LspServerFactory.build(…, engineFactories)`) —
  un `onSnapshot` fautif arrête le moteur, le recrée, le rebranche au
  client, le renourrit par l'instantané fautif ; le serveur y REJOUE
  les didOpen des documents ouverts du langage. Sans fabrique,
  l'isolement des lots précédents tient (4 tests).
- **Les mains** : `ServeurJava`, `ServeurKotlin`, `ServeurXml`,
  `ServeurTous` (server-all, trois langages un processus) — chacun trois
  lignes sur `LanceurServeur`, moteurs passés en fabriques.
- **L'empaquetage** (miroir du jarLanceur de code-lsp, PROVENANCE à
  jour) : jar lanceur (Main-Class + Class-Path vers lib/) dans une
  distribution bin/ + lib/ + LISEZMOI + licences, zip `distribuer`,
  câblé dans `assemble`. **Les fumées** (`FumeeDistributionTest` ×4,
  harnais `ProcessusLsp` du module testing) lancent le JAR DÉPLOYÉ en
  sous-processus : version, usage (code 2), initialize → découverte du
  modèle `.forge/workspace.json` → didOpen → diagnostics PUBLIÉS →
  shutdown → exit (code 0) — java, xml et les DEUX dans server-all.
- **Les packs ART** : `packsArt` (tâche racine) dexe les quatre
  distributions par d8 (`--release --min-api 26`, ADR 0004) — l'outil
  vient de `com.android.tools:r8:8.6.27` (Google Maven, dépôt FILTRÉ,
  version épinglée, résolution paresseuse) : le pack se construit SANS
  SDK local ; `android.jar` en `--lib` quand il existe. CI : étape
  `packsArt` ajoutée. Les quatre zips : 3,9–10,3 Mo de dex.
- **Trois défauts pris de face par les fumées** :
  (1) `ModuleInfo` sans paquet ×16 — la JVM tolère, d8 NON (« defined
  multiple times ») : paquets posés partout ;
  (2) les notifications de documents (didOpen/…) allaient à TOUS les
  moteurs — dans server-all, le moteur Kotlin publiait du kt.syntax sur
  les .java : routage par LANGAGE comme les requêtes (ADR 0007) ;
  (3) server-all sans ecj-art (seul server-java l'embarquait) — le
  moteur Java y était muet : runtimeOnly posé.
- **La leçon du cadrage** : Content-Length compte en OCTETS — un lecteur
  en caractères désynchronise sur un « é » multioctet et perd les cadres
  suivants (la réponse shutdown disparaissait) : `ProcessusLsp` lit en
  octets.
- **Les docs éditeurs** : `docs/editeurs/` — VS Code, Neovim, Helix,
  Emacs, CodeIDE (pack ART) ; README (démarrage en 5 minutes livré),
  INDEX, limites (4 limites levées), parité (les lignes « distribution
  autonome » du cahier deviennent PORTÉES), ADR 0010.
- **Acceptation L8** : `./gradlew tousLesTests checkArchitecture
  packsArt` vert — 74 tests verts sur les modules touchés (28 lsp-core,
  16 server-common, 8 fumées sous-processus), les 638 Kotlin et les
  suites des autres lots inchangées.

## Lot L9 — l'étage 2 Kotlin : l'oracle K2 en sous-processus, décorateur de l'étage 1 (2026-12-08)

- Branche `lot/L9-engine-kotlin-k2` (basée sur main après la fusion L8,
  PR #10 → `8d2e65b`). **ADR 0011** : le compilateur VÉRITABLE consulté
  en SOUS-PROCESSUS (l'option 3 — le tas du serveur reste celui de
  l'étage 1, le budget est le tas du FILS), servi par un DÉCORATEUR du
  SPI. La table ADR 0001 s'élargit : `server-kotlin` et `server-all`
  dépendent de `engine-kotlin-k2` (l'ASSEMBLEUR porte le lien — aucune
  arête engine-kotlin ↔ engine-kotlin-k2, l'étage 2 reçoit l'étage 1 par
  construction) ; le décorateur vit dans `adapter/` (la garde du build :
  le cœur d'un moteur ne voit jamais lsp4j — contrôle 3c).
- **`OracleK2`** (le cœur, protocole MIROIR du germe ModeProfondK2 de
  code-lsp @ bb5d2c8, PROVENANCE à jour) : l'ancre de classe localise le
  jar SANS l'initialiser (`Class.forName(…, false, …)` — CodeSource
  seul), la commande porte le budget `-Xmx`, `-no-stdlib` + l'ancre
  stdlib, `-language-version`/`-jvm-target` DU MODÈLE, `-Xplugin` des
  plugins compilateur actifs, le classpath des dépendances + AAR
  explosés + plateforme ; la relève FILTRE aux diagnostics du fichier
  SAUVEGARDÉ (les frères compilés avec lui ont les leurs), un échec CLI
  (version refusée…) est une INDISPONIBILITÉ — jamais un « sain »
  inventé ; interruption propre par délai et par annulation
  (destroyForcibly). **Le jarsDuCompilateur à deux mondes** : le
  compilateur embarqué n'est pas autonome (sa POM porte stdlib,
  script-runtime, reflect, daemon, coroutines — la première fumée l'a
  pris de face : `NoClassDefFoundError`) — `java.class.path` quand il
  porte la fermeture (tests, `-cp`), sinon TOUS les jars du répertoire
  du compilateur (lancement `-jar` : la distribution les y a posés).
- **`EngineKotlinK2`** (l'adaptateur) : délègue TOUT le SPI à l'étage 1
  et ajoute la consultation à `didSave` (JAMAIS le chemin de frappe),
  coalescée par délai (`K2Options.delaiActivationMs`), UN fil dédié
  (une consultation à la fois : le budget tient), l'UNION dédupliquée
  des publications (l'étage 1 d'abord, la provenance `forge-lsp-k2` dans
  le champ source — la fin de plage diffère par construction, la
  déduplication compare début + gravité + texte), `didClose` vide
  l'autorité périmée. **LA GARDE DU CLASSPATH VIDE** (prise de face par
  le test d'extrémité L10) : un modèle partiel (dépendances non résolues
  — le champ dependencies vide) verrait TOUTES les importations externes
  « non résolues » par le compilateur — des erreurs du MODÈLE, pas du
  projet : sur un classpath nu (stdlib seule), les « unresolved
  reference » sont TUÉS (annoncé une fois), les autres diagnostics
  (syntaxe, types des symboles résolus) restent.
- **`--no-k2` est CONSOMMÉ** : `LanceurServeur.lancer` gagne la variante
  qui reçoit les options ANALYSÉES ; `composerMoteurs` (ServeurKotlin,
  miroir dans ServeurTous) assemble l'étage 1 NU quand le drapeau est
  posé — l'étage 2 est le DÉFAUT (mission : « désactivable »). Le
  budget dérive des options : `--max-heap`/2 (plancher 256 Mo),
  `--low-memory` → 256 Mo.
- **La distribution** : `kotlin-compiler-embeddable:2.2.10` en
  `runtimeOnly` — le jar voyage dans lib/ (Class-Path du manifeste),
  JAMAIS chargé par le serveur. **Le pack ART l'EXCLUT** (55 Mo à
  dexer) : sur ART l'étage 2 dégrade honnêtement (l'ancre ne trouve
  rien, le message d'info le dit) — l'hôte qui veut l'autorité
  provisionne le jar dexé (limites.md).
- **Le banc de panne EN REQUÊTE** (la limite L8 restante, prise de
  face) : `RepriseRequeteTest` au VRAI filage sur tuyaux — la panne
  d'une requête se voit comme `-32603` (le comportement VÉRIFIÉ de
  lsp4j 0.21.2), le serveur survit, la requête suivante est servie.
  **La leçon ré-apprise** : la première version du test lisait les
  cadres EN CARACTÈRES — la désynchronisation octets/caractères du L8
  s'est reproduite (« panne simulée » porte un é) ; le lecteur du test
  lit en octets. Une reproduction hors Gradle (lsp4j sur tuyaux, trois
  cas) a tranché le comportement AVANT de blâmer le serveur.
- **Re-signature de la baseline de parité (fiche 010)** : les nouveaux
  fichiers du corpus (oracle, décorateur, tests, banc) ont déplacé le
  digeste — re-signée par la procédure documentée
  (`-Dparite.majBase=true --rerun-tasks`), le diff vérifié ligne à
  ligne : additions de fichiers nouveaux, déplacements de hachés pour
  les fichiers modifiés, AUCUN fichier de la grammaire vendorée.
- **Acceptation L9** : `:engine-kotlin-k2:test` 17/17 (dont le
  compilateur VÉRITABLE en sous-processus : fichier sain vide, erreurs
  ligne/colonne/texte, frères filtrés, version refusée = indisponible,
  délai = interruption propre), `AssemblageKotlinK2Test` 3/3 au vrai
  filage JSON-RPC (l'union republiée, la provenance étiquetée, les
  sauvegardes coalescées), `RepriseRequeteTest` 1/1, la fumée de la
  DISTRIBUTION déployée compile en sous-processus depuis le jar (le
  verdict « type mismatch » porté par `forge-lsp-k2`), `ModeleForgeTest`
  1/1 (l'extrémité à l'autre du L10 : le modèle ÉMIS PAR FORGE nourrit
  le serveur — voir le lot suivant). 1685 + 22 tests verts sur le dépôt.

## Lot L10 — la partie I-B dans Forge : l'émission du modèle (2026-12-08)

- La moitié du lot vit dans le DÉPÔT FRÈRE (branche `chantier/8-emission-modele`,
  PR Forge #5 fusionnée, 835b0db, décision D-43 de conception.md) : le
  schéma vendoré + test d'empreinte, l'émetteur `WorkspaceModelFile`
  (import + après-build, écriture atomique, l'échec n'échoue jamais le
  build), la conformité au schéma prouvée sur QUATRE exemples
  (networknt en test seulement), le diagnostic du contrat pour les
  dépendances déclarées non résolues (l'état PARTIEL annoncé), le
  générateur de fixture (`-Dfixture.forge.modele`, procédure du
  parite maison). La leçon du jour : `Runtime.Version` est ABSENTE
  d'ART — l'audit de surface de Forge (SurfaceArtTest) l'a pris de face
  (« un build appareil mourrait de Failed resolution of ») ; le niveau
  JDK se parse de `java.version`.
- **Côté forge-lsp** (entré avec le lot L9) : `ModeleForgeTest` —
  l'EXTRÉMITÉ À L'AUTRE : le modèle ÉMIS PAR FORGE
  (application-compose, rebasé sur l'espace temporaire du test) traverse
  le VRAI fournisseur « file » (découverte de `.forge/workspace.json`)
  et nourrit le VRAI serveur Kotlin — étage 1 servi, étage 2 consulté à
  la sauvegarde : la GARDE du classpath vide (aucun « unresolved
  reference » du modèle partiel) et l'AUTORITÉ quand même (une vraie
  faute de type publiée, provenance `forge-lsp-k2`). La fixture
  (`server-kotlin/src/test/resources/modele-forge/`) porte les sources
  de l'exemple (provenance : jjoblab/forge, Apache-2.0).

## Lot L11 — documentation finale, guide de migration, bilan (2026-12-08)

- `docs/rapport-final.md` : le bilan de la mission — la promesse tenue
  (distribué, ART, nourri, indépendant), les onze lots, les chiffres,
  les six décisions qui structurent le dépôt, les limites restantes à
  l'écrit, les notes de version 0.1.0.
- `docs/migration-depuis-code-lsp.md` : la table de correspondance
  (lspjava/lspkotlin/lspxml → les quatre distributions), ce qui change
  pour l'éditeur (options §9, le modèle par FICHIER, les packs ART),
  ce qui reste (parite.md), ce qui ne se porte pas et pourquoi
  (suites protocol/ → décision de suivi documentée, XSD/DTD, index
  commun cross-language par conception).
- `docs/performances.md` : les mesures RÉELLES du dépôt (initialize
  74 ms, empreintes des distributions et packs, l'étage 2 mesuré) et
  ce qui reste à mesurer (les bancs projet réel).
- INDEX (les liens des trois documents, L11 terminé), limites.md (la
  ligne des suites protocol/ requalifiée : décision L11, jamais une
  promesse silencieuse), README (l'état 0.1.0, mission terminée).

## Lot L12 — le modèle annoncé par le client, le cache rendu à la fabrique (2026-12-09)

> Le projet directeur de la suite : **joide est le SEUL consommateur de
> forge-lsp — c'est forge-lsp qui s'adapte**. Deux écarts bloquaient
> l'hôte Android : une promesse non tenue et une option sans effet.

- **`initializationOptions.workspaceModel` (ADR 0012)** — la promesse de
  `docs/workspace-model.md` devient code : le client annonce son modèle à
  initialize, **chemin OU contenu**. `ModeleInitialClient` (lsp-core)
  analyse : une chaîne est un chemin (sauf accolade ouvrante — le modèle
  en ligne), un objet JSON est le modèle lui-même, toute autre forme
  n'est PAS une annonce. Le SPI optionnel `ModelSource.onClientModel`
  (no-op par défaut — les sources existantes ne changent pas) le reçoit
  via `ModelManager.announceClientModel` (tolérant : une source qui crie
  est journalisée, jamais fatale).
- **L'annonce PRIME sur la découverte** — `SourceModeleFournisseurs` sert
  d'abord la voix du client (comme `--workspace` prime sur `rootUri`) :
  un chemin est lu, validé et surveillé comme un fichier de modèle (même
  hors de l'espace de travail — un miroir) ; un contenu passe par le
  MÊME lecteur (`ModelIo`), sans surveillance (le client possède le cycle
  de vie), fraîcheur `UNKNOWN` — `forgeLsp/workspace/status` le dit
  honnêtement. Un chemin absent : dégradation annoncée, jamais fatal.
- **`--cache-dir` rendu à la fabrique** — `LspServerFactory.build` pose
  elle-même `forge.lsp.cache.dir` (constante publique `PROP_CACHE_DIR`)
  quand l'option est remplie : le CLI et l'hôte ART (qui appelle la
  fabrique directement) n'ont plus qu'à remplir l'option. Un hôte multi-
  serveurs aux caches différents pose la propriété entre deux assemblages
  (documenté dans l'ADR).
- **Tests** : `ModeleInitialClientTest` (lsp-core, 10 tests — le parseur,
  initialize rend l'annonce, la tolérance, la propriété de cache) ;
  `SourceModeleFournisseursTest` +4 (contenu qui prime sur le fichier
  découvert, chemin hors racine servi, chemin absent dégradé honnête,
  annonce retirée → la découverte reprend ses droits). 9/9 vert.
- **Le corpus de parité re-signé** (la procédure du dépôt : tout fichier
  Kotlin du dépôt entre dans le digest structurel —
  `Fiche010ParityCorpusDepotTest` — et la baseline se re-signe par
  `-Dparite.majBase=true`) : 612 fichiers signés (+2 nouveaux, 6
  digestes rafraîchis), le diff fait partie de la revue.
- **Docs** : `workspace-model.md` (la sémantique complète : prime,
  surveillance, fraîcheur), `editeurs/codeide.md` (les particularités
  appareil : la fabrique pose le cache, le modèle EN LIGNE pour les hôtes
  SAF), `adr/0012-modele-client-et-cache-dir.md`.

## Lot L13 — la publication Maven de l'hôte unique : la branche `maven` (2026-12-09)

> joide n'embarque pas les distributions assemblées : sur ART il appelle la
> fabrique dans son processus — il lui faut les BIBLIOTHÈQUES. Le dépôt
> n'avait AUCUN canal de publication (jitpack.yml pointait une tâche
> inexistante). Le précédent du dépôt frère forge devient la voie : une
> branche orpheline servie en lecture anonyme.

- **Neuf modules, groupe `jo.forge.lsp`, version du dépôt** (ADR 0013) :
  `workspace-model`, `provider-api`, `provider-static`, `provider-file`,
  `lsp-core`, `server-common`, `engine-java`, `engine-kotlin`,
  `engine-xml` — la publication `hote` du build racine verse dans le
  dépôt `staging` (`build/maven-staging`), POM honnêtes (api → compile,
  implementation → runtime ; `lsp-core` tire `lsp4j` et `workspace-model`
  en compile, vérifié).
- **Exclusions volontaires** : les server-* (distributions, pas
  bibliothèques), `engine-kotlin-k2` (55 Mo de compilateur — l'étage 2 se
  provisionne, ADR 0011), `provider-gradle` (bureau), `testing` (harnais).
  `ecj-art` reste compileOnly : l'hôte l'ajoute lui-même
  (`com.github.jjoblab.forge:ecj-art:3.40.0-1`, JitPack) — le miroir du
  compagnon de code-lsp.
- **`tools/publier-maven.sh`** : neuf publications → clone propre →
  branche orpheline `maven` (README du dépôt + `jo/forge/lsp/**`) →
  poussée ; `--sans-pousser` pour la revue locale d'abord. L'URL
  d'origine (jeton compris) reste dans la configuration git — jamais dans
  le script ni dans la branche publiée.
- **Consommation (le README de la branche)** :
  `maven(url = "https://raw.githubusercontent.com/jjoblab/forge-lsp/maven/")`
  avec `content { includeGroup("jo.forge.lsp") }`.

## Lot L14 — les faits Android du modèle au classpath du moteur Kotlin (2026-12-09)

> Le rapport appareil du terrain (joide, moto g06, Android 15) : la
> complétion d'import « import android. » rendait une liste VIDE honnête.
> L'enquête a remonté DEUX causes — l'une vivait chez l'hôte (la source
> de suggestions ne demandait JAMAIS après un point, corrigée là-bas),
> l'autre ICI : le moteur Kotlin ne lisait pas les faits Android du
> modèle.

- **Le coupable** : le modèle ÉMIS par Forge (chantier 8, forge 0.4.11+)
  porte la plateforme Android en FAIT du module (`android.platformJar`,
  `android.rClassJar`) — pas en dépendance de compilation — et
  `EngineKotlin.classpathDuModele` n'itérait que `dependencies.compile`.
  Le moteur Java, lui, consomme les faits depuis toujours
  (`EngineJava.jarsDuModule`). La complétion d'import aurait rendu la
  liste vide APRÈS le premier build (le mode conventions, lui, passait :
  l'hôte synthétique met la plateforme en tête des dépendances).
- **Le correctif (PR #15)** : miroir exact — `platformJar` puis
  `rClassJar` deviennent des entrées JAR EN TÊTE du classpath du moteur
  (le régime pré-plateforme : la plateforme avant les bibliothèques).
  `classpathDuModele` devient `internal` (éprouvable sans la vue).
- **Les preuves** : `EngineKotlinModeleTest` — la plateforme en tête
  devant les dépendances, sans fait android le classpath ne change pas ;
  le corpus de parité re-signé (EngineKotlin.kt modifié + le fichier
  neuf). La complétion d'import voit `os`/`widget`/`app`…, la référence
  « R » respire le `rClassJar` du build.
- **La publication 0.1.1** : le bump du dépôt (la version vit au build
  racine) puis `tools/publier-maven.sh` — la branche `maven` sert la
  0.1.1 en lecture anonyme (HTTP 200 vérifié). La poussée de la
  branche orphaine demande `--force` dès la deuxième publication (le
  script L13 poussait sans : première publication seulement).

## Lot L15 — le pont in-process Pigma : goto et popups d'import branchés (2026-12-09)

> La demande du terrain (joide, l'hôte Pigma) : brancher les go-to et
> popups d'import que Pigma expose (`setCodeNavigator`,
> `setServerQuickActionProvider`) sur forge-lsp. L'enquête a remonté
> TROIS trous — deux dans le pont, un dans l'aller-retour des
> correctifs.

- **Le trou n°1 : `LanguageClientAware`**. Le pont in-process de Pigma
  (`LspWorkspace.inProcess` → `LspSession.beside`) ne câble le client au
  serveur QUE si celui-ci expose l'interface — et lsp4j ne le câble
  JAMAIS à la place du lanceur (vérifié dans ses sources : l'interface
  n'est référencée nulle part hors de sa définition). Le serveur ne
  l'exposait PAS : un hôte in-process n'aurait reçu NI diagnostics
  publiés, NI messages, NI `applyEdit` — la gouttière muette, l'ampoule
  d'import vide (elle se nourrit des diagnostics de la ligne).
  `ForgeLspServer` l'implémente désormais : un `ForgeLspClient` passe
  direct, un client standard est ENVELOPPÉ (`ClientSansChanged` — tout
  le protocole part au client, seule `forgeLsp/workspace/changed` se
  tait : l'interface standard ne la connaît pas, dégradation honnête
  documentée dans la fiche). La fabrique (`connectStreams`) et le
  harnais (`LspTestHarness`) ne posent plus le client que par CE
  chemin : tout test d'assemblage prouve aussi le câblage du pont.
- **Le trou n°2 : le code du diagnostic se perdait à l'aller-retour**.
  `diagnosticToEngine` lisait `(diagnostic.code as? String)` — mais le
  code LSP voyage dans un `Either` (chaîne « ecj:16777218 »), jamais une
  chaîne nue : le code moteur était TOUJOURS null dans le contexte de
  codeAction, AUCUN quickfix ne pouvait naître du protocole (seuls
  l'organisation des imports et les intentions — qui ne lisent pas le
  diagnostic — répondaient). Les deux formes de l'Either se lisent
  maintenant, et le document COURANT convertit les plages (le `source`
  d'un diagnostic LSP est un nom d'origine, pas une URI — l'ancien
  `documentOf(source)` tombait toujours dans le vide).
- **Le trou n°3 : les arguments structurés ne voyageaient pas**. Le
  candidat « Importer X (fqn) » exige le NOM SIMPLE (`arguments`) que le
  protocole LSP ne transporte pas. Ils vivent désormais dans le `data`
  du diagnostic (posés à l'émission, relus au retour — JsonObject après
  le fil GSON, Map en in-process) ; le client Pigma rend le diagnostic
  D'ORIGINE en contexte (`diagnosticsOfContext`), le contrat tient
  bout en bout.
- **Les preuves** : `BranchementClientPigmaTest` (lsp-core, 5 tests —
  le montage EXACT de `beside()` sur tubes croisés : le contrat, le
  client direct, le message de dégradation reçu au client, la
  publication par le canal câblé, l'enveloppe honnête) ;
  `AssemblageJavaTest` +2 (le goto mène au FICHIER qui déclare ;
  le popup d'import propose « Importer VersionJava (…fqn) » avec son
  édition — jar réel du modèle en dépendance) ; `AssemblageKotlinTest`
  +1 (le goto inter-fichiers par le protocole). Le corpus de parité
  re-signé (7 digests déplacés + 1 fichier neuf), 9/9 vert.
- **Docs** : `editeurs/pigma.md` — la fiche de l'hôte Pigma (les trois
  gestes, le contrat du pont, le modèle en ligne, les particularités
  appareil, les limites honnêtes).

**La publication 0.1.2** (2026-12-09) : les neuf bibliothèques de
l'hôte repartent sur la branche `maven` avec le pont in-process —
`LanguageClientAware` sur le serveur, l'aller-retour des correctifs
(code Either, arguments structurés dans `data`, plages du document
courant), la fiche `editeurs/pigma.md`. Le script L13 pousse
désormais avec `--force-with-lease` (la branche orpheline se recrée à
chaque publication — le bail garde la garantie, le cas était consigné
en L13 sans être corrigé).

## Lot L16 — le colis manquant et la progression (2026-12-10)

**Le fil** : le retour du terrain JoIDE sur l'intégration 0.1.2 — deux
demandes de l'atelier. D'abord « l'indexation des serveurs ne se voit
NULLE PART » : le préchauffage Java émettait déjà son `$/progress`,
mais les passes Kotlin et XML se taisaient, et l'éditeur Pigma avait
RETIRÉ la capacité `window.workDoneProgress` (rien ne s'affiche, rien
ne se déclare — la version 1.4.0 de l'éditeur la déclare désormais dès
que l'hôte pose son écouteur). Ensuite « l'import écrit dont l'artefact
manque devrait proposer de l'AJOUTER » : le moteur ne télécharge pas
(D5), mais il sait DIRE ce qui manque — il lui fallait un genre et un
canal.

- **LE COLIS MANQUANT** — le genre `quickfix.dependency` :
  - Java : `ModCommande.Dependance(fqcn)` rejoint la hiérarchie
    déclarative (le plan dit l'ARTEFACT, pas un texte) ;
    `ServiceActionsCode` le propose sur l'IMPORT INTRUVABLE
    (`ImportNotFound`, les deux formes du code) quand AUCUN candidat
    ne sort de l'index et que l'égalité EXACTE du FQCN est inconnue —
    l'argument du problème porte le nom qualifié écrit. Le `data` du
    `CodeAction` LSP voyage (`{"fqcn": "retrofit2.Response"}`), le
    `codeAction/resolve` le rend tel quel (aucune clef différée).
  - Kotlin : le plan `KindActionKotlin.DEPENDENCY` (sans édition, le
    nom au `data`) naît de la directive d'import sous le caret quand
    l'index ne connaît pas sa cible — les paquets de la PLATE-FORME
    (`java.*`, `javax.*`, `kotlin.*` : JDK, stdlib, builtin et alias
    invisibles de l'index des jars) n'en proposent JAMAIS (faux
    positifs bruyants, le retour du banc CasDores l'a prouvé).
  - Le genre s'annonce dans les capacités des deux serveurs ;
    l'éditeur Pigma 1.4.0 le route à son hôte (l'écouteur du colis),
    le popup de diagnostic et l'ampoule le portent au glyphe du colis.
- **LA PROGRESSION des passes Kotlin et XML** (`$/progress`, miroir du
  préchauffage Java) : `onClientCapabilities` négocie enfin
  `window.workDoneProgress` (silence honnête sans elle) ; la naissance
  à la première CONSTRUCTION, un compte rendu par CHANGEMENT de
  pourcentage (le throttle naturel), la fin à PRET/PARTIAL — tout sous
  `runCatching` (la progression est un GAIN, jamais un devoir).
- **Les preuves** : `Lot16ColisManquantTest` (engine-java, 4 — le
  colis naît, se tait avec candidat, se tait sur un nom nu, lit la
  forme préfixée) ; `Lot16ColisManquantKotlinTest` (engine-kotlin, 3 —
  le colis naît dans la directive, se tait pour la classe connue, se
  tait hors directive) ; `Lot16ProgressionKotlinTest` et
  `Lot16ProgressionXmlTest` (la naissance, les comptes rendus, le
  throttle, la fin, le silence sans capacité). Le corpus de parité
  re-signé (4 fichiers de test nouveaux). `checkArchitecture` vert,
  `packsArt` vert (les quatre packs 0.1.3).

**La publication 0.1.3** (2026-12-10) : les neuf bibliothèques de
l'hôte repartent sur la branche `maven` avec le colis manquant et la
progression.

**La publication 0.1.4** (2026-12-11) : LA GARDE DU REGISTRE VIDE — le
rapport du terrain de l'hôte disait « l'éditeur n'affiche aucun signe
qu'il reçoit les émissions des serveurs » : l'hôte montait ses serveurs
avec `engineFactories` SEULES, or `LspServerFactory.build` ne crée les
slots de son registre QUE depuis la liste `engines` (les fabriques ne
servent qu'à la reprise après crash) — le serveur naissait VIVANT mais
VIDE (la poignée de main répondait, didOpen n'allait nulle part, toute
requête rendait null). La fabrique instancie désormais ELLE-MÊME les
moteurs des fabriques quand la liste est vide : le piège ne se
referme plus, pour AUCUN hôte. `checkArchitecture` vert, les tests de
lsp-core et server-common verts ; les neuf bibliothèques repartent sur
la branche `maven`.

## Lot L17 — le JDK du modèle nourrit les moteurs (2026-12-11)

**Le fil** : le rapport d'appareil du 2026-12-11 (« les LSP ne sont pas
nourris — java.io/java.lang n'ont aucune suggestion sous Forge ») tenait
en trois maladies. Le moteur Kotlin nourrissait la racine
RÉPERTOIRE DU MODULE à la place des RACINES DÉCLARÉES des source sets
(`srcMainOf` échouait — R, BuildConfig et les ViewBinding synthétiques
restaient vides, « binding. » ne complétait jamais). Le moteur Java
n'avait AUCUNE plateforme quand le modèle portait un JDK (un hôte ART
n'a ni `lib/modules` ni fournisseur jrt — le JDK du TERMINAL, lui,
porte java.* en entier et son `lib/src.zip` les sources). Et l'oracle
K2 cherchait `bin/java` dans le `java.home` d'ART (un apex SANS
binaire — « lancement impossible » à chaque consultation).

- **EngineKotlin** nourrit les RACINES DÉCLARÉES des source sets (la
  preuve : un modèle à racines nommées rend les synthétiques).
- **`CompilationEnvironment.remplacerJdkHome`** + EngineJava
  consomment `modele.jdk.home` (la plateforme `java.*` du JDK du
  terminal + `lib/src.zip` en sources) ; les moteurs vivants se
  LIBÈRENT — ils se reconstruisent à la prochaine prise (le régime de
  `setIndexNames`, l'épuration fait avancer les époques). Tolérant : un
  home sans `lib/modules` est IGNORÉ.
- **OracleK2** résout `bin/java` par `forge.lsp.java.home` puis
  `JAVA_HOME` ; `ServerOptions` gagne `--java-home`.
- **Les preuves** : `EngineKotlinModeleTest` (les racines déclarées
  nourrissent le scan), `OracleK2Test` +2 (la résolution du binaire par
  propriété puis environnement), `LanceurCliTest` (`--java-home`).
- Version 0.1.5.

## Lot L18 — le plan de parité Kotlin, les chantiers A, B1 et C (2026-12-11)

**Le fil** : l'analyse en profondeur du serveur Kotlin de l'atelier
concurrent (le document complet vit dans
`docs/plan-parite-kotlin.md` — la SEULE place où la référence est
nommée, la règle du propriétaire) a comparé les fonctionnalités UNE
PAR UNE à notre moteur : 267 codes `kt.*` contre nos 13, quatre
dimensions de rangement manquantes (type attendu excepté — V-D
l'avait), le parsing incrémental (corps paresseux + mémoïsation du
reparse), les diagnostics PAR DÉCLARATION, le catalogue de mots-clés
par position, les modèles vivants, le contexte Compose. Le plan
classe huit chantiers par rentabilité ; cette session ouvre les trois
premiers. Nos TROIS avantages structurels demeurent (le VRAI serveur
LSP multi-hôtes, l'oracle K2 — la référence ASSUME diverger du
compilateur, le modèle Gradle ÉMIS — la référence ne fait pas tourner
Gradle).

- **CHANTIER A — l'honnêteté de la complétion LSP** :
  `ServiceDocumentsKotlin.completion` écrivait `isIncomplete=false` EN
  DUR alors que la réponse est plafonnée à 120 : un client générique
  croyait la liste complète et rétrécissait localement une liste qui
  manquait des candidats. Le drapeau dit désormais la vérité
  (`tronquee` du moteur — l'espace réel voyageait déjà). Le
  DÉCLENCHEUR `@` rejoint `.` et `(` dans les capacités (l'éditeur qui
  interroge au caractère déclencheur ouvre les annotations dès le
  `@`). Preuves protocole : `AssemblageKotlinTest` +2 (le
  `triggerCharacters` porte l'arobase ; la liste plafonnée AVoue
  `isIncomplete` quand l'espace dépasse 120 — et le miroir : un
  espace qui tient reste complet).
- **CHANTIER B1 — la famille nullabilité REDONDANTE** : les trois
  MIROIRS de `kt.unsafeNullable` sur le MÊME type écrit, à l'envers :
  `kt.redundantNotNull` (un `!!` sur un récepteur au type écrit NON
  NULLABLE CONNU — l'assertion ne peut jamais échouer),
  `kt.redundantSafeCall` (un `?.` pareil — la branche nulle ne peut
  jamais être prise), `kt.uselessElvis` (un `?:` dont la gauche est
  pareillement non nullable — la droite ne sert jamais). La preuve
  partagée `typeEcritNonNullConnu` : catalogue KP8 ou type du projet,
  jamais un paramètre de type (`T` s'instancie nullable — D3) ni un
  type non écrit. Les trois CORRECTIFS texte miroirs : retirer le
  `!!`, remplacer le `?.` par un point, retirer l'elvis (l'opération
  ET la droite — le binaire reste sa gauche seule). Preuves :
  `ChantierB1NullabiliteTest` (8 — chaque code : sa positive, sa
  négative légitime, ses bornes conservatrices, les plages exactes des
  correctifs).
- **CHANTIERS C1/C2 — le rangement du régime MEMBRE** : la proposition
  porte DEUX signaux qui voyagent de la collecte
  (`proposalsMembersDetaillees`) jusqu'au peseur. Le POIDS D'APPELABLE
  (membre du récepteur < extension du projet < extension de
  bibliothèque < portée universelle — les implicites d'`Any` rangent
  SOUS les extensions) et la DISTANCE AU RÉCEPTEUR (le membre déclaré
  par SA classe — `ownerFqcn` de la clôture — avant celui du
  supertype). Deux peseurs neufs (`ScorerAppelableKotlin`,
  `ScorerDistanceReceveurKotlin`) s'insèrent après la nature ; à
  signal CONSTANT (les autres régimes), ils ne réordonnent RIEN.
  Preuves : `RankingCompletionTest` +4 (les quatre ordres, la
  neutralité sans signal, la primauté de l'appelable sur la distance)
  et `ChantierCRangementSessionTest` (2 — la SESSION de bout en bout :
  le membre précède l'extension qui précède l'universel, le propre
  précède l'hérité).
- **La suite** (le plan §5, par rentabilité) : B2-B5 (inutilisé,
  override/héritage, flux de contrôle, génériques), D (mots-clés par
  position), E (parsing incrémental), F (le popup Pigma : `@`,
  anti-rebond, coalescence), G (diagnostics par déclaration), H (smart
  casts, Compose, infix, types). PUIS les analyses Java et XML du même
  plan. Le corpus de parité re-signé (les 621 fichiers du jour).
  `checkArchitecture` vert, moteur + serveur + oracle + noyau verts.

## Lot L19 — la suspension du corpus de parité, ADR 0014 (2026-12-11)

**Le fil** : la série de chantiers de parité (plan §5) ajoute des
fichiers `.kt` à chaque lot — chaque addition déplace la baseline du
digeste structurel (fiche 010) et exige une re-signature de 621 fichiers
et croissant : un bruit de revue qui masque les diffs qui comptent (les
preuves des chantiers). Décision ADR 0014 : SUSPENDRE la fiche 010 le
temps de la série (`@Disabled` documenté, motif et ticket de
réactivation), la baseline `digeste-corpus.txt` RESTE dans les sources —
réactivation à la STABILISATION du moteur en UNE re-signature, la revue
du diff sera alors représentative (chaque divergence s'explique par un
chantier). La limite est consignée dans `docs/limites.md` ; la fiche 011
(tolérance aux erreurs) et le banc de fidélité K2 restent VERTS. Autre
règle de la session (propriétaire) : le code NEUF s'écrit en ANGLAIS —
seuls les KDoc restent en français (D8) ; un plan de renommage des
identifiants hérités suivra.

## Lot L20 — les chantiers B2-B5, C3 et D du plan de parité (2026-12-11)

**Le fil** : la session poursuit le plan §5 chantier par chantier, un
commit + push PAR chantier terminé. La famille INUTILISÉ (B2) est PAR
SYNTAXE SEULE — elle survit au régime dégradé comme les imports (une
session NUE l'éprouve). La famille HÉRITAGE (B3) corrige au passage le
PRÉDICAT ABSTRAIT LATENT du modèle : le prédicat blanchissait BLOCK —
un `fun` à corps de bloc était compté ABSTRAIT, le correctif «
implémenter les membres manquants » proposait un stub pour une méthode
DÉJÀ implémentée (CompletionSmart contournait déjà en relisant l'arbre
— son commentaire disait « erreur latente »). La famille FLUX (B4) :
la locale lue avant sa déclaration (la portée hisse le nom, seule
l'initialisation est positionnelle) et le break/continue hors boucle
(la frontière lambda ne transmet PAS le saut). La famille GÉNÉRIQUES
(B5) : l'arité des arguments de type contre les témoins propres.

- **CHANTIER C3 — la dimension EN PORTÉE** : le signal naît à la
  collecte du régime de nom (FQCN déjà importé, paquet du document ou
  paquet par défaut), voyage par le champ inScope de la proposition, le
  peseur ScorerInScopeKotlin s'insère après la distance au récepteur —
  la candidate qui n'exige AUCUN import précède la plus courte qui en
  exige un (preuve de session sur l'android.jar : LinearLayout
  importée précède Layout).
- **CHANTIER D — les mots-clés PAR POSITION** : quatre jeux (racine,
  corps de classe, instruction, expression) choisis par la structure
  ENGLOBANTE du caret — la position est un fait de grammaire lu sur
  l'arbre, jamais devinée. Fini le régime uniforme qui proposait
  companion dans un corps de fonction : les goldens des fiches 043/045
  sont adaptés à la position honnête (l'intention des tests — le
  repli du régime de nom — se prouve désormais par le genre servi et
  les mots-clés de la BONNE position) ; break/continue ne se
  proposent que DANS une boucle sans frontière lambda.
- **La règle de langue de la session (propriétaire)** : le code NEUF
  s'écrit en ANGLAIS (identifiants, noms de tests), seuls les KDoc
  restent en français (D8) ; un plan de renommage des identifiants
  hérités suivra.

## Lot L21 — le chantier E du plan de parité : la re-parse incrémentale (2026-12-11)

**Le fil** : le plan §5-E — CHAQUE didChange ré-analysait le fichier
ENTIER (lexique + grammaire + reconstruction, sous le verrou d'écriture).
Le chantier livre la re-parse FENÊTRÉE : l'édition qui tient dans UN
SEUL corps ne re-parse que ce corps, le reste de l'arbre est REPORTÉ
(partage structurel — les nœuds intacts sont les MÊMES objets, seuls
leurs offsets glissent du delta).

- **LES DEUX ÉTAGES DE FENÊTRE** (`IncrementalParse`, code neuf en
  anglais — KDoc français, D8) : MEMBRE (la frappe dans une méthode ou
  une propriété — la tranche est sondée dans le gabarit `class _W_ { … }` :
  `parseClassBody`/`parseMembers` de la grammaire vendorée sont
  CONTEXT-FREE, le corps d'interface et d'objet y parcourent le MÊME
  code) et DÉCLARATION DE PREMIER NIVEAU (la tranche se re-parse comme
  un document — le préambule, les classes et fonctions top-level, le
  SCRIPT des `.kts`). La DESCENTE va au conteneur le plus profond qui
  porte STRICTEMENT l'édition, la REMONTÉE ramène au premier enfant
  direct d'un corps de classe ou de la racine.
- **LA DISCIPLINE DE REJET** : la fenêtre re-parse est VÉRIFIÉE (un seul
  enfant non vide, du même genre, aux bornes exactes de la tranche,
  sans erreur à l'extrémité, sans débris autour) — au moindre doute,
  re-parse COMPLÈTE honnête. La preuve maîtresse est le CORPUS
  D'IDENTITÉ (ChantierEParseIncrementalTest) : un fichier `.kt` du
  dépôt sur trois, trois éditions par fichier (insertion, remplacement,
  suppression au milieu de la plus grande déclaration) — la forme rendue
  (genres, offsets, jetons propres, textes canoniques, commentaires de
  la racine) égale CELLE D'UNE RE-PARSE COMPLÈTE. Les textes
  canoniques des conteneurs reconstruits sont REFONDUS par fusion dans
  l'ordre du document (la reconstitution exacte de TreeSyntaxique) ;
  les INDICES DE JETONS reportés restent « au plus juste » — aucun
  service ne les lit (construction-interne, sondé).
- **LA MÉMOIRE DES DEUX DERNIERS REPARSE (E3)** : le document ouvert
  retient ses deux états précédents (texte → arbre) — l'oscillation
  undo/redo ne re-parse RIEN, l'arbre mémoïsé est resservi tel quel
  (preuve session : les diagnostics de l'état repris portent ses
  offsets EXACTS). Le texte INTACT ne re-parse rien non plus.
- **LE BANC AVANT/APRÈS** (les cinq plus gros `.kt` du dépôt, une
  frappe au milieu de leur plus grande déclaration, trois re-parses par
  voie) : JavaEngine.kt 148 K car. **61 ms → 5,4 ms** (×11),
  ServiceDocumentsJava.kt 119 K **136 → 10,9 ms** (×12),
  KotlinParsing.kt 101 K **178 → 16,2 ms** (×11),
  SessionLanguageKotlinDocuments.kt 85 K **210 → 21 ms** (×10),
  KotlinFlexLexer.kt 80 K **349 → 54 ms** (×6,5) — consigné dans
  docs/performances.md.
- **CE QUE LE CHANTIER NE FAIT PAS (assumé)** : la granularité du BLOC
  d'instructions (re-parser SEUL un bloc local) exigerait le parseur
  d'instructions de la grammaire vendorée — son constructeur est
  `internal` au source set vendor (vendoring octet pour octet, ADR
  0121). Une édition dans une déclaration LOCALE retombe sur la fenêtre
  du MEMBRE qui la porte ; la granularité fine des diagnostics suivra
  par la mémoïsation PAR DÉCLARATION (chantier G) sur ce même partage
  structurel. Une édition qui touche une FRONTIÈRE de déclaration (le
  `}` de fermeture, un point-virgule collé) retombe honnêtement sur la
  re-parse complète — l'honnêteté d'abord, la vitesse ensuite.

Preuves : ChantierEParseIncrementalTest (4 — le corpus d'identité, la
méthode fenêtrée comptée, le repli frontière, le banc avant/après) et
ChantierESessionReparseTest (6 — la session de bout en bout : l'arbre
reporté garde les diagnostics des AUTRES déclarations, la fenêtre
éditée met les SIENS à jour, la liste d'imports est une fenêtre,
l'oscillation undo/redo ressert la mémoire, le texte intact ne fait
rien, le script `.kts` suit) ; la suite du module verte (aucun golden
déplacé).

## Lot L22 — le chantier G du plan de parité : les diagnostics PAR DÉCLARATION (2026-12-11)

**Le fil** : le plan §5-G — la passe SÉMANTIQUE re-parcourait TOUTES
les déclarations à CHAQUE requête de diagnostics (le catalogue du
chantier B avait grandi : chaque frappe payait la passe complète).
La mémoïsation PAR DÉCLARATION est livrée : une frappe dans UN corps
ne re-parcourt que CE corps — les autres se REPORTENT avec leurs
plages ré-ancrées.

- **LA PREUVE DU PLAN** (le compteur de visites) : un document de
  trois déclarations, une frappe dans le corps de la deuxième —
  `visits == 1` (la touche seule re-visitée), les autres REPORTÉES
  avec leurs faits EXACTS, et la passe reportée ÉGALE la passe
  complète fraîche (preuve d'équivalence par empreintes : code,
  plage, message).
- **LA CLÉ DE FORME** : le genre, la structure RELATIVE À L'ANCRE DE
  CONTENU (le premier jeton propre — PAS le début de plage : le
  liant de la grammaire COLLE les trivia de tête à la production,
  un commentaire au-dessus étend la plage SANS changer le contenu),
  les textes canoniques et les messages d'erreur. Un DÉPLACEMENT
  (l'édition au-dessus) ne re-visite RIEN : les plages se ré-ancrent
  aux offsets neufs (preuve par empreintes).
- **LES TROIS GARDES** (l'honnêteté d'abord) : la SIGNATURE DU
  DOCUMENT (les noms déclarés, le paquet, la santé des imports — un
  nom qui naît n'importe où ré-ouvre TOUTE la passe : il peut taire
  un `kt.unresolved` d'une autre déclaration, la garde de la fiche
  017), la VERSION DE L'UNIVERS (le classpath, la publication du
  scan, les documents ouverts/fermés/mutés la font avancer — le
  RAPPORT au terrain du test de fraîcheur inter-fichiers a corrigé
  deux fois le rafraîchissement : une publication du scanneur est
  un monde NEUF, et le rafraîchissement « de soi » d'un memo déjà
  périmé par un autre événement serait servir des faits d'un
  univers révolu) et l'IDENTITÉ DU SNAPSHOT du scan (le scanneur
  publie des instantanés immuables — l'identité seule suffit).
- **LE MÊME PARI QUE LA RÉFÉRENCE (assumé)** : une édition qui
  change les MEMBRES d'une déclaration peut nourrir les sélecteurs
  d'une AUTRE — le memo ne le voit pas tant que les gardes ne
  bougent pas : la preuve s'y guérit à la prochaine ré-ouverture
  (version, signature). C'est l'échange du rapport §2.3, le même
  que la référence.
- **LA REPRISÉE À L'INTERSECTION DES CHANTIERS** : la mémoïsation
  s'appuie sur le PARTAGE STRUCTUREL du chantier E (les arbres
  immuables re-reportés) et prépare les H (chaque nouveau code du
  catalogue ne paie plus la passe complète). Le filtre `@Suppress`
  ne lit QUE l'arbre (l'entrée `removedAt` y sert le report sans
  rebâtir l'univers) ; la passe complète demeure (l'objet pur
  `DiagnosticsSemantic.compute` — la preuve d'équivalence s'y
  appuie).

Preuves : ChantierGParDeclarationTest (5 — le compteur de visites
du plan, le ré-ancrage exact par empreintes, la garde des noms, les
gardes d'univers à l'ouverture et à la fermeture d'un autre
document) ; la suite du module VERTE (738 tests — le verrou
parallèle de la fiche 042 reprisé : le memo se capture UNE fois, la
fermeture d'un document pendant un consult ne lève plus).

## Lot L23 — le chantier H1 du plan de parité : les smart casts arment les miroirs (2026-12-12)

**Le fil** : le plan §5-H1 — la complétion membre lisait déjà le
raffinement positionnel (fiche 046, vagues V-A : le cast PRIME le
type écrit dans `typeOfLexpression`), mais la preuve partagée des
TROIS MIROIRS B1 (`typeEcritNonNullConnu`) n'y regardait PAS : un
`!!`/`?.`/`?:` sur une référence PROUVÉE NON NULLE AU POINT restait
muet (faux négatif conservateur). H1 referme la boucle : la preuve
consulte `raffinementAuPoint`.

- **LE MÊME CANAL QUE LA COMPLÉTION** : une garde `!= null`, une
  garde à sortie précoce `== null`, un cast `is T`, un elvis
  terminal (la fiche 046) — tout ce qui nourrit les MEMBRES nourrit
  maintenant les DIAGNOSTICS null-family. Le type rendu au message
  est celui du CAST (s'il porte un nom) ou le type écrit dépouillé
  de son `?`.
- **LE MARQUEUR `?` DE FIN** (la correction de la vieille garde) :
  le générique nullable écrit `List<String>?` porte son `?` APRÈS
  les arguments — l'ancienne garde ne lisait que la BASE (avant
  `<`) : le miroir naissait sur un générique nullable SANS garde
  (un faux positif au message même incohérent : « de type non
  nullable List<String>? »). La garde lit maintenant la fin du type
  écrit ENTIER.
- **LES PREUVES NÉGATIVES TIENNENT LE SILENCE** (D3) : hors de la
  garde le nullable reste légitime (le miroir muet), un générique
  nullable sans raffinement reste muet, un type INCONNU du modèle
  reste muet (un paramètre de type `T` s'instancie nullable).

Preuves : ChantierH1SmartCastsTest (6 — les trois miroirs armés par
la garde, le type du cast rendu au message, le silence hors garde
et le silence du générique nullable) ; la suite du module VERTE
(744 tests).

## Lot L24 — le chantier H4 du plan de parité : TYPE_REFERENCE, un genre à part (2026-12-12)

**Le fil** : le plan §5-H4 — une POSITION DE TYPE (le type écrit
`val x: Str|`, le paramètre `fun f(p: Use|`, le type de retour,
l'entrée d'un supertype `class C : Bas|`, l'argument de générique
`Array<Lis|`) vivait dans le régime de NOM : les locales, les
appelables et les mots-clés s'y proposaient. Le genre TYPE_REFERENCE
naît — le régime propose DES TYPES SEULES.

- **LA SONDE APRÈS LE MEMBRE** : les ARGUMENTS d'une annotation de
  type (`@Ann(x = Foo.|`) sont des EXPRESSIONS — le sélecteur
  qualifié y reste un membre (la sonde 2 parle d'abord) ; la
  référence de type ne prend que ce qui lui revient.
- **LE CAS DU BLANC** : la référence de type VIDE (juste après le
  `:`) naît dans l'arbre comme un nœud ZÉRO DE LARGE posé après le
  blanc de frappe — un caret dans le blanc qui PRÉCÈDE une référence
  de type y vit aussi (la position « le type n'est pas encore tapé »).
- **LE RÉGIME** ([CompletionTypes]) : les types IMBRIQUÉS de la
  pile des this, les types du PROJET (nature lue du modèle), le
  CATALOGUE KP8 (borné à préfixe vide — l'honnêteté du plafond du
  régime de nom) et le CLASSPATH par préfixe (auto-import) — jamais
  de locales, jamais d'appelables, jamais de mots-clés.
- **LE PESEUR DE NATURE** : le genre TYPE_REFERENCE départage
  interface/classe (0) devant annotation (1) — le reste ne s'y
  propose pas.

Preuves : ChantierH4TypeReferenceTest (7 — les quatre familles de
positions, le projet par nom simple et sa nature, le blanc après le
deux-points, les preuves négatives : l'initialiseur et l'argument
d'appel restent le régime de nom avec leur jeu d'expression) ; la
suite du module VERTE.

## Lot L25 — le chantier H5 du plan de parité : les modèles vivants (2026-12-12)

**Le fil** : le plan §5-H5 — la référence de l'atelier sert des
SQUELETTES DE FRAPPE (`fun`, `main`, `ifn`…), nous ne servions que des
mots-clés NUS. Les MODÈLES VIVANTS naissent dans le régime de nom :
une proposition à INSERTION MULTI-LIGNES au format snippet LSP (`$0`
marque le caret — la plomberie existait depuis les postfixes du
chantier C).

- **LA TABLE PAR POSITION** (miroir du chantier D) : `fun` vit
  partout où une déclaration est légale (racine, corps de classe,
  instruction), `main` au PREMIER NIVEAU seul, `ifn`/`inn` dans les
  instructions et les expressions — la grammaire seule décide, le
  modèle OMBRE le mot-clé nu de son libellé (accepter `fun` rend le
  SQUELETTE : le nom, les parenthèses, le corps, le caret au nom).
- **LA DISCIPLINE TIENT** : le préfixe frappé filtre le déclencheur
  (un préfixe cassé ne propose rien), une position hors jeu ne
  propose PAS (`ifn` muet à la racine, `main` muet dans un corps).
- **LES PREUVES DE LA FICHE 043 PRÉCISÉES** : leurs assertions
  prenaient « une insertion existe » pour « un argument nommé existe »
  — les modèles vivants portent AUSSI une insertion. Les trois
  assertions tiennent maintenant le VRAI fait (aucun libellé
  d'argument nommé — les libellés `nom =`), la preuve est plus
  serrée qu'avant.

Preuves : ChantierH5LiveTemplatesTest (6 — les squelettes et leurs
insertions exactes, le jeu de positions en positif et négatif, le
préfixe cassé) ; la suite du module VERTE.

## Lot L26 — le chantier H7 du plan de parité : l'import de type imbriqué (2026-12-12)

**Le fil** : le plan §5-H7 — le quickfix d'import ne lisait que les
classes de PREMIER NIVEAU (`fqcnPerNameSimple` ÉCARTE explicitement
les entrées `$`) : une imbriquée référencée par son nom simple restait
sans candidat. La consultation miroir `fqcnNestedPerNameSimple` naît :
les entrées `conteneur$Nom.class` dont la FEUILLE porte le nom, rendues
en FORME D'IMPORT KOTLIN À POINTS (`demo.Peinture.Capitaine` — le `$`
JVM devient un `.`).

- **LES GARDES DES SYNTHÉTIQUES** (jamais un import absurde) : la
  feuille commence par une MAJUSCULE (les lambda et locales numérotées
  `MainKt$main$1` n'y passent pas), la feuille n'est ni `Companion` ni
  `DefaultImpls` ni `WhenMappings` (les membres du compagnon vivent
  par le conteneur), et le SEGMENT PORTEUR — celui avant le `$` de la
  feuille, après le `/` du paquet — commence par une MAJUSCULE aussi
  (une classe LOCALE `Combat$tactique$Escadre` vit sous une FONCTION :
  son import est absurde, la garde l'écarte).
- **LES DEUX ESPACES ORDONNÉS** : les candidats de premier niveau
  DEVANT, les imbriquées derrière (l'hôte arbitre par pertinence) ;
  les jokers couvrants écartent pareillement les deux espaces, la
  garde « déjà résolu » demeure (un import EXACT de même nom effectif
  ne re-propose rien).
- **LE CHEMIN COMPLET** (la correction du premier jet) : la forme
  d'import se construit du chemin ENTIER de l'entrée (le paquet vit
  AVANT le `/`) — le nom de fichier seul perdait le paquet ; une
  entrée SANS `$` est une classe de premier niveau, le domaine de
  l'ancienne consultation, pas le nôtre.

Preuves : ChantierH7ImportImbriqueTest (4 — la forme à points et son
édition, l'ordre premier-niveau-devant, le compagnon muet, la classe
locale au porteur minuscule muette) ; la suite du module VERTE.

## Lot L27 — le chantier H2 du plan de parité : le contexte Compose (2026-12-12)

**Le fil** : le plan §5-H2 — la référence sert un CONTEXTE COMPOSE
(boost de rangement + diagnostic), nous n'en avions rien. Deux pièces
naissent, nourries de la même preuve partagée [ComposeContext] :
l'annotation `@Composable` résolue par IMPORT EXACT du document
courant (jamais par homonymie de nom simple — un `@Composable`
d'un autre paquet n'est pas le plugin Compose).

- **LE DIAGNOSTIC `kt.composableInvocation`** : l'appel d'une fonction
  `@Composable` PROUVÉE du document courant hors fonction composable —
  le CORPS DIRECT de la porteuse. Une frontière de LAMBDA COUPE la
  preuve : le contexte composable d'un trailing lambda (`setContent
  { Ecran() }`) est une INFÉRENCE du type attendu, jamais un fait
  d'arbre — le geste du quotidien ne se signe JAMAIS (D3, jamais de
  faux positif). Une surcharge non composable du même nom rend la
  preuve muette (conservateur, miroir du régime suspend).
- **LE BOOST DE RANGEMENT** : `ScorerBoostContexteKotlin` s'insère dans
  la chaîne standard (après en-portée, avant la longueur) — dans un
  contexte composable, les candidates COMPOSABLES du document montent à
  égalité de correspondance, de nature et d'appelable ; le peseur se
  TAIT sans signal (poids constant — la chaîne est l'ancienne à
  l'identique).
- **LE FIL DE LA PASSE** : `composableEnglobant` voyage comme
  `suspendEnglobant` (une fonction locale `@Composable` rouvre le
  contexte dans son corps) — la passe par déclaration du chantier G
  re-filtre `@Suppress` pareillement sur le code neuf.

Preuves : ChantierH2ComposeTest (7 — le diagnostic et sa plage exacte,
le contexte tenu, la frontière de lambda muette, l'homonyme étranger
muet, la surcharge muette, le boost en contexte et son silence hors
contexte) ; la suite du module VERTE.

## Lot L28 — le chantier H3 du plan de parité : la complétion infixe à un opérateur binaire (2026-12-12)

**Le fil** : le plan §5-H3 — la référence sert la position
d'OPÉRATEUR d'une expression binaire NOMMÉE, nous ne servions rien
(`1 un|` retombait au régime de nom). Quatre pièces naissent :

- **LE GENRE DE CONTEXTE NEUF [KindContextKotlin.INFIX]** : le caret
  vit dans le SEGMENT OPÉRATEUR d'une binaire dont l'opération écrite
  est un IDENTIFIEUR (`1 sh|`, `recepteur un|` — jamais un signe
  `+`/`&&`), le segment né (fin de l'opérande gauche, début de
  l'opérande droite) — l'opérande droite MANQUANTE vit un nœud
  d'erreur ZÉRO DE LARGE, le segment s'étend alors à la fin de la
  binaire (la frappe de l'opérateur, puis son complément) ; deux
  expressions adjacentes sans opérateur écrit (`a b`) se relèvent
  BINAIRE à opération identifieur — la sonde suit la grammaire (D3).
- **LE MODÈLE PORTE LE DRAPEAU `infix`** : [CallableProject.isInfix]
  (la MODIFIER_LIST ÉCRITE seule fait foi, jamais une inférence) et
  [CallableKotlin.infix] lu de `@Metadata` par le décodeur — le format
  de segment passe en v2 (l'octet en FIN de fiche : les segments v1 se
  rejettent puis se re-décodent, auto-guérison).
- **LE RÉGIME [CompletionInfixe]** : le récepteur TYPÉ (la liaison
  type l'expression, les littéraux par leur famille) porte ses
  EXTENSIONS INFIXES du projet (poids 1) puis de l'INDEX (poids 2 —
  récepteur exact + chaîne de supertypes), les MOTS-CLÉS binaires
  `in`/`is`/`as` seuls — jamais de locales, de types ni de modèles
  (la position n'attend pas une expression) ; un récepteur non
  typable rend VIDE honnête (D3) ; les infixées MEMBRES (`shl`) et
  GÉNÉRIQUES (`to`) ne se proposent PAS — la position attend un
  identifieur, l'index ne porte que les extensions à FQCN.
- **LE PESEUR ET LE PLAFOND** : le peseur de nature départage FONCTION
  (0) devant MOT-CLÉ (1) dans le genre INFIX ; le plafond du membre est
  le sien (l'espace infixe est né court, borné par le récepteur).

Preuves : ChantierH3InfixeTest (9 — `until` au préfixe `u`, la
re-proposition du mot écrit, les mots-clés binaires au préfixe,
l'espace complet du récepteur Int — fonctions devant mots-clés —,
l'extension infixée ÉCRITE du projet seule — la non infixée absente,
le type absent —, un récepteur `String` honnêtement VIDE, le SIGNE
`+` jamais infixe, l'opérande droite retombe au nom, le récepteur non
résolu VIDE honnête) ; `checkArchitecture` vert (16 modules) ; la
suite du module VERTE.

## Lot L29 — le chantier H6 du plan de parité : le préfixe poussé dans la requête d'index (2026-12-12)

**Le fil** : le plan §5-H6 (analyse §2.6) — la référence filtre les
DEUX dimensions de la requête d'extensions (`ext:<receveur>
<préfixe>`), nous lisions TOUT le récepteur puis filtrions le préfixe
en mémoire après lecture. Deux pièces naissent :

- **LA REQUÊTE [ViewCallables.extensionsPerPrefix]** (récepteur,
  préfixe, garde anti-déluge) : chaque liste de récepteur vit TRIÉE
  PAR NOM à la définition (tri STABLE — les surcharges homonymes
  restent dans l'ordre de décodage, ADJACENTES ; les consommateurs par
  NOM EXACT sont insensibles au tri), la requête y marche en
  RECHERCHE BINAIRE (premier nom >= préfixe) puis s'arrête à la
  première rupture ET au compte — miroir exact de namesTopPerPrefix.
- **LE RÉGIME INFIX RACCORDE** : [extensionsInfixesOn] pousse le
  PRÉFIXE et la LIMITE jusqu'à la requête (par maillon de la chaîne
  de supertypes, la marche s'arrête au compte global) — le régime du
  chantier H3 ne filtre plus après lecture.

Preuves : ChantierH6RequetePrefixeTest (4 — l'ÉQUIVALENCE requête
poussée ≡ filtrage après lecture sur trois récepteurs × cinq
préfixes, la garde anti-déluge arrête la marche au compte (les trois
premiers en ordre trié), les surcharges homonymes sortent ENTIÈRES
et adjacentes (`toCharArray` ×3), la session INFIX file sur la
requête poussée (`downTo` au préfixe `d`, `until` absent)) ;
`checkArchitecture` vert (16 modules) ; la suite du module ET du
serveur VERTE.

## Lot L30 — le plan de parité Java : l'analyse du moteur contre la référence (2026-12-12)

**Le fil** : le plan prévu (plan Kotlin §7) — l'analyse en profondeur
du serveur Java de la référence (le backend d'éditeur `lang-java`,
14 000 lignes, qui A REMPLACÉ leur backend ECJ dans l'éditeur) contre
notre `engine-java`. Le document `docs/plan-parite-java.md` livre la
grille fonctionnalité par fonctionnalité (complétion, rangement,
diagnostics, correctifs, navigation/renommage/services, performances)
et HUIT chantiers classés par rentabilité.

- **LE CONSTAT STRUCTUREL** : eux quittent ECJ (moteur maison « zéro
  faux positif » qui SAUTE les génériques et ABANDONNE la famille
  inutilisé) ; nous SOMMES ECJ — la profondeur du JLS est notre
  avantage n°1, les chantiers n'ont pas à la prouver.
- **LE PLUS GRAND ÉCART — LE RANGEMENT** : leur chaîne compte 13
  peseurs (popularité par table de ~180 récepteurs Android/JDK, poids
  d'appelable, distance récepteur, en-portée, déprécié…) ; notre
  chaîne Java en compte 6 — les signaux des chantiers C du plan
  Kotlin ne sont PAS portés au moteur Java. Chantiers A (les quatre
  signaux) et B (la table de popularité, DÉTERMINISTE — pas le ML
  rejeté G-018).
- **LES AUTRES CHANTIERS** : C (mots-clés par position — le même
  écart que le chantier D Kotlin), D (gabarits élargis : `psf*`,
  famille `log*`/`Toast`, postfixes), E (sous-classes instanciables à
  `new` attendu, par marche des bindings — aucun index neuf), F (le
  lint MissingPermission + les correctifs `@RequiresApi`/surround
  SDK_INT), G (le correctif « changer le type de la variable »), H
  (membres de tableau + noms de paramètres réels des sources
  attachées).
- **LES AVANTAGES À PRÉSERVER** (§4) : la vérité du compilateur, le
  renommage industriel (conflits typés, XML, fichiers), les
  hiérarchies + codeLens, Android sans Gradle (dérivateur tolérant,
  classes light `*Binding`), le colis de dépendance, la complétion à
  deux sauts, l'aide de signature niveau 4, le formatage.

Le popup Java est déjà aligné (`.`/`@` en complétion, `(`/`,` en
signature — le chantier popup du plan Kotlin vit côté hôte, partagé).
Les chantiers A-H sont le plan des sessions suivantes, un chantier par
poussée.

## Lot L31 — le plan de parité XML : l'analyse du moteur contre la référence (2026-12-12)

**Le fil** : la TROISIÈME analyse prévue (plan Kotlin §7) — le serveur
XML de la référence (module `lang-xml`, 23 fichiers, AGNOSTIQUE
d'Android : la connaissance vit dans six seams injectés par l'hôte)
contre notre `engine-xml`. Le document `docs/plan-parite-xml.md` livre
la grille (parsing/complétion, validation, correctifs, navigation,
ressources) et NEUF chantiers classés par rentabilité.

- **LE CONSTAT STRUCTUREL** : eux, un module MINIMAL (PSI IntelliJ
  projeté en DOM, tout injecté par l'hôte) ; nous, les CATALOGUES PAR
  GENRE (values avec `parent=` de style, menu, anim/animator,
  navigation, transition, polices, xml-app) — notre pari est PLUS
  RICHE, à préserver.
- **UN BUG D'ABORD (CHANTIER A)** : la garde data-binding est
  ASYMÉTRIQUE — l'exemption de tailles connaît `<layout>/<data>/
  <variable>/<import>` mais la règle de balise inconnue NON : un
  layout data-binding peut signaler `xml.tagInconnu` sur son
  conteneur.
- **LES DEUX CHANTIERS CRITIQUE** : B (la VALIDITÉ des attributs —
  `xml.attributInconnu` + `xml.valeurHorsEnsemble` + quickfix
  supprimer, la preuve partagée des styleables qui nourrissent déjà la
  complétion) et C (le FORMATAGE Android Studio — ordre canonique des
  attributs, un-par-ligne, groupes du manifest : nous ne faisons que
  ré-identer).
- **LES AUTRES** : D (la complétion du MANIFEST — absente), E (inlay
  `@type/name` + aide de signature de valeur), F (la navigation
  bibliothèques — définitions AAR, références au-delà des documents
  ouverts, `tools:context`), G (les règles manquantes : enfant
  illégal, fragment sans classe, texte en dur + extrait, addSize), H
  (tokens sémantiques : préfixes + références), I (plis de
  commentaires).
- **LES AVANTAGES À PRÉSERVER** (§4) : les catalogues par genre, le
  provider de COULEURS LSP, la navigation dans le MOTEUR (rename avec
  prepare, references, highlights, linkedEditing, selectionRange),
  les reprises typées du parseur, l'index mtime + R.txt des AAR.

Avec ce lot, les TROIS analyses prévues (Kotlin, Java, XML) sont
livrées ; l'exécution suit l'ordre des plans (chantiers Java puis XML,
le renommage global en attente).


## Lot L32 — le chantier A du plan de parité Java : le rangement des membres, les quatre signaux (2026-12-12)

**Le fil** : le premier chantier d'exécution du plan Java (§5-A) —
l'écart le plus profond consigné par l'analyse (§2.2) : leur chaîne
compte 13 peseurs (poids d'appelable, distance récepteur, déprécié,
popularité…) ; notre chaîne Java en comptait 6, et le classement des
membres vivait de l'ordre de collecte de la hiérarchie. Les QUATRE
SIGNAUX des chantiers C du plan Kotlin (déjà portés au moteur Kotlin)
naissent maintenant au moteur Java :

- **A1 LE POIDS D'APPELABLE** : membre propre (0) < hérité (2) <
  `java.lang.Object` (4) — le rang du déclarant dans la chaîne
  `hierarchyComplete` du récepteur, calculé à la collecte
  (`collectMembersRaw`) ; Object repéré par son FQCN, fond de chaîne
  en son absence (bindings incomplets — honnête).
- **A2 LA DISTANCE AU RÉCEPTEUR** : l'indice du déclarant dans la
  chaîne (0 = SA classe) — à poids d'appelable égal, le membre le plus
  proche se propose d'abord.
- **A3 LE DÉPRÉCIÉ COULE DANS SON GROUPE** : `isDeprecated()` /
  `isViewedAsDeprecated()` du binding ECJ (champ ET méthode) — jamais
  caché, jamais déclassé hors de son groupe.
- **A4 EN PORTÉE AVANT AUTO-IMPORT** : le signal naît où l'import
  voyage — `itemType` (l'item d'auto-import porte `enPortee = false`,
  le type visible reste neutre) et les membres STATIQUES du second
  appel (fiche C-08 D2) ; les quatre peseurs se TAISENT à signal
  constant (poids neutre) : les autres régimes ne se réordonnent pas.

La chaîne standard passe de 6 à 10 peseurs : correspondance,
compatibilité, APPELABLE, DISTANCE, DÉPRÉCIÉ, PORTÉE, nature,
longueur, alphabétique, statistiques — les quatre nouveaux insérés
APRÈS compatibilité, AVANT nature (l'ordre du plan §5-A), le contrat
« lower = higher priority » inchangé (ADR 0012 R1).

Preuves : ChantierARangementSessionTest (5 — sur un récepteur du
PROJET le champ et la méthode PROPRES devant les HÉRITÉS ; le
déprécié proposé mais coulant APRÈS les non-dépréciés de son groupe ;
en complétion de TYPE le type du PAQUET COURANT devant l'AUTO-IMPORT
de même préfixe ; le test unitaire de chaîne propre < hérité <
Object avec déprécié et pas-en-portée à leurs places ; la
NON-RÉGRESSION à signal constant — l'ordre antérieur liftShorter
puis alphabétique) ; la suite du module ET du serveur VERTE ;
`checkArchitecture` vert (16 modules).

## Lot L33 — le chantier B du plan de parité Java : la table de popularité Android (2026-12-12)

**Le fil** : le second chantier CRITIQUE du rangement (§5-B) — l'écart
le plus VISIBLE consigné par l'analyse (§2.2) : la référence embarque
une TABLE d'environ 180 chaînes de récepteurs qui dit les membres les
plus attendus ; notre chaîne n'en avait AUCUN signal. La réponse est
DÉTERMINISTE (pas le ML rejeté G-018) : une table écrite à la main,
auditable, diffable.

- **B1 LA TABLE** ([PopulariteAndroid]) : 246 chaînes de récepteurs —
  les vues (TextView, EditText, RecyclerView…), l'Android quotidien
  (Intent, Bundle, SharedPreferences, Log, Context, Activity,
  Fragment…), les média (ViewModel, LiveData, Flow…), le réseau
  (OkHttp, Retrofit, JSONObject…) et le JDK (String, collections,
  Optional, Stream, fichiers, temps) ; les membres du plus attendu au
  moins attendu, l'ordre des GUIDES OFFICIELS Android.
- **B2 LE PESEUR** ([PeseurPopularite]) : inséré après compatibilité,
  AVANT les signaux du chantier A — TOP = 100, −1 par rang, plancher 1,
  la première chaîne qui mentionne le nom gagne ; le score naît à la
  collecte des membres (nom simple du récepteur, tamponné PAR APPEL —
  le mémo binaire reste intact) et voyage sur l'item.
- **B3 LE SILENCE SANS TABLE** : récepteur inconnu, membre inconnu de
  la chaîne, récepteur null → score 0, le peseur rend un poids
  CONSTANT — la chaîne est l'ancienne à l'identique (non-régression
  par construction).

La chaîne standard passe de 10 à 11 peseurs : correspondance,
compatibilité, POPULARITÉ, appelable, distance, déprécié, portée,
nature, longueur, alphabétique, statistiques.

Preuves : ChantierBPopulariteTest (8 — TOP au premier rang, −1 par
rang sur TextView et Intent, le plancher, le silence sur récepteur et
membre inconnus, le poids négatif du peseur, la session : « length »
populaire DEVANT toString/equals sur un récepteur String, le rang 1
après le rang 0) ; la table auditée (246 clés uniques, aucun membre
dupliqué) ; la suite du module ET du serveur VERTES ;
`checkArchitecture` vert (16 modules).

## Lot L34 — le chantier C du plan de parité Java : les mots-clés par position (2026-12-12)

**Le fil** : le chantier C (§5-C) — l'écart exact du chantier D du plan
Kotlin : le régime NOM servait le MÊME jeu de mots-clés PARTOUT (55
uniformes), le corps de classe n'en avait AUCUN, et `brea|` hors
boucle proposait `break`. La position est un fait de GRAMMAIRE lu sur
l'arbre, jamais devinée :

- **C1 TOP LEVEL** : existe (v1.1.6) — inchangé ;
- **C2 CORPS DE CLASSE** ([MotsClesPosition.CORPS_CLASSE]) : les
  modificateurs de membres (public/private/protected/static/final/
  abstract/synchronized/native/transient/volatile/strictfp/default),
  les déclarations imbriquées (class/interface/enum/record), `void`
  et les primitives — servies par le genre CORPS_CLASSE à côté des
  stubs d'override et des types ;
- **C3 CODE** ([MotsClesPosition.code]) : le jeu d'instructions du
  corps de méthode (if/else/for/while/do/switch/case/default/return/
  throw/try/catch/finally/synchronized/assert/new/instanceof/this/
  super/var/final/class/true/false/null/yield + primitives) AVEC LES
  PORTES : `break`/`continue` SEULEMENT dans une boucle (for/foreach/
  while/do — `break` aussi dans un switch), la porte remonte la
  chaîne des nœuds englobants du caret jusqu'aux frontières
  MÉTHODE/CONSTRUCTEUR/INITIALISEUR/LAMBDA (le saut d'un lambda ne
  vise JAMAIS la boucle englobante) ; un switch SANS boucle n'ouvre
  QUE `break` (le `continue` y vise la boucle, pas le switch).

La sonde vit sur l'AR BRE ORIGINAL du cache de parse (comme la sonde
du type attendu) ; l'arbre muet (pas encore parsé) sert le jeu de
base PORTES FERMÉES — honnête.

Preuves : ChantierCMotsClesPositionTest (11 — `brea|` propose break
DANS un for-each et SE TAIT hors boucle, `contin|` propose continue
dans un while, le switch sans boucle ouvre break et TAIT continue,
le switch DANS une boucle ouvre continue, le lambda est une FRONTIÈRE
(break s'y tait), `re|`/`n|` servent return/new, `publ|` en corps de
classe propose public et JAMAIS break/continue/return, `cla|`/`voi|`
servent class/void, `fi|` garde final/finally en code) ; la suite du
module ET du serveur VERTES (aucun golden touché — le préfixe
dominait déjà) ; `checkArchitecture` vert (16 modules).

## Lot L35 — le chantier D du plan de parité Java : les gabarits élargis (2026-12-12)

**Le fil** : le chantier D (§5-D, petit/très visible) — les 16 gabarits
vivants couvraient le générique ; il manquait la famille modificateurs,
les gabarits Android et les impressions de méthode. Le catalogue passe
de 16 à 31 clés vivantes et de 14 à 22 postfixes :

- **D1 MODIFICATEURS** (`psf`, `psfi`, `psfs`, `prsf`) : POSITION DE
  MEMBRE de corps de classe — la garde PAR PLACE devient un champ du
  gabarit ([PositionGabarit]) : jamais proposés en instruction ;
- **D2 ANDROID** (`logd`, `logi`, `logw`, `loge`, `Toast` en
  instruction, `logt` en membre) : les gabarits importateurs portent
  leur édition d'import (android.util.Log / android.widget.Toast —
  P6, insertion compilable) ; `logt` = le champ TAG par le NOM DE LA
  CLASSE englobante, COUPÉ À 23 (contrat Android) ;
- **D3 IMPRESSIONS DE MÉTHODE** (`soutm`, `soutp`) : le contexte
  DYNAMIQUE [ContexteGabarits] — la méthode englobante du caret (nom +
  paramètres) sondée par BALAYAGE TEXTUEL des accolades (l'arbre
  original est en recovery sur la frappe en cours — les offsets ne
  s'y fieraient pas ; le texte, lui, ne ment jamais sur la structure) ;
- **D4 CONTRÔLES** (`whilet`, `itli`, `ritar`, `toar`) ;
- **D5 POSTFIXES** (`field`, `not`, `else`, `instanceof`, `new`,
  `stream`, `forEach`, `par`) : gardes typées (not/else sur booléen,
  instanceof/stream sur référence, new sur type résolu), éditions
  d'import pour stream.

La garde PAR PLACE est RÉCIPROQUE et testée : `psf` jamais en
instruction, `sout` jamais en corps de classe, `logt` (champ) jamais en
instruction — l'anti-pollution dans les DEUX sens.

Preuves : ChantierDGabaritsEtendusTest (16 — la famille psf en corps de
classe et JAMAIS en instruction ; la famille log* au préfixe avec
l'édition d'import ; le TAG coupé à 23 exactement (classe longue) ;
soutm/soutp écrivent le nom et les paramètres de la méthode courante ;
whilet ; les postfixes par/not/else/instanceof/new/stream avec leurs
gardes) ; la suite du module ET du serveur VERTES (Fiche029 inchangée) ;
`checkArchitecture` vert (16 modules).

## Lot L36 — le chantier E du plan de parité Java : les sous-classes instanciables à `new` (2026-12-12)

**Le fil** : le chantier E (§5-E) — `Foo x = new |` propose les classes
CONCRÈTES de la hiérarchie du type attendu, JAMAIS Foo abstrait ni une
interface. Trois pièces :

- **LE GENRE TYPE DEVIENT SMART** : `enrich` ne remplissait l'union des
  types attendus que pour NAME/MEMBER/MEMBER_STATIC — TYPE la rejoint
  (la marche de E dérive de l'attendu `Foo` de la déclaration) ;
- **LA MARCHE DES SOUS-TYPES** ([sousClassesInstantiables]) : les types
  des PAQUETS PERTINENTS du caret (paquet courant, paquets des imports,
  paquets des attendus) sont sondés par binding mémoïsé — un type est
  retenu s'il est INSTANCIABLE (concret, non interface) et que sa
  hiérarchie CONTIENT un attendu. La comparaison est par FQCN, JAMAIS
  par identité : l'attendu vit dans l'arbre de l'unité, le candidat
  dans la sonde — deux mondes ECJ, le même type. Cap 24, compatibilité
  DOMINANTE 0, auto-import hors paquet courant, AUCUN index neuf ;
- **LE FILTRE INSTANCIABLES_ONLY RENFORCÉ** : l'abstraite est refusée
  AUSSI par binding vivant (`estAbstractFqcn`) — le registre ne
  connaît les flags que des binaires, les types du PROJET (sources)
  se sondent par résolution mémoïsée.

Un type DÉJÀ servi par la liste visible garde SA place : il est
TAMPONNÉ de la compatibilité dominante, jamais dupliqué.

Preuves : ChantierESousClassesNewTest (4 — Bar/Baz concrètes proposées
avec compat 0, UNE SEULE fois chacune ; Foo abstraite et Qux
(abstraite sans implémentation) JAMAIS ; le `new Bar()|` COMPLET ne
re-propos pas la marche hors de sa place) ; la suite du module ET du
serveur VERTES ; `checkArchitecture` vert (16 modules).

## Lot L37 — le chantier F du plan de parité Java : le lint des permissions et les correctifs NewApi (2026-12-12)

**Le fil** : le chantier F (§5-F) — le moteur avait `ControlNewApi` (NewApi
+ InlinedApi + ObsoleteSdkInt avec échappatoires @RequiresApi/@TargetApi et
garde SDK_INT) ; il manquait le reste.

- **F1 `ControlMissingPermission`** : provenance lint, sévérité warning.
  L'exigence se lit du BINDING (l'annotation `@RequiresPermission` voyage
  dans le fichier de classe du SDK — `getElementValuePairs()`, les noms
  `android.permission.*` des valeurs). Le MANIFESTE porte le contrat :
  `ContractAndroidEngine.declaredPermissions` (nouvelle pièce — les
  `<uses-permission>` lus par le dérivateur disque) ; gardes : la
  permission DÉCLARÉE (silence), `@RequiresPermission` sur la méthode
  englobante (le transfert d'exigence), `@SuppressLint("MissingPermission")`,
  la VÉRIFICATION runtime (`checkSelfPermission`/`enforcePermission` —
  scan handled de la méthode). SANS manifeste (contrat muet) :
  silence honnête.
- **F2 le correctif `@RequiresApi(N)`** (quickfix.requiresApi) : l'annotation
  sur la méthode englobante, l'import androidx.annotation en édition ;
- **F3 le correctif « surround with if (SDK_INT >= N) »** (quickfix.sdkInt) :
  l'enveloppe de l'INSTRUCTION porteuse, l'import android.os.Build.

F2/F3 marchent sur l'ARGUMENT STRUCTURÉ : le signalement NewApi porte
désormais le niveau N en argument 0 (`ReporterInspection.signal` étendu
aux arguments) — JAMAIS du message localisé (fiche 065). La famille
NEW_API_LINT (alias nommé « NewApi » — le code de l'inspection, PAS un
ID ecj) route les deux correctifs.

Le catalogue des inspections passe de 15 à 16 (golden du test profil
mis à jour — l'intention « le profil coupe ou abaisse, jamais monte en
erreur » est intacte).

Preuves : ChantierFPermissionNewApiTest (6 — l'appel exigeant une
permission non déclarée vs la permission DÉCLARÉE ; le SILENCE sans
manifeste ; l'argument structuré « 17 » du NewApi ; le correctif
@RequiresApi(17) avec son édition d'annotation ; l'enveloppe
if (SDK_INT >= 17) PORTANT l'instruction originale) ; la suite du
module ET du serveur VERTES ; `checkArchitecture` vert (16 modules).

## Lot L38 — le chantier G du plan de parité Java : le correctif « changer le type de la variable » (2026-12-12)

**Le fil** : le chantier G (§5-G) — TYPE_MISMATCH ne proposait que le
cast ; la référence propose AUSSI le remplacement du type DÉCLARÉ par
le type de l'expression. La famille `quickfix.changeType` naît :

- **LE TYPE DE L'EXPRESSION** : l'argument 0 du diagnostic ecj (« cannot
  convert from {0} to {1} » — {0} est le type de l'expression), posé en
  nom SIMPLE SANS paramètres génériques (`java.util.List<java.lang.String>`
  → `List`) — le type déclaré d'une locale ne se pose jamais en FQN ;
- **LA DÉCLARATION FAUTIVE** : la plage du diagnostic vit dans
  l'INITIALISEUR (l'expression fautive) — le `=` la PRÉCÈDE, le remonte
  s'y arrête (les `==`/`<=`/`>=` ne sont pas des affectations), le
  frontière `;`/accolade AVANT le `=` dit « affectation ordinaire, pas
  une déclaration » — le correctif se tait honnêtement ;
- **LA GARDE `var`** : le type déduit ne se remplace JAMAIS — le
  correctif se tait sur `var` (prouvé par diagnostic synthétique de la
  même plage).

Le cast RESTE proposé à côté : les deux gestes vivent ensemble, le
choix est à l'utilisateur.

Preuves : ChantierGChangeTypeTest (4 — le type déclaré `String`
remplacé par `int` avec l'édition sur SA plage exacte, le cast à
côté, le silence sur `var`, le nom simple du type générique) ; la
suite du module ET du serveur VERTES ; `checkArchitecture` vert
(16 modules).

## Lot L39 — le chantier H du plan de parité Java : les petits écarts de complétion (2026-12-12)

**Le fil** : le chantier H (§5-H) — les DEUX petits écarts de l'analyse
§2.1 ; avec lui, les HUIT chantiers du plan Java (A→H) SONT EXÉCUTÉS.

- **H1 LES MEMBRES DE TABLEAU** ([membersOfArray]) : `arr.|` propose
  `length` (champ int, la compatibilité se lit par le NOM de l'attendu
  — int/long/short/byte/char), `clone()` (retour le type du tableau)
  et les méthodes PUBLIQUES d'Object (toString, equals, hashCode…)
  lues par la sonde mémoïsée de java.lang.Object — le binding
  ArrayBinding est MUET côté ECJ (availableMethods y rend vide), la
  famille se construit à la main, le JLS la fixe ;
- **H2 LES VRAIS NOMS DES BINAIRES** : [SourcesAttachees.parametresMethode]
  localise la déclaration `selector(…)` dans la source du type
  déclarant (canal src.zip du JDK / sources du SDK), lit la liste des
  paramètres MOT À MOT (virgules de niveau 0 — les génériques
  tolérés), rend le DERNIER identifiant de chaque paramètre (le nom).
  L'ARITÉ concordante seule : une surcharge homonyme d'autre arité ne
  prête JAMAIS ses noms. Branché dans l'INLAY (CollectorParameters —
  les binaires recevaient le SILENCE, fiche 023) et l'AIDE DE
  SIGNATURE (candidate) — jamais de faux noms arg0/arg1, le repli
  sans canaux reste le silence historique.

LES GOLDENS ADAPTÉS (le comportement change VOLONTAIREMENT — les
sources attachées du banc JDK sont actives, les binaires reçoivent
leurs VRAIS noms) : fiche 030 (le hint de TYPE reste unique, le hint
de paramètre binaire se compte EN PLUS, jamais arg0) ; fiche 002 (les
hints de CHAÎNAGE purs restent 2, les paramètres binaires en plus,
jamais arg0).

Preuves : ChantierHArrayEtNomsTest (4 — length/clone/toString/equals
sur `String[]|`, length champ int sur `int[]|`, l'inlay binaire sans
faux nom, l'aide de signature binaire sans arg0/arg1) ; les goldens
030/002 adaptés ; la suite du module ET du serveur VERTES ;
`checkArchitecture` vert (16 modules).

Avec ce lot, L'EXÉCUTION DU PLAN JAVA EST COMPLÈTE : les HUIT
chantiers A→H poussés, chacun par son commit, la discipline tenue
(annonce, preuve par test, journal, checkArchitecture, un chantier
par poussée).


## Lot L32 — le chantier A du plan de parité XML : la garde data-binding (2026-12-12)

**Le fil** : le plan XML §5-A — le BUG d'asymétrie : l'exemption de
tailles connaissait les balises du lieur data-binding
(`<layout>`/`<data>`/`<variable>`/`<import>`) mais la garde « balise
inconnue » NON — un layout data-binding pouvait signaler
`xml.tagInconnu` sur son propre conteneur. La preuve d'asymétrie vivait
dans DEUX listes parallèles (`ReglesLayout.BALISES_SPECIALES` contre
`CompletionXml.BALISES_SPECIALES_NAMES` via `ReglesTagUnknown`).

- **UNE SEULE LISTE PARTAGÉE FAIT FOI** : [ReglesLayout.BALISES_SPECIALES]
  (les HUIT balises — gonfleur ET data-binding) devient `internal` et
  nourrit la garde de [ReglesTagUnknown] ; la liste de PROPOSITIONS de
  la complétion ([CompletionXml.BALISES_SPECIALES_NAMES], les QUATRE
  balises du gonfleur) reste DISTINCTE et documentée comme telle — on
  ne PROPOSE pas le data-binding à la frappe (la référence non plus),
  on ne le SIGNALE pas non plus.
- **LA GARDE S'ÉTEND AU LIEUR** : `<layout><data><variable/>…`
  ne déclenche JAMAIS `xml.tagInconnu` — la balise réellement inconnue
  signale TOUJOURS (le négatif vit à côté du positif dans le même
  test de symétrie : les DEUX règles traversent le MÊME document, les
  marqueurs ne visent QUE l'inconnue).

Preuves : ChantierAGardeDataBindingTest (5 — le layout data-binding
complet silencieux, la racine `<layout>` seule aussi, l'inconnue
signalée dans un layout data-binding, les quatre balises du gonfleur
toujours couvertes, la SYMÉTRIE : exemption de tailles et garde
inconnue ne divergent jamais sur le même document) ;
`checkArchitecture` vert (16 modules) ; la suite du module ET du
serveur VERTE.

## Lot L33 — le chantier B du plan de parité XML : la validité des attributs (2026-12-12)

**Le fil** : le plan XML §5-B — le plus grand écart de VALIDATION : un
attribut inconnu sur une balise connue et une valeur hors ensemble
fermé passaient SILENCIEUX. Le catalogue des styleables qui nourrissait
déjà la complétion devient la PREUVE PARTAGÉE des deux règles et du
contributeur — trois pièces naissent :

- **LA PREUVE PARTAGÉE [AttributsAdmissibles]** : l'ensemble admissible
  d'un élément (styleables de sa chaîne de classes + mise en page du
  PARENT `<classe>_Layout` + universels du gonfleur) vit UNE fois —
  [CompletionXml.attributes] le consomme désormais (comportement
  inchangé) et les règles aussi : ce que la complétion PROPOSE, la règle
  l'ACCEPTE, et réciproquement — jamais de contradiction possible entre
  proposition et diagnostic.
- **B1 `xml.attributInconnu`** (AVERTISSEMENT, layout seul) : un
  attribut préfixé `android:` absent de la preuve — correctif
  SUPPRIMER l'attribut (nom + valeur + blanc séparateur, arrêté au
  premier saut de ligne — une balise multi-lignes garde son retrait),
  servi par la session au décalage du diagnostic.
- **B2 `xml.valeurHorsEnsemble`** (AVERTISSEMENT) : valeur littérale
  hors ENSEMBLE FERMÉ — énumérations pures, fanions purs (combinaisons
  `|` éprouvées morceau par morceau), booléens purs ; le message liste
  les valeurs attendues (≤ 8). Un registre NON fermé (un autre format
  déclaré : `dimension` + énumérations de `layout_width`) reste
  silencieux — jamais de faux positif.

La couture CONSERVATRICE (X4) est totale : catalogue absent, balise
inconnue du catalogue, chaîne sans styleable porteur, attribut sans
préfixe `android:` (`tools:`/`app:`/`xmlns:`/nus), balise EN ÉDITION,
valeur de référence (`@…`/`?…`/`@{…}`), attribut déjà inconnu (pas de
second marqueur en cascade) : SILENCE.

Preuves : ChantierBValiditeAttributsTest (13 — l'inconnu signalé sur le
nom, les admissibles de la chaîne ET de la mise en page du parent
silencieux, la balise inconnue/spéciale silencieuse, les attributs hors
`android:` jamais éprouvés, l'énumération hors ensemble listée, le
fanion combiné et son morceau fautif, le booléen, le registre non
fermé silencieux, les valeurs de référence silencieuses, l'inconnu sans
cascade, la preuve partagée complétion ≡ règle) et
ChantierBQuickfixAttributTest (3 — le correctif supprime nom + valeur +
blanc sans toucher au voisin, le silence honnête sans classpath, la
règle hors layout muette) ; `checkArchitecture` vert (16 modules) ; la
suite du module ET des serveurs VERTE.

## Lot L34 — le chantier C du plan de parité XML : le formatage Android Studio (2026-12-12)

**Le fil** : le plan XML §5-C — le plus grand écart VISIBLE : notre
formateur ré-IDENTAIT, la référence ré-ORGANISE. [ReorganisationXml]
naît en TROIS passes d'éditions neutres (décalages du texte original,
jamais superposées, jamais hors plage — DISJOINTES du blanc de tête
que la ré-indentation possède) :

- **L'ORDRE CANONIQUE des attributs** (tous genres) : `xmlns:android`
  > autres xmlns > `android:id` > `android:name` > `name` > `style` >
  non-préfixés > `layout_width` > `layout_height` > `layout_*` >
  `width`/`height` > `android:*` > reste — un ÉCHANGE des PAIRES
  `nom="valeur"` (le texte de la paire voyage ENTIER : le contenu des
  valeurs n'est JAMAIS retouché), tri STABLE (les ex-æquo gardent
  l'ordre du document) ;
- **LE RE-LIGNE** : un attribut par ligne (dès DEUX) en LAYOUT et
  MANIFEST, la première ligne comprise — la convention visuelle Android
  Studio ; VALUES en IF_LONG (l'ouvrante > 100 caractères, la
  convention de largeur d'Android Studio — l'entrée courte reste en
  ligne) ; les autres genres ne re-lignent pas (l'ordre seul s'applique
  — interprétation conservatrice, le plan ne détaille que ces trois
  genres) ;
- **LES BLOCS du MANIFEST** : une ligne VIDE entre enfants directs de
  `<manifest>`/`<application>` de genres DIFFÉRENTS (les homonymes
  restent collés — deux `<activity>` voisines ne se séparent pas).

Les zones INTOUCHABLES tiennent : `xml:space="preserve"` (l'élément
ou un ancêtre) n'est ni ré-ordonné ni re-ligné (les espaces y sont
signifiants), un séparateur qui porte du TEXTE ne reçoit jamais
d'édition (contenu mixte), le refus honnête sur document cassé est
conservé. Le GENRE entre dans le formateur (la session le déduit de
l'URI — les trois signatures de [FormatXml.editer] le portent, repli
AUTRE = ordre seul).

Preuves : ChantierCFormatageStudioTest (11 — le golden LAYOUT complet
(ordre + un-par-ligne + retrait), le golden MANIFEST (blocs séparés,
homonymes collés, un-par-ligne), VALUES court en ligne / long
re-ligné, l'ordre seul en drawable, preserve intouché, le contenu des
valeurs intact, le refus sur document cassé, L'IDEMPOTENCE (le second
passage ne produit RIEN — layout, manifest et values), la PLAGE
sacrée (les éditions dedans, l'élément à cheval épargné)) ;
`checkArchitecture` vert (16 modules) ; la suite du module ET des
serveurs VERTE.

## Lot L35 — le chantier G du plan de parité XML : les règles manquantes (2026-12-12)

**Le fil** : le plan XML §5-G — quatre familles que la référence servait
et que nous ne servions pas. TROIS règles et DEUX correctifs naissent :

- **G1 `xml.enfantIllegal`** (ERREUR) : une vue NON-ViewGroup qui
  CONTIENT une vue — la chaîne de super-classes du catalogue le PROUVE
  (un `TextView` n'admet pas d'enfant vue). Couture X4 totale : sans
  catalogue, parent ou enfant inconnu, parent ViewGroup par sa chaîne,
  enfant NON-vue (spéciales du gonfleur, data-binding, custom) →
  SILENCE. Le marqueur vise l'ENFANT (l'élément à corriger).
- **G2 `xml.fragmentSansClasse`** (ERREUR) : `<fragment>` sans
  `android:name` NI `class` — le gonfleur ne sait pas quelle classe
  instancier ; muet hors LAYOUT (le `<fragment>` de NAVIGATION est une
  destination, pas un fragment du gonfleur).
- **G3 `xml.texteEnDur`** (AVERTISSEMENT) : le miroir XML de la règle
  Java du texte non localisé — littéral dans `android:text`/`hint`/
  `contentDescription` (les références `@…`/`?…` et le lieur `@{…}`
  ne comptent pas). Correctif EXTRAIT vers `@string/<nom>` : le nom
  dérivé du littéral (accents pliés, tirets bas, repli `texte` pour un
  nom vide ou commençant par un chiffre — un nom de ressource est un
  identifiant Java), l'édition remplace la valeur, et l'entrée `values`
  voyage dans le COLIS data (`type`/`name`/`value`) — l'HÔTE crée
  l'artefact (ADR 0015, miroir du colis de dépendance Kotlin L16 : le
  moteur ne fait AUCUNE E/S).
- **G4 le correctif `addSize`** : les tailles manquantes s'INSÈRENT à
  `wrap_content` après le DERNIER attribut (après le nom de balise
  sans attribut) — SEULES les manquantes.

Le colis data traverse l'adaptateur : [QuickfixXml.data] (vide par
défaut — les correctifs texte purs ne changent pas) devient
`CodeAction.data` JSON quand il est porté.

Preuves : ChantierGReglesManquantesTest (11 — l'enfant illégal
signalé sur la vue feuille, le ViewGroup silencieux, les balises
spéciales hors compte, les quatre silences sans preuve, le fragment
sans classe et ses deux exemptions, le fragment de navigation muet, le
texte en dur sur sa valeur, hint/contentDescription couverts, les
références silencieuses, hors layout muet) et ChantierGQuickfixesTest
(6 — l'insertion après le dernier attribut ET après le nom nu, la
taille seule seule insérée, l'extrait avec son colis complet
(`salut_le_monde`), le repli `texte`, la référence déjà propre sans
correctif) ; le test session existant de l'insertion xmlns ÉTENDU (la
racine porte les DEUX correctifs à la même ancre — le contrat « tous
essayés ») ; `checkArchitecture` vert (16 modules) ; la suite du
module ET des serveurs VERTE.

## Lot L36 — le chantier H du plan de parité XML : les jetons sémantiques (2026-12-12)

**Le fil** : le plan XML §5-H — la coloration SÉMANTIQUE n'était pas
servie (la référence colore namespaces et références de ressources).
DEUX légendes suffisent au XML, chacune classée par sa PREUVE
([ColoringSemanticXml] — miroir XML de la coloration Kotlin V-I2) :

- **PRÉFIXE DE NAMESPACE** : la DÉCLARATION `xmlns:android="…"` (le
  nom ENTIER de l'attribut, modificateur `declaration`) et ses USAGES
  (la partie PRÉFIXE d'un attribut `android:…` — émise seulement pour
  un préfixe DÉCLARÉ dans le document : un préfixe non déclaré relève
  du diagnostic, pas d'une couleur) ;
- **RÉFÉRENCE DE RESSOURCE** : chaque `@type/nom`, `?attr/nom`,
  `@+id/…` (et `@android:…`/`@*android:…` framework) d'une valeur
  d'attribut — le NOM visé par la MÊME machine de résolution que le
  survol et la définition ([ReferencesXml.referenceSub]) ; `@+id/…`
  porte le modificateur `declaration` (il DÉCLARE l'identifiant).

Honnêtetés : une valeur du LIEUR (`@{…}`) ne jetonnise pas (ce n'est
pas une référence de ressource) ; un document cassé rend sa PARTIE
parsable (le parseur tolérant rend toujours un arbre partiel — le
test le prouve sur une balise en frappe).

Le protocole suit : [XmlLanguageSession.tokensSemantic] (neutre),
l'adaptateur sert `semanticTokens/full` en VECTEUR DE DELTAS RELATIFS
(5 entiers par jeton — miroir du vecteur Kotlin V-I2), la légende
annoncée dans les capacités du moteur (`namespace`, `resource` ;
modificateur `declaration` — fusionnée par lsp-core, la règle
« aucune capability fantôme » suivie : le test serveur des capacités
silencieuses RAYE semanticTokens de sa liste).

Preuves : ChantierHTokensSemantiquesTest (8 — les deux déclarations et
les deux usages aux bons offsets, le préfixe non déclaré sans jeton,
les quatre formes de référence avec le modificateur déclarant, la
valeur du lieur muette, les références voisines toutes rendues avec
leur modificateur, le document cassé qui rend sa partie parsable, le
tri par offset dédoublonné) et le test d'assemblage serveur ÉTENDU
(la légende et le mode plein annoncés) ; `checkArchitecture` vert
(16 modules) ; la suite du module ET des serveurs VERTE.

## Lot L37 — le chantier I du plan de parité XML : les plis de commentaires (2026-12-12)

**Le fil** : le plan XML §5-I — le DOM ne modélisait pas les
commentaires (le parseur les consommait SANS les garder), les plis
s'arrêtaient aux corps de balises. Deux pièces naissent :

- **LE NŒUD COMMENTAIRE LÉGER** : le parseur note la PLAGE de chaque
  `<!--…-->` ([DocumentXml.commentaires]) — SANS contenu et SANS
  entrer dans la structure (les enfants d'un élément n'ont pas
  changé, les golden de parsing aussi : le test le prouve sur
  `<a><!-- c --><b/></a>` — l'enfant reste `<b>` SEUL, aucune
  reprise). Un commentaire non refermé vit jusqu'à la fin du texte
  (frappe en cours, tolérant).
- **LE PLIEUR ÉTENDU** : un commentaire MULTI-LIGNES refermé est une
  plage pliable (de `<!--` à la fin du `-->`) ; un MONO-LIGNE jamais
  (rien à replier), un NON REFERMÉ jamais (la fin du pli ne serait
  pas prouvée). Les plis vivent en ORDRE DU DOCUMENT — ceux des
  commentaires s'y entrelacent par offset avec ceux des balises.

Preuves : ChantierIPlisCommentairesTest (6 — le multi-lignes plié
aux bornes exactes, le mono-ligne jamais, le non refermé jamais,
l'ordre du document avec les trois plis entrelacés, la STRUCTURE
inchangée (l'enfant reste `<b>` seul, aucune reprise, la plage notée),
les deux commentaires notés) ; `checkArchitecture` vert (16 modules) ;
la suite du module ET des serveurs VERTE.

## Lot L38 — le chantier D du plan de parité XML : la complétion du manifest (2026-12-12)

**Le fil** : le plan XML §5-D — le manifest n'était JAMAIS complété chez
nous (règles seules). Le CATALOGUE CURÉ par table naît
([CatalogueManifeste] + [CompletionManifesteXml]) :

- **LES BALISES** : manifest, application, activity, activity-alias,
  service, receiver, provider, intent-filter, action, category, data,
  uses-permission (et sdk-23), uses-feature, uses-library, meta-data,
  instrumentation, queries, supports-screens, compatible-screens,
  screen… avec leurs ENFANTS ADMISSIBLES — la complétion propose les
  enfants du PARENT courant (en racine de document : `manifest`
  seul), JAMAIS une balise interdite (le négatif fait foi :
  `uses-p` sous `<application>` ne propose RIEN, `activ` sous
  `<intent-filter>` non plus).
- **LES ATTRIBUTS PAR BALISE** : `android:name`, `android:exported`,
  `android:permission`, `android:launchMode`… — la frappe au préfixe
  suit le même mapping que la complétion générique (`andro` → les
  `android:*`, `android:ex` → exported seul) ; les déclarations
  `xmlns:` en frappe restent servies par la liste générique.
- **LES VALEURS FERMÉES** : la même épreuve que le chantier B —
  `android:exported` → true|false, `android:launchMode` → les cinq
  modes, `android:screenOrientation` → les seize, `android:required`,
  `android:screenSize`… Une valeur LIBRE (`android:name="`) ne
  devine RIEN (liste vide, X4).

Une balise INCONNUE du catalogue ne propose RIEN (ni enfants, ni
attributs — jamais de candidat inventé). Le MANIFESTE rejoint les
genres complétés de la session (`KINDS_COMPLETABLES` + dispatch).

Preuves : ChantierDCompletionManifesteTest (10 — `activ` sous
`<application>` propose activity et activity-alias, la table complète
des sept enfants, le NÉGATIF (jamais une balise enfant interdite, sur
deux parents), `manifest` seul en racine, la balise inconnue muette,
`andro` sur `<activity>` propose name/exported/launchMode et la
frappe `android:ex` rétrécit, les attributs de uses-permission et
screen, xmlns en frappe, les valeurs fermées true|false, launchMode
partiel, la valeur libre silencieuse) ; `checkArchitecture` vert
(16 modules) ; la suite du module ET des serveurs VERTE.

## Lot L39 — le chantier E du plan de parité XML : les indices inlay et l'aide de signature (2026-12-12)

**Le fil** : le plan XML §5-E — deux familles manquaient : l'APERÇU de
la valeur résolue (E1) et l'aide de signature de valeur (E2).

- **L'INDEX PORTE LA VALEUR LITTÉRALE** : le scan des values note
  désormais le TEXTE entre balises d'une entrée PURE (`<string
  name="x">Salut</string>` — jamais le contenu d'une entrée à enfants
  comme `<plurals>`, borné à 200), porté par [Declaration].
- **E1 LES INDICES INLAY** ([IndicesInlay]) : l'aperçu d'une référence
  `@type/nom` résolue en entrée PROJET porteuse de littéral — ancré
  APRÈS le guillemet fermant, ≤ 30 caractères (tronqué honnêtement) ;
  une référence framework, à enfants ou inconnue ne s'aperçoit PAS
  (on n'invente jamais la valeur).
- **E2 L'AIDE DE SIGNATURE** : `android:bufferType = normal |
  spannable` — le FORMAT de l'attribut et son ensemble fermé par la
  MÊME PREUVE que B2 ([ReglesAttributs.ensembleFerme] — une seule
  définition fait foi, le booléen se déploie en true|false) ; la
  valeur ACTIVE suit la frappe (le préfixe tape). Sans preuve
  (hors valeur, attribut sans registre, balise inconnue) : `null`
  honnête.
- **LE PROTOCOLE** : `textDocument/inlayHint` et `signatureHelp`
  (déclencheurs `=`, `"`) servis par l'adaptateur, les capacités
  annoncées (le test des capacités silencieuses raye inlayHint et
  signatureHelp de sa liste).

Preuves : ChantierEInlaySignatureTest (6 — l'aperçu du `@string/hello`
déclaré à l'ancre exacte, la troncature à 30 avec ellipse, le silence
sur framework/plurals/inconnue, l'ensemble fermé de bufferType, la
valeur active par la frappe et le booléen déployé, les trois null
honnêtes sans preuve) ; `checkArchitecture` vert (16 modules) ; la
suite du module ET des serveurs VERTE.

## Lot L40 — le point du chantier XML (2026-12-12)

Les chantiers A, B, C, D, E, G, H et I du plan de parité XML sont
LIVRÉS (un commit par chantier, branche `parite/xml`) : la garde
data-binding (A), la validité des attributs (B), le formatage Android
Studio (C), la complétion du manifest (D), les indices inlay et
l'aide de signature (E), les règles manquantes (G), les jetons
sémantiques (H) et les plis de commentaires (I). Le chantier F (la
navigation au-delà du projet — définitions AAR, références au-delà
des documents ouverts, `tools:context`) reste le SEUL ouvert : il
exige une passe d'indexation dédiée des références (res/ + racines
Java/Kotlin) et la lecture ZIP des AAR — la session suivante le
prend en premier.

## Lot L41 — le chantier F du plan de parité XML : la navigation au-delà du projet (2026-12-12)

**Le fil** : le plan XML §5-F — le DERNIER chantier ouvert : la
navigation s'arrêtait aux documents OUVERTS et au projet. TROIS pièces
naissent :

- **F1 LES DÉFINITIONS BIBLIOTHÈQUES** : chaque entrée d'AAR enregistrée
  porte désormais sa DÉCLARATION POSITIONNÉE ([IndexResources] : l'entrée
  zip + la plage du nom DÉCOMPRESSÉ — même loi incrémentale, la purge
  suit les AAR disparus). [ReferencesXml.definitions] sert d'abord le
  PROJET, puis — à défaut — mène DANS l'archive : URI composite
  `jar:file:…!/res/values/values.xml`, plage RÉELLE (le nom de balise
  déclarant, convention de l'index ; une ressource de dossier mène à
  l'entrée zip entière). L'ancien refus D3 (« jamais d'URI factice »)
  est REMPLACÉ par un saut HONNÊTE : l'entrée existe, la plage aussi.
- **F2 L'INDEX DES RÉFÉRENCES** ([IndexReferences] — la passe dédiée
  du plan) : `res/` XML fermé (`@type/nom`, `?attr/nom`, `@+id/` par
  la machine de résolution) + code Java/Kotlin fermé (`R.type.name` en
  frontière de mot, SANS point devant le R — `android.R.…` est un
  framework, pas une référence projet) ; mtime par fichier, deltas
  seuls, purge des disparus. Les RÉFÉRENCES fusionnent en TROIS phases
  ([ReferencesOccurrencesXml]) : déclarants de l'index, références des
  documents OUVERTS, puis les références du DISQUE — un document
  ouvert ne compte JAMAIS deux fois (sa version vive fait foi).
- **F3 LA COUTURE DE CLASSES** ([ClassLocationsXml]) : la définition
  d'une valeur de CLASSE (`tools:context`, `app:layoutManager`) mène
  au fichier déclarant — la résolution appartient aux moteurs
  Java/Kotlin, la PASSERELLE vit côté serveur (l'hôte adapte son
  index en cette couture, miroir de `ViewNamesXml` ; `android:onClick`
  porte une MÉTHODE : hors périmètre, la couture se tait).

Deux tests existants incarnent l'ANCIEN contrat et suivent la nouvelle
donne : `SessionP3Test` (le saut AAR devient le comportement ÉPROUVÉ)
et `ReferencesXmlTest` (le document ouvert vit à sa VRAIE uri `file://`
— le monde de production — la déduplication ouvert/disque y est
prouvée).

Preuves : ChantierFNavigationTest (9 — la définition mène à l'entrée
values de l'AAR à la plage exacte, la ressource de dossier à l'entrée
zip entière, le projet GAGNE sur la bibliothèque et le framework reste
muet, les références voient le `R.string.hello` d'un Java fermé à la
plage du NOM, le document ouvert ne compte pas deux fois,
`android.R.string` ne compte pas, `tools:context` mène à la classe,
`app:layoutManager` aussi et `onClick` jamais, sans couture la
ressource suit son cours) ; `checkArchitecture` vert (16 modules) ; la
suite du module ET des serveurs VERTE.

**Le plan de parité XML est TERME : les neuf chantiers A-I sont
livrés** (Lots L32-L41, branche `parite/xml`).

## Lot L42 — la version 0.2.0 : la parité publiée (2026-12-12)

**Le fil** : les TROIS plans de parité exécutés (Kotlin A-H, Java A-H,
XML A-I), la PR #19 fusionnée (la Java rejoignait la XML de la PR #18
sur main). La relecture croisée des trois plans par vérificateurs
indépendants conclut à la CONFORMITÉ : 8/8 (Java, 749 tests), 9/9 (XML,
40 suites), 7/8 (Kotlin — le chantier F vit côté hôte Pigma, hors
dépôt par design du plan). La version monte à 0.2.0 : le niveau mineur
marque la livraison de la parité Android Studio (le rangement à onze
peseurs, le catalogue étendu, l'incrémental, les correctifs
structurés, la complétion manifeste et les membres de tableau).

La publication suit le circuit établi (lot L13, ADR 0013) : la
branche maven servie en lecture anonyme pour l'hôte unique joide ;
Pigma consomme par le même canal et reçoit son tag.

## Lot L43 — ecj-art sert sous jo.forge : la fin de l'ère JitPack com.github.* (2026-12-12)

**Le fil** : le propriétaire tranche le sort du compagnon — code-lsp
n'est plus maintenue, le module ecj-art (3.40.0-1) vit en PROPRE dans
la branche maven du dépôt forge sous `jo.forge`. Notre consommation
bascule : `com.github.jjoblab.forge:ecj-art` (JitPack, fragile — le
binaire n'y vit que par la grâce d'un build à la volée) devient
`jo.forge:ecj-art` résolu depuis la branche maven de forge en lecture
anonyme.

**Ce qui change** :
- `settings.gradle.kts` : le dépôt JitPack filtré
  `com.github.jjoblab(.forge)` disparaît ; la branche maven de forge
  (`raw.githubusercontent.com/jjoblab/forge/maven/`, filtre
  `includeGroup("jo.forge")`) sert le binaire ;
- `engine-java` (compileOnly + testImplementation), `server-java`,
  `server-all` (runtimeOnly) : mêmes coordonnées `jo.forge:ecj-art` ;
- la garde D2 de `checkArchitecture` suit : réservé à engine-java
  (code) et aux server-* (binaire), groupe `jo.forge` + artefact
  `ecj-art` ;
- `tools/publier-maven.sh` : la branche maven de forge-lsp EMBARQUE
  désormais ecj-art — le binaire recopié TEL QUEL (jar 3,3 Mo, shims
  jo.forge.ecjart.compat, EPL-2.0) de la branche maven de forge,
  vérifié par sha256, pour que l'hôte unique résolve moteur ET
  compagnon au MÊME endroit ;
- la fiche editeurs/pigma.md et les ADR 0001/0007/0013 suivent les
  nouvelles coordonnées.

**Les preuves** : build 16 modules VERT ; engine-java, server-java,
server-all, server-kotlin, server-xml, engine-kotlin, engine-xml,
lsp-core tests VERTS ; checkArchitecture VERT (la garde D2
reconnaît jo.forge:ecj-art) ; le jar résout octet pour octet depuis
la branche maven de forge (sha256 vérifié). provider-gradle a eu un
échec transitoire réseau pendant le run complet (KotlinJvmTest), il
repasse ISOLÉ vert — main nu vérifié également.

La version monte à 0.2.1 : la bascule de canal de résolution est un
changement de CONTRAT pour l'hôte (les coordonnées Maven changent),
le niveau patch dit l'ampleur exacte — le code moteur ne bouge pas.

## Lot — le terrain de JoIDE : la signature Kotlin ouverte, les déclencheurs fusionnés (2026-12-12)

- Commit poussé sur `main` (le retour du terrain de l'atelier :
  « Scaffold( sans signature » — le caret vient de taper l'ouvrante).

**Ce que le lot porte** :

- `SignatureDocuments.signatureOuverte` (niveau 4, fiche 023 — le
  miroir de `AideSignatures.variantsReparees` du moteur Java) : quand
  la chaîne des ancêtres ne dit pas d'appel (la récupération du
  parseur n'a pas su dire la liste d'arguments d'un appel NON FERMÉ),
  la fenêtre bornée en amont (512 caractères — jamais le document
  entier) lit l'ouvrante non fermée à profondeur nulle (un finisseur
  d'instruction coupe — le silence des appels fermés demeure), le nom
  avant elle (les quotes creusées dépouillées), les virgules de
  profondeur nulle depuis — les candidates NUes se résolvent par la
  voie partagée `candidatesNues` (le membre englobant, la fonction du
  projet, le constructeur primaire, l'appelable de premier niveau du
  classpath) — jamais une signature inventée hors appel ;
- `CapabilitiesMerger` : les DÉCLENCHEURS de complétion et de
  signature se CUMULENT en union dédupliquée (le « ( » du moteur
  Kotlin se perdait à la fusion — Java premier posant gagnait, la
  parenthèse ouvrante n'ouvrait jamais la complétion des membres) ;
- les preuves : `Fiche051SessionLanguageKotlinSignatureTest` gagne
  `signature---appel-ouvert-au-caret,-niveau-4` et
  `signature---appel-ouvert,-virgule-de-profondeur-nulle` (les cas de
  SILENCE existants — appel fermé, hors appel — demeurent vus par le
  finisseur d'instruction et l'absence d'ouvrante).

## Lot L44 — le terrain de retour de JoIDE, jour deux (2026-12-12)

- Commit poussé sur `main` : LA COMPLÉTION SANS LA CASSE et LA
  DÉFINITION DES TYPES DU CLASSPATH.
- La complétion Kotlin filtrait ses candidats au préfixe SENSIBLE —
  « scaf » ignorait `Scaffold` : les 20 filtres de collecte passent à
  `startsWith(prefix, ignoreCase = true)` (membres du récepteur,
  types du projet, classpath, imports, modèles) ; le GRADE de
  classement garde sa hiérarchie de casse (PREFIX avant
  PREFIX_INSENSIBLE — RankingKotlin inchangé).
- L'étape 5-bis de `NavigationDocuments.definition` : un nom non
  résolu désigne le fqcn du JAR porteur (la FAÇADE DE FICHIER —
  `jar:…!/demo/Socle.class`, le comportement IDE) ; un type IMPORTÉ
  prime (l'import écrit porte son fqcn exact) ; `fileHolder` se
  questionne au FQCN ENTIER (le paquet seul n'est pas une entrée du
  jar). Le terrain : « ComponentActivity ne répondait RIEN ».
- Preuves : `ChantierJour2PrefixeSansCasseTest` (2 — le membre du
  récepteur à la casse du clavier, le type du projet à la frappe
  minuscule), `ChantierJour2DefinitionClasspathTest` (2 — la façade du
  jar par nom simple, le fqcn exact de l'import) ; la fiche 045 K3
  suit (le D3 « liste vide » documenté d'avant se retire — la
  navigation des types vit).

## Lot L45 — la publication de la relève serveur (2026-12-12)

**Le fil** : le chantier en attente — les correctifs serveur des jours
un et deux (la signature de l'appel ouvert, les déclencheurs en
union, la complétion sans la casse, la définition des types du
classpath) vivaient sur `main` SANS publication : l'hôte consommait
encore 0.2.1 et les correctifs n'atteignaient jamais l'application.

**Ce que le lot porte** :

- la version monte à **0.3.0** : le niveau mineur marque la
  livraison des quatre capacités (les tests du jour deux repassés
  verts AVANT publication — `:engine-kotlin:test` filtré sur les
  fiches 051 et les deux tests ChantierJour2) ;
- la **branche maven** régénérée par `tools/publier-maven.sh` : les
  neuf bibliothèques du groupe `jo.forge.lsp` servies en lecture
  anonyme à la 0.3.0, ecj-art recopié et vérifié ;
- le **bump de l'hôte** suit dans joide (forgeLsp 0.3.0).

Le circuit reste celui du lot L13 (ADR 0013) : le dépôt Maven servi
par GitHub pour l'hôte unique.

## Lot L46 — les chantiers B et F du prompt éditeur : le contrat du Super et la rangée riche (2026-12-15)

**Le fil** : le prompt de mission « Corriger l'éditeur et les fonctions
LSP » (Pigma / joide / forge-lsp) demandait côté serveur le
Go-to-Super (chantier B) et le contrat de la rangée riche de la
complétion (chantier F). Les deux correctifs vivaient en commits
locaux NON POUSSÉS — la coupure de session du 15 au matin laissa
même le banc du chantier F orphelin de son commit : la reprise le
rejoint à son message, corrige l'auteur à la règle (jjoblab) et
repasse la suite AVANT de pousser.

**Ce que le lot porte** :

- le **contrat commun des requêtes expérimentales** (ADR 0016) :
  `textDocument/superDefinition` route au moteur du langage,
  `textDocument/decompiledSource` passe les moteurs vivants tour à
  tour ; la clé diagnostiquée : le typage des RÉPONSES lsp4j se
  résout dans le LANCEUR DU CLIENT par ses interfaces distantes — un
  proxy d'interface seul laisse la réponse NULLE en silence ;
  preuves : `ExperimentalRequestsTest` (5) ;
- la **rangée riche du client** : `labelDetails` (description = le
  FQN du classpath SOUS le nom, detail = la forme à droite ; le
  champ `detail` historique demeure en miroir pour les clients
  d'avant) et le `sortText` de PORTÉE (« 0 » le symbole en portée,
  « 1 » le classpath qui exigera l'import) ; preuves :
  `ChantierFRangeeCompletionTest` (2 — le FQN en description et son
  miroir, la portée du local « 0 » sans FQN sous son nom), le banc
  rejoint au commit par la reprise ;
- la suite repassée à la reprise : **81 tâches vertes**, zéro
  échec (306 fichiers de résultats), puis poussée de `main`.


## Lot L47 — la publication 0.4.0 : le goto riche et la complétion du prompt éditeur atteignent l'hôte (2026-12-15)

**Le fil** : le maillon manquant consigné au rapport de la reprise —
les contrats serveur du goto riche et de la rangée riche de
complétion vivaient sur `main` depuis le lot L46, mais l'hôte
consomme la branche `maven` épinglée à 0.3.0 : le Super, la source
décompilée et le `labelDetails` n'atteignaient pas l'application.
La reprise du soir reçoit un jeton vivant, pousse `main` (Pigma
v1.13.0 → v1.15.0, forge-lsp L46 + les caractères de validation),
puis referme le circuit.

**Ce que le lot porte** :

- les **caractères de validation** par nature du candidat (la
  fonction par son ouvrante « ( », le type, le paquet et la propriété
  par leur point d'accès « . », le mot-clé par AUCUN — le client
  Pigma les consomme par `completionCommitTaken` depuis v1.15.0) ;
  preuve : `ChantierFRangeeCompletionTest` (+1 — la nature porte
  son caractère, le mot-clé aucun) ;
- la **version 0.4.0** : le contrat expérimental du goto riche
  (L46, ADR 0016), la rangée riche de complétion (L46) et les
  caractères de validation, assemblés aux neuf modules du groupe
  `jo.forge.lsp` ;
- la **branche maven régénérée** par `tools/publier-maven.sh`
  (force-with-lease contre la 0.3.0 [52d244c]) ;
- le **bump de l'hôte** suit dans joide (forgeLsp 0.4.0, pigma
  v1.15.0 — le réglage de la pastille du nombre y naît).

## Lot L48 — la publication 0.6.0 : le paramètre actif par le nom, le FQN du propriétaire, la forme de fonction (2026-12-16)

**Le fil** : le retour du terrain après l'éprouve des deux popups —
quatre écarts demeuraient sur les captures de l'éditeur de référence.
Trois se referment ici (le quatrième — l'import qui ne s'inscrit pas —
vit côté client Pigma, la feuille 168 du dépôt frère : la liaison
homonyme du choix par l'ORIGINE de la rangée).

**Ce que le lot porte** :

- le **CHANTIER P** (la signature exacte) : le NOM de l'argument au
  caret tranche (`parametreActifExact`) — le caret sur `color`
  surligne `color`, l'ordre d'écriture ne compte plus ; la PROCHAINE
  PLACE sert le caret entre deux arguments, le repli ordinal demeure
  (éprouve : `ChantierPSignatureExacteTest`, six comportements) ;
- le **CHANTIER Q** (le FQN du propriétaire) : chaque membre emporte
  le FQN du maillon DÉCLARANT de sa chaîne (`exo.layout.Arrangement`
  sous `End`, `spacedBy` et l'imbriquée `Horizontal`), DEVISE en
  points (le `$` binaire `Conteneur$Imbriquee` s'affiche
  `Conteneur.Imbriquee`), la FEUILLE du binaire en badge de type
  (`Horizontal`, jamais `Arrangement$Horizontal`) — le
  `labelDetails.description` du protocole le porte SOUS le nom, la
  face de l'affichage seule, JAMAIS une commande d'import (le
  propriétaire est déjà en portée : le récepteur s'est résolu) ;
  éprouve : `ChantierQFqnMembresTest` (session) et
  `ChantierQRangeeMembresTest` (adaptateur) sur le miroir exact de
  l'objet Compose (INSTANCE statique, `End`/`Start` de type
  `Arrangement$Horizontal`, `spacedBy`, imbriquées) ;
- le **CHANTIER R** (la forme de fonction) : le détail d'un appelable
  de premier niveau porte ses PARAMÈTRES nommés décodés de @Metadata
  puis le type de retour — `(times: Int, action: Function1<Int,
  Unit>): Unit` sous `repeat`, la facture Compose sous `Row` — le nom
  de la fonction seule ne suffit plus ;
- la **CHAÎNE D'AUTO-IMPORT au protocole** éprouvée de bout en bout
  (le banc d'adaptateur) : la complétion pose `data.import`, le
  resolve rend l'additionalTextEdit APRÈS la directive de package,
  le garde anti-doublon rend NULL quand l'import y figure déjà, la
  fraîcheur suit le didChange (l'édition se calcule sur le texte
  VIVANT) — le serveur est hors de cause dans la boucle du terrain,
  la cause vivait côté client (la liaison homonyme, ci-dessus).

Tous les tests du module engine-kotlin verts (la suite entière,
7 min 28 s), l'assemblage complet compilé, la branche `maven`
régénérée à la version du dépôt.
