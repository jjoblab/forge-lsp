// forge-lsp — serveurs LSP Java, Kotlin et XML indépendants.
// Architecture cible : §4 du prompt de mission (ADR 0001). Les règles de
// dépendance sont VÉRIFIÉES par la tâche checkArchitecture du build racine —
// un module qui s'écarte de la table ci-dessous casse le build, pas la doc.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    // Les dépôts sont déclarés ICI uniquement (aucun bloc repositories()
    // dans les modules) — la même discipline que forge et code-lsp.
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // ecj-art : la SEULE dépendance entrante issue de Forge, en BINAIRE
        // (partie I-A du prompt, D2). Servi par la BRANCHE MAVEN du dépôt
        // forge en lecture anonyme (jo.forge:ecj-art — le pom de setup y
        // référence déjà sous ce groupe) ; l'ère JitPack com.github.*
        // prend fin : code-lsp n'est plus maintenue. mavenLocal en tête
        // de développement local.
        mavenLocal()
        maven(url = "https://raw.githubusercontent.com/jjoblab/forge/maven/") {
            content { includeGroup("jo.forge") }
        }
        // LE MIROIR CENTRAL DE GOOGLE (le terrain du 2026-12-10, le remède
        // du dépôt frère joide : Maven Central répond 429 aux adresses des
        // runners comme à celles du bac à sable). Son miroir officiel sert
        // LE MÊME dépôt sous une autre adresse — la résolution y respire
        // quand Central s'essouffle.
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2")
        // syntax-api (lot L6) : la grammaire Kotlin vendorée est écrite
        // CONTRE cette API — publiée dans intellij-dependencies (pas sur
        // Central, avec ses transitifs lang-syntax/annotations), épinglée
        // 0.3.340 par le tag amont v2.3.0 (ADR 0009). Central reste
        // devant : ce qui s'y trouve (annotations…) s'y résout.
        maven(url = "https://cache-redirector.jetbrains.com/intellij-dependencies") {
            content { includeGroup("org.jetbrains") }
        }
        // d8/r8 (lot L8, ADR 0010) : l'OUTIL de dexage du pack ART vit
        // chez Google (pas sur Central) — version épinglée 8.6.27, la
        // famille 8.6 mesurée par l'ADR 0004 (d8 du build-tools 35).
        maven(url = "https://dl.google.com/android/maven2") {
            content { includeGroup("com.android.tools") }
        }
    }
}

rootProject.name = "forge-lsp"

// Le contrat neutre : le modèle d'espace de travail (schéma JSON + bibliothèque).
// Ne dépend de RIEN (sauf une bibliothèque JSON, dès le lot L1).
include(":workspace-model")
project(":workspace-model").projectDir = file("workspace-model")

// Le socle LSP : protocole, cycle de vie, documents, annulation, index, mémoires.
include(":lsp-core")
project(":lsp-core").projectDir = file("lsp-core")

// Les fournisseurs du modèle : l'interface SPI, puis les trois implémentations.
include(":provider-api")
project(":provider-api").projectDir = file("provider-api")
include(":provider-static")
project(":provider-static").projectDir = file("provider-static")
include(":provider-file")
project(":provider-file").projectDir = file("provider-file")
// Le script d'initialisation Gradle vit en RESSOURCE (aucune dépendance).
include(":provider-gradle")
project(":provider-gradle").projectDir = file("provider-gradle")

// Les moteurs — ils ne se connaissent PAS entre eux (interface commune dans lsp-core).
include(":engine-java")
project(":engine-java").projectDir = file("engine-java")
include(":engine-kotlin")
project(":engine-kotlin").projectDir = file("engine-kotlin")
include(":engine-kotlin-k2")
project(":engine-kotlin-k2").projectDir = file("engine-kotlin-k2")
include(":engine-xml")
project(":engine-xml").projectDir = file("engine-xml")

// Les points d'entrée : assemblage uniquement, aucune logique métier.
// server-common (L8) : le socle PARTAGÉ des lanceurs — découverte des
// fournisseurs, adaptateur ModelSource, ligne de commande et transports.
include(":server-common")
project(":server-common").projectDir = file("server-common")
include(":server-java")
project(":server-java").projectDir = file("server-java")
include(":server-kotlin")
project(":server-kotlin").projectDir = file("server-kotlin")
include(":server-xml")
project(":server-xml").projectDir = file("server-xml")
include(":server-all")
project(":server-all").projectDir = file("server-all")

// Le harnais de test (client LSP scripté, fixtures, comparaisons golden).
include(":testing")
project(":testing").projectDir = file("testing")
