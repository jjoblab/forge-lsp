// forge-lsp — build racine. Les conventions (Kotlin 100 %, Java 17,
// explicitApi) s'appliquent à TOUS les modules ; la tâche checkArchitecture
// vérifie les règles de dépendance de l'ADR 0001 (§4.2 du prompt) sur les
// configurations Gradle RÉELLES et le bytecode des jars PRODUITS — pas sur
// la documentation.
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.jvm.tasks.Jar

plugins {
    kotlin("jvm") version "2.2.10" apply false
}

// Les règles de dépendance (ADR 0001, §4.2) — la SEULE source de vérité.
// Chaque module → les dépendances de PROJET autorisées. Les moteurs ne se
// connaissent pas entre eux ; workspace-model ne dépend de rien ; les
// serveurs assemblent ; provider-gradle est livré en ressource (aucune
// dépendance compilée).
val autorisations: Map<String, Set<String>> = mapOf(
    "workspace-model" to emptySet(),
    "lsp-core" to setOf("workspace-model"),
    "provider-api" to setOf("workspace-model"),
    "provider-static" to setOf("provider-api", "workspace-model"),
    "provider-file" to setOf("provider-api", "workspace-model"),
    "provider-gradle" to emptySet(),
    "engine-java" to setOf("lsp-core", "workspace-model"),
    "engine-kotlin" to setOf("lsp-core", "workspace-model"),
    "engine-kotlin-k2" to setOf("lsp-core", "workspace-model"),
    "engine-xml" to setOf("lsp-core", "workspace-model"),
    // ADR 0007 (lot L4) : les server-* assemblent moteurs et harnais —
    // « testing » est leur dépendance de TEST (tests d'assemblage : le
    // vrai filage JSON-RPC du harnais autour du serveur assemblé).
    // ADR 0010 (lot L8) : « server-common » est le socle PARTAGÉ des
    // lanceurs — découverte des fournisseurs (d'où provider-file/static),
    // adaptateur ModelSource, ligne de commande et transports.
    "server-common" to setOf(
        "provider-api", "provider-file", "provider-static",
        "lsp-core", "workspace-model"),
    "server-java" to setOf("server-common", "engine-java", "provider-api", "lsp-core", "workspace-model", "testing"),
    "server-kotlin" to setOf("server-common", "engine-kotlin", "provider-api", "lsp-core", "workspace-model", "testing"),
    "server-xml" to setOf("server-common", "engine-xml", "provider-api", "lsp-core", "workspace-model", "testing"),
    "server-all" to setOf(
        "server-common",
        "engine-java", "engine-kotlin", "engine-xml",
        "provider-api", "lsp-core", "workspace-model", "testing"),
    "testing" to setOf("lsp-core", "workspace-model"),
)

// Les coordonnées INTERDITES partout (D1, D3) : code-lsp en coordonnées
// Maven, le moteur Forge en coordonnées. ecj-art (com.github.jjoblab.forge)
// est la SEULE exception — réservée à engine-java en CODE (D2, partie I-A)
// et aux assemblages server-* en BINAIRE d'exécution (ADR 0007, lot L4 :
// le serveur embarque le compagnon ECJ dans sa distribution, miroir du
// jarLanceur de code-lsp — le code des server-* ne référence JAMAIS les
// classes ECJ, seul le moteur les charge).
val groupesInterdits = listOf(
    "com.github.jjoblab.code-lsp",
    "com.github.jjoblab:code-lsp",
)
val coordonneesInterdites = listOf(
    // Le moteur Forge, en code (D3) — ecj-art est un BINAIRE, jamais une
    // dépendance de code du moteur.
    "jo.forge:engine",
)

// Les préfixes de PAQUETS interdits dans le bytecode produit (D1, D3).
val paquetsInterdits = listOf(
    "jo/forge/engine/",
    "jo/codeide/",
    "com/github/jjoblab/code_lsp/",
    "com/github/jjoblab/code-lsp/",
)

subprojects {
    apply(plugin = "org.jetbrains.kotlin.jvm")

    // Les accesseurs `kotlin { }` n'existent pas dans le script racine —
    // configurer l'extension par son type (les mêmes réglages que ceux
    // qu'un module écrirait lui-même).
    extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension>("kotlin") {
        // Java 17 uniquement (D8) : toolchain 17, bytecode 17.
        explicitApi()
        jvmToolchain(17)
        compilerOptions {
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }
    tasks.withType<JavaCompile>().configureEach {
        options.release.set(17)
    }

    // Toute tâche de test : JUnit 5 par défaut.
    dependencies {
        "testImplementation"("org.jetbrains.kotlin:kotlin-test")
    }
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }

    // Le jar porte le même nom que le module (lisibilité des scans).
    tasks.withType<Jar>().configureEach {
        archiveBaseName.set(project.name)
    }
}

// La vérification d'architecture : trois contrôles indépendants.
// 1. Les dépendances de PROJET de chaque module respectent la table.
// 2. Aucune coordonnée interdite (code-lsp, moteur Forge) n'apparaît.
// 3. Le bytecode des jars produits ne référence aucun paquet interdit,
//    et le graphe des modules ne contient aucun cycle.
tasks.register("checkArchitecture") {
    group = "verification"
    description = "Vérifie les règles de dépendance de l'ADR 0001 (configurations, coordonnées, bytecode, cycles)."
    dependsOn(subprojects.map { "${it.path}:jar" })
    doLast {
        val fautes = mutableListOf<String>()

        // Contrôles 1 et 2 : les configurations réelles de chaque module.
        val aretes = mutableMapOf<String, MutableSet<String>>()
        for (projet in subprojects) {
            val nom = projet.name
            val autorisees = autorisations[nom] ?: emptySet()
            if (nom !in autorisations) {
                fautes.add("$nom : module inconnu de la table ADR 0001")
            }
            val arete = aretes.getOrPut(nom) { mutableSetOf() }
            for (conf in projet.configurations) {
                if (conf.isCanBeResolved) {
                    conf.incoming.resolutionResult.allComponents.forEach { composant ->
                        val id = composant.id
                        if (id is ProjectComponentIdentifier) {
                            val cible = id.projectName
                            if (cible != nom) {
                                arete.add(cible)
                                if (cible !in autorisees) {
                                    fautes.add(
                                        "$nom : dépendance de projet $cible INTERDITE " +
                                            "(autorisées : " +
                                            (autorisees.sorted().joinToString(", ").ifEmpty { "aucune" }) + ")")
                                }
                            }
                        } else {
                            val gav = id.toString()
                            val groupe = composant.moduleVersion?.group ?: ""
                            if (groupesInterdits.any { gav.contains(it) || groupe.contains(it) }) {
                                fautes.add("$nom : coordonnée interdite $gav (code-lsp — D1)")
                            }
                            if (coordonneesInterdites.any { gav.startsWith(it) }) {
                                fautes.add("$nom : coordonnée interdite $gav (moteur Forge — D3)")
                            }
                            // ecj-art (D2) : la seule dépendance Forge entrante, en
                            // BINAIRE. engine-java en CODE (partie I-A) ; les
                            // assemblages server-* l'embarquent à l'exécution
                            // (ADR 0007) ; personne d'autre.
                            if (groupe == "com.github.jjoblab.forge" &&
                                nom != "engine-java" && !nom.startsWith("server-")) {
                                fautes.add("$nom : coordonnée Forge $gav réservée à engine-java (code) et aux server-* (binaire d'exécution — D2/ADR 0007)")
                            }
                        }
                    }
                }
            }
        }

        // Contrôle 3a : cycles (DFS sur le graphe des modules).
        val etat = mutableMapOf<String, Int>()
        fun cycle(noeud: String, chemin: List<String>) {
            when (etat[noeud]) {
                1 -> fautes.add("CYCLE : " + (chemin + noeud).joinToString(" -> "))
                2 -> return
                else -> {
                    etat[noeud] = 1
                    aretes[noeud]?.forEach { cycle(it, chemin + noeud) }
                    etat[noeud] = 2
                }
            }
        }
        aretes.keys.sorted().forEach { cycle(it, emptyList()) }

        // Contrôle 3b : le bytecode des jars produits ne cite aucun paquet
        // interdit — la garde la plus forte : elle attrape aussi le code
        // copié-collé, pas seulement les dépendances déclarées.
        for (projet in subprojects) {
            val jar = projet.tasks.withType(Jar::class).firstOrNull()
                ?: continue
            val fichier = jar.archiveFile.get().asFile
            if (!fichier.isFile) continue
            java.util.zip.ZipFile(fichier).use { zip ->
                zip.entries().asSequence()
                    .filter { it.name.endsWith(".class") }
                    .forEach { entree ->
                        paquetsInterdits.forEach { prefixe ->
                            if (entree.name.contains(prefixe)) {
                                fautes.add(
                                    "${projet.name} : le jar contient $entree " +
                                        "(paquet interdit $prefixe — D1/D3)")
                            }
                        }
                    }
            }
        }

        // Contrôle 3c (ADR 0004/0007, lot L4) : le CŒUR d'un moteur ne
        // référence JAMAIS lsp4j — seule sa couche adaptateur le peut (la
        // conversion vers le protocole est le travail de l'adaptateur, le
        // cœur consomme des types neutres). Le scan lit les octets du
        // .class : les références de pool de constantes y sont en clair.
        // Un module moteur est « à cœur » si son jar contient des classes
        // sous un paquet engine/<langage>/ : tout ce qui n'est pas son
        // paquet adapter/ est le cœur.
        for (projet in subprojects) {
            if (!projet.name.startsWith("engine-")) continue
            val jar = projet.tasks.withType(Jar::class).firstOrNull() ?: continue
            val fichier = jar.archiveFile.get().asFile
            if (!fichier.isFile) continue
            java.util.zip.ZipFile(fichier).use { zip ->
                zip.entries().asSequence()
                    .filter { it.name.endsWith(".class") }
                    .filter { entree -> entree.name.contains("/engine/") }
                    .filter { entree -> !entree.name.contains("/adapter/") }
                    .forEach { entree ->
                        // Les références du pool de constantes sont en
                        // UTF-8 modifié : les noms de paquets ASCII y sont
                        // en clair (décode 8 bits préservant les octets).
                        val octets = String(zip.getInputStream(entree).readBytes(), Charsets.ISO_8859_1)
                        if ("org/eclipse/lsp4j" in octets) {
                            fautes.add(
                                "${projet.name} : $entree référence lsp4j — " +
                                    "le CŒUR d'un moteur ne voit jamais le protocole " +
                                    "(ADR 0004) ; la conversion vit dans adapter/ (ADR 0007)")
                        }
                    }
            }
        }

        if (fautes.isNotEmpty()) {
            throw GradleException(
                "checkArchitecture : ${fautes.size} écart(s) à l'ADR 0001 :\n  - " +
                    fautes.joinToString("\n  - "))
        }
        println("checkArchitecture : les ${subprojects.size} modules respectent l'ADR 0001 " +
            "(${autorisations.values.sumOf { it.size }} dépendances autorisées, " +
            "${paquetsInterdits.size} préfixes et ${coordonneesInterdites.size + groupesInterdits.size} " +
            "coordonnées interdits vérifiés, aucun cycle).")
    }
}

// La CI passe par « check » : les tests de chaque module.
tasks.register("tousLesTests") {
    group = "verification"
    description = "Tous les tests de tous les modules."
    dependsOn(subprojects.map { "${it.path}:test" })
}
