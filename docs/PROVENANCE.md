# Registre de provenance — forge-lsp

> Exigence D8 : tout code ou toute donnée repris d'un autre dépôt est
> inscrit ici (origine, commit source, licence, date, modifications).
> Le dépôt `jjoblab/code-lsp` est en lecture seule : référence de
> comportement et source de code à porter (même propriétaire, Apache-2.0).

| Date | Fichier/ensemble destination | Origine (dépôt @ commit) | Licence | Modifications |
|---|---|---|---|---|
| 2026-12-07 | *aucun code porté à ce jour* — le lot L0 ne reprend que de la documentation (cet inventaire cite code-lsp) | — | — | — |
| 2026-12-08 | Lot L1 (`workspace-model/` : schéma, bibliothèque, CLI, échantillons) | **code neuf** — rien de porté ; la structure de l'exemple JSON du prompt de mission (§5.2) inspire les échantillons golden | — (Apache-2.0 du dépôt) | — |
| 2026-12-08 | Lot L2 (`lsp-core/`, `provider-api/`, `provider-static/`, `provider-file/`, `testing/`) | **code neuf** — rien de porté de code-lsp ; dépendances tierces : lsp4j 0.21.2 + gson (EPL-2.0, ADR 0004, bibliothèque publiée — pas du code repris), kotlinx-serialization-json (L1) | — (Apache-2.0 du dépôt) | — |
| 2026-12-08 | Lot L4 étape 1 (`engine-java/src/` : 98 fichiers principaux, 109 fichiers de test, fixtures `projetandroid/` + `projetreel/`) | `jjoblab/code-lsp` @ `bb5d2c8` — `lsp-java/moteur` (module `:java`, étiquette v2.2.0-1, branche `refonte/forge-bridge`) | Apache-2.0 (même propriétaire) | renommage de paquet `jo.codeide.lsp.java` → `jo.forge.lsp.engine.java` (sources et chaînes) ; paquets `protocol/` (12 fichiers) et `launcher/` (3) NON portés — le protocole vit dans lsp-core (ADR 0004), le lanceur dans server-java : colle réécrite en étape 2 ; `bench/FormatExchangeTest` non porté (source set `formatBanc`, banc de parité croisé hors périmètre L4) ; `DoubleBufferTest` (464 l., traversait `protocol.JavaLanguageServer`) reporté à l'adaptateur ; méthode href (G-023) de `ComplementCatalogTest` reportée à l'adaptateur |
| 2026-12-08 | Lot L4 étape 2 (`engine-java/…/adapter/` : ServiceDocumentsJava [2 300 l.], EngineJava, LspConverter, PublisherDiagnostics, StatesDocuments, SymbolsSpace, ServerCapabilityCatalog, LensesCode, RangesVisible, ServiceExperimental, AuxiliairesProtocol) | `jjoblab/code-lsp` @ `bb5d2c8` — `lsp-java/moteur/src/main/kotlin/jo/codeide/lsp/java/protocol/` (JavaLanguageServer.kt + 11 fichiers) | Apache-2.0 (même propriétaire) | chirurgie de JavaLanguageServer : cycle de vie (initialize/shutdown/gardes) et régime figé RETIRÉS (installés par EngineJava : connect/installer/prechauffage/fermer), le reste repris intégritalement ; renommage de paquet + `envLive` → environnement. `engine-java/…/index/IndexJarPersistant` : code NEUF (CIDX avait été retiré de code-lsp — rien à reprendre) |
## Méthode

1. Avant de porter un fichier : noter la ligne ci-dessus (chemin source
   exact, commit, licence).
2. « Modifier » = tout : renommage de paquet, adaptation d'API,
   suppression de la colle hôte. Décrire les modifications en une ligne
   par nature (pas ligne à ligne).
3. Les données (grammaire vendorée, fixtures, golden) suivent la même
   règle — avec l'empreinte du contenu source quand il existe.
4. La notice EPL-2.0 d'ECJ vit dans le dépôt Forge (artefact `ecj-art`) ;
   `forge-lsp` cite l'artefact binaire, il ne redistribue pas ECJ en
   source.

| 2026-12-08 | `provider-gradle/src/main/resources/forge-lsp/forge-lsp-model.init.gradle` + tests | code neuf (aucune reprise) | — | écrit pour le lot L7 ; l'algorithme d'empreinte des fichiers de build est la réimplémentation EXPLICITE de l'algorithme-contrat documenté dans `provider-api:BuildFilesHash.kt` (parité prouvée par double implémentation dans les tests) |

| 2026-12-08 | Lot L5 (`engine-xml/src/` : 47 fichiers principaux, 26 fichiers de test, fixtures `projetreel/`, descripteur de pack + ServiceLoader réécrits) | `jjoblab/code-lsp` @ `bb5d2c8` — `lsp-xml/moteur` (module `:xml`, étiquette v2.2.0, branche `refonte/forge-bridge`) | Apache-2.0 (même propriétaire) | renommage de paquet `jo.lspxml` → `jo.forge.lsp.engine.xml` (sources, chemins de ressources et identifiant de pack `jo.codeide.lsp.xml` → `jo.forge.lsp.engine.xml`) ; paquets `launcher/` (3 fichiers) et `server/` (XmlLanguageServer) NON portés — le lanceur vit dans server-xml (L8), la couche protocole devient l'adaptateur (ADR 0007/0008) ; 2 retours de type explicites ajoutés pour `explicitApi()` (`ObserverIndexationXml.onEvent`, `PoigneeObservationVideXml.close`) ; la suite JUnit 4 est portée TELLE QUELLE (engine vintage du dépôt, ADR 0008) |
| 2026-12-08 | Lot L5 (`engine-xml/…/adapter/` : ServiceDocumentsXml [~700 l.], EngineXml, VueNomsJars) | `jjoblab/code-lsp` @ `bb5d2c8` — `lsp-xml/moteur/src/main/kotlin/jo/lspxml/server/XmlLanguageServer.kt` (898 l.) | Apache-2.0 (même propriétaire) | chirurgie de XmlLanguageServer : cycle de vie (initialize/shutdown/gardes/machine d'états) et régime figé (classpathFactory, mode autonome, halt) RETIRÉS (installés par EngineXml : connect/installer/fermer), le reste repris intégritalement (conversions, débouncing, miroir de documents) ; ÉCART assumé (ADR 0008) : l'annonce serveur passe `Full` → `Incremental` (lsp-core maître de textDocumentSync) — l'adaptateur APPLIQUE les changements à plage ; `capabilitiesOfEngine()` extraite pour la contribution ADR 0007 ; `republierDocumentsOuverts()` AJOUTÉE (LIVE-REPUBLISH par l'observateur d'indexation). `EngineXml` (façade SPI) et `VueNomsJars` (vue de noms des jars, garde X4) : code NEUF (la traduction modèle → `ClasspathXml` n'existait pas dans code-lsp — c'était le pont `:forge-bridge`) |
