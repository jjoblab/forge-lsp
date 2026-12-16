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

// ---------------------------------------------------------------------------
// LA PUBLICATION MAVEN (lot L13, ADR 0013) : les artefacts de L'HÔTE UNIQUE.
// ---------------------------------------------------------------------------
// joide (l'IDE Android, seul consommateur) n'embarque pas les distributions
// assemblées : il appelle la fabrique dans son processus — il lui faut les
// BIBLIOTHÈQUES. Neuf modules publiés (groupe jo.forge.lsp) :
//
//   workspace-model, provider-api, provider-static, provider-file,
//   lsp-core, server-common, engine-java, engine-kotlin, engine-xml
//
// EXCLUS (ADR 0013) : les server-* (assemblages de DISTRIBUTIONS, pas des
// bibliothèques), engine-kotlin-k2 (55 Mo de compilateur — l'hôte qui veut
// l'étage 2 le provisionne), provider-gradle (script d'init, bureau
// uniquement), testing (harnais de test).
//
// Sortie : build/maven-staging — tools/publier-maven.sh la reprend pour la
// branche maven (dépôt servi en lecture anonyme, le précédent du dépôt
// frère forge). ecj-art reste compileOnly dans engine-java : l'hôte
// l'ajoute LUI-MÊME (le miroir du compagnon de code-lsp). La configuration
// vit DANS le bloc subprojects ci-dessous — après l'application de Kotlin,
// le composant java existe.
val modulesPublies = setOf(
    "workspace-model",
    "provider-api",
    "provider-static",
    "provider-file",
    "lsp-core",
    "server-common",
    "engine-java",
    "engine-kotlin",
    "engine-xml",
)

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
    // provider-file/static : arêtes TRANSITIVES de server-common (la
    // découverte embarque les deux fournisseurs) — la garde voit le graphe
    // RÉSOLU, la table le décrit tel quel (ADR 0010).
    "server-java" to setOf("server-common", "engine-java", "provider-api", "provider-file", "provider-static", "lsp-core", "workspace-model", "testing"),
    // ADR 0011 (lot L9) : server-kotlin et server-all assemblent l'étage 2
    // (engine-kotlin-k2) au-dessus de l'étage 1 — le lien est porté par
    // l'ASSEMBLEUR, jamais par le moteur (l'étage 2 reçoit l'étage 1 par
    // construction, AUCUNE arête engine-kotlin ↔ engine-kotlin-k2).
    "server-kotlin" to setOf("server-common", "engine-kotlin", "engine-kotlin-k2", "provider-api", "provider-file", "provider-static", "lsp-core", "workspace-model", "testing"),
    "server-xml" to setOf("server-common", "engine-xml", "provider-api", "provider-file", "provider-static", "lsp-core", "workspace-model", "testing"),
    "server-all" to setOf(
        "server-common",
        "engine-java", "engine-kotlin", "engine-kotlin-k2", "engine-xml",
        "provider-api", "provider-file", "provider-static",
        "lsp-core", "workspace-model", "testing"),
    "testing" to setOf("lsp-core", "workspace-model"),
)

// Les coordonnées INTERDITES partout (D1, D3) : code-lsp en coordonnées
// Maven, le moteur Forge en coordonnées. ecj-art (jo.forge)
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

// La version du dépôt (lot L8) : les distributions l'emportent dans
// leurs manifestes (Implementation-Version) et leurs noms d'archive —
// la même source de vérité que les descripteurs de pack des moteurs.
// 0.6.0 — LE RETOUR DU TERRAIN DES QUATRE ÉCARTS (chantiers P, Q et
// R du plan de parité Kotlin) : le PARAMÈTRE ACTIF suit le NOM de
// l'argument (le terrain : « le popup signature doit savoir exactement
// où je suis même si l'ordre n'est pas celui attendu — le caret sur
// color, le popup pensait que j'étais dans modifier » — le nom de
// l'argument au caret tranche, la prochaine place sert le caret entre
// deux arguments, le repli ordinal demeure), le FQN DU PROPRIÉTAIRE
// sous le nom des membres (le terrain : « En tapant "Arrangement."
// End, Start… devrait aussi afficher le fqn » — le maillon déclarant
// de la chaîne porte la rangée à deux lignes, DEVISE en points (le $
// binaire ne s'affiche jamais), la FEUILLE du binaire en badge de
// type (Horizontal, jamais Arrangement$Horizontal) ; la face de
// l'affichage seule, JAMAIS une commande d'import), LA FORME DE
// FONCTION des appelables de premier niveau (le terrain : « J'ai tapé
// Row il devrait afficher les fonctions comme dans [la référence] » —
// les paramètres nommés décodés de @Metadata puis le type de retour :
// (times: Int, action: Function1<Int, Unit>): Unit sous repeat), la
// CHAÎNE D'AUTO-IMPORT éprouvée au banc d'adaptateur (le resolve rend
// l'édition après la directive de package, le garde anti-doublon rend
// null quand l'import y figure déjà, la fraîcheur suit le didChange —
// le serveur est hors de cause dans la boucle du terrain : la cause
// vivait côté client, la feuille 168 du dépôt frère Pigma).
// 0.5.0 — la COHÉRENCE DES DEUX POPUPS côté serveur (chantiers M et
// N du plan de parité Kotlin) : les ARGUMENTS NOMMÉS du CLASSPATH
// (le terrain : « Text(text = "Title", mo… » propose « modifier = »
// en PREMIER, le type du paramètre à droite — les surcharges de
// bibliothèque décodées de @Metadata portent leurs paramètres nommés
// comme celles du projet), L'AUTO-IMPORT des appelables de premier
// niveau (le FQCN voyage avec la proposition — choisir « Text »
// ajoute l'import), les HOMONYMES du classpath (chaque paquet porte
// sa proposition — le Modifier d'androidx à côté de celui de
// java.lang.reflect), la SIGNATURE ACTIVE qui ÉCOUTE les noms écrits
// (la surcharge qui porte tous les noms l'emporte, le littéral de
// chaîne tranche les types — text = "Title" ne remplit pas un
// text: AnnotatedString —, la plus complète gagne : la facture
// Compose), les PLAGES DE PARAMÈTRES au protocole (labelOffsetSupport
// : les décalages [start, end] de chaque paramètre — le client
// surligne l'actif sans re-découper la ligne), l'APPEL OUVERT robuste
// (une passe avant à pile de cadres : les chaînes, caractères et
// commentaires ne comptent plus, l'appel niché gagne, les virgules
// des lambdas ne décalent pas), la PORTÉE PAR DÉFAUT EXACTE
// (kotlin.system n'est plus « par défaut » à tort — exitProcess se
// dit hors portée, le sortText du client le classe).
// 0.4.0 — le GOTO RICHE et la COMPLÉTION du prompt éditeur : le
// CONTRAT EXPÉRIMENTAL textDocument/superDefinition (la méthode de
// base d'une redéfinition, sinon le supertype direct) et
// textDocument/decompiledSource (l'onglet lecture seule de la classe
// jar), la RANGÉE RICHE labelDetails (description = le FQN sous le
// nom, detail = la forme à droite), le sortText de PORTÉE, les
// CARACTÈRES DE VALIDATION par nature.
// 0.3.0 — le terrain de retour de JoIDE, jours un et deux (L44,
// L45) : la SIGNATURE de l'appel OUVERT au caret (niveau 4 — le
// miroir des variantes réparées Java : « Scaffold( sans signature »),
// les DÉCLENCHEURS fusionnés en UNION dédupliquée (le « ( » du
// moteur Kotlin ne se perdait plus à la fusion des capabilities),
// la COMPLÉTION SANS LA CASSE (20 filtres de collecte en
// startsWith insensible — « scaf » trouve Scaffold), la DÉFINITION
// DES TYPES DU CLASSPATH (la façade du jar porteur — « ComponentActivity
// ne répondait RIEN », l'import écrit porte son fqcn exact).
// 0.2.1 — ecj-art sert sous jo.forge (la fin de l'ère JitPack
// com.github.*) : le binaire Forge (3.40.0-1) est recopié TEL QUEL de
// sa branche maven dans la NÔTRE — l'hôte unique résout moteur ET
// compagnon au même endroit (code-lsp n'est plus maintenue).
// 0.2.0 — la parité Android Studio : les TROIS plans exécutés
// (Kotlin A-H Lots L14-L31, Java A-H Lots L32-L39, XML A-I Lots
// L32-L41) : le rangement à onze peseurs (poids d'appelable, distance
// récepteur, en-portée, popularité Android), le catalogue étendu de
// diagnostics, le parsing incrémental par fenêtre, les diagnostics
// PAR DÉCLARATION, smart casts/Compose/infixe/TYPE_REFERENCE/live
// templates, la complétion des sous-classes à new, le lint
// MissingPermission avec les correctifs @RequiresApi/SDK_INT sur
// l'ARGUMENT STRUCTURÉ, quickfix.changeType, les membres de tableau
// et les VRAIS noms de paramètres des binaires (sources attachées) ;
// côté XML : la garde data-binding, la validité des attributs, le
// formatage Android Studio, la complétion du manifeste, les indices
// inlay, la navigation AAR, les jetons sémantiques, les plis de
// commentaires.
// 0.1.5 — le JDK du modèle nourrit le moteur Java et l'oracle K2
// (rapport d'appareil du 2026-12-11 : « les LSP ne sont pas nourris —
// java.io/java.lang n'ont aucune suggestion sous Forge ») :
// EngineKotlin nourrit les RACINES DÉCLARÉES des source sets (la
// racine RÉPERTOIRE DU MODULE échouait srcMainOf — R, BuildConfig et
// les ViewBinding synthétiques restaient VIDE, « binding. » ne
// complétait jamais) ; CompilationEnvironment.remplacerJdkHome +
// EngineJava consomment modele.jdk.home (la plateforme java.* du JDK
// du terminal + lib/src.zip des sources, un hôte ART n'a pas de jrt) ;
// OracleK2 résout bin/java par forge.lsp.java.home puis JAVA_HOME
// (le java.home d'ART est un apex SANS bin/java — « lancement
// impossible » à chaque consultation) ; ServerOptions gagne
// --java-home.
// 0.1.4 — la garde du registre vide (rapport du terrain du
// 2026-12-11) : LspServerFactory instancie ELLE-MÊME les moteurs
// des fabriques quand la liste `engines` est vide — un hôte qui ne
// passait que `engineFactories` montait un serveur VIVANT mais VIDE
// (poignée de main répondue, didOpen sans moteur, toute requête
// null : « l'éditeur n'affiche aucun signe qu'il reçoit les
// émissions des serveurs »).
// 0.1.3 — le colis manquant et la progression (L16) : le kind
// quickfix.dependency (Java : ModCommande.Dependance au data « fqcn » ;
// Kotlin : le plan DEPENDENCY de l'import introuvable), la passe
// d'indexation Kotlin et XML se signale ($/progress, miroir du
// préchauffage Java).
// 0.1.2 — le pont in-process Pigma (L15) : LanguageClientAware sur le
// serveur, l'aller-retour des correctifs (code Either, arguments dans
// data, plages du document courant), la fiche editeurs/pigma.md.
allprojects {
    version = "0.6.0"
}

// L'OUTIL de dexage du pack ART (lot L8, ADR 0010) : d8 embarqué dans
// r8, chez Google (dépôt filtré dans settings.gradle.kts), version
// épinglée — la famille 8.6 mesurée par l'ADR 0004. Résolu paresseusement
// (la tâche packsArt seule le consomme : un build sans pack ne le télécharge pas).
configurations {
    create("d8Tool") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }
}
dependencies {
    "d8Tool"("com.android.tools:r8:8.6.27")
}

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

    // Le jar porte le même nom que le module (lisibilité des scans) et sa
    // version dans le manifeste (Implementation-Version) — le lanceur
    // (server-common, L8) y lit la version affichée par --version, quel que
    // soit le jar de lib/ qui charge la classe.
    tasks.withType<Jar>().configureEach {
        archiveBaseName.set(project.name)
        manifest {
            attributes(
                "Implementation-Title" to project.name,
                "Implementation-Version" to project.version.toString(),
            )
        }
    }

    // LA PUBLICATION (lot L13, ADR 0013) — APRÈS l'application de Kotlin :
    // le composant java existe. Réservée aux neuf modules de l'hôte unique.
    if (name in modulesPublies) {
        apply(plugin = "maven-publish")
        group = "jo.forge.lsp"
        extensions.configure<PublishingExtension>("publishing") {
            publications {
                create<MavenPublication>("hote") {
                    from(components["java"])
                    // Le même nom que le module (build/maven-staging/jo/forge/lsp/<module>/…).
                    artifactId = project.name
                }
            }
            repositories {
                maven {
                    name = "staging"
                    url = uri(rootProject.layout.buildDirectory.dir("maven-staging"))
                }
            }
        }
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
                            val artefact = composant.moduleVersion?.name ?: ""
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
                            if (groupe == "jo.forge" && artefact == "ecj-art" &&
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

// LE PACK ART (lot L8, ADR 0010) : les quatre distributions serveurs,
// dexées par d8 (--release --min-api 26, la combinaison mesurée par
// l'ADR 0004 : « classes.dex 694 744 o, aucune erreur ») et archivées
// en <serveur>-art-<version>.zip — ce que charge un hôte Android
// (CodeIDE embarque le serveur pour son éditeur embarqué).
//
// L'outil d8 vient de r8 (Google, version épinglée — résolution
// paresseuse : un build sans pack ne le télécharge pas). android.jar
// sert de --lib QUAND le SDK local existe (désucrage mieux informé) ;
// sans SDK, min-api 26 s'est mesuré SANS erreur ni avertissement.
tasks.register("packsArt") {
    group = "distribution"
    description = "Dexe les distributions serveurs pour ART (d8 --release --min-api 26) et les archive en *-art-<version>.zip."
    val serveurs = listOf(
        "server-java" to "forge-lsp-java",
        "server-kotlin" to "forge-lsp-kotlin",
        "server-xml" to "forge-lsp-xml",
        "server-all" to "forge-lsp",
    )
    serveurs.forEach { (module, _) -> dependsOn(":$module:preparerDistribution") }
    doLast {
        val r8 = configurations.getByName("d8Tool").resolve()
            .firstOrNull { it.isFile }
            ?: throw GradleException("packsArt : l'outil d8 (com.android.tools:r8) est introuvable — dépôt Google mal configuré ?")
        val androidJar = listOf("ANDROID_HOME", "ANDROID_SDK_ROOT")
            .mapNotNull { System.getenv(it) }
            .mapNotNull { home ->
                val plateformes = java.nio.file.Path.of(home).resolve("platforms")
                if (!java.nio.file.Files.isDirectory(plateformes)) return@mapNotNull null
                java.nio.file.Files.list(plateformes).use { flux ->
                    flux.filter { java.nio.file.Files.isRegularFile(it.resolve("android.jar")) }
                        .sorted(compareByDescending { it.fileName.toString() })
                        .map { it.resolve("android.jar").toFile() }
                        .findFirst().orElse(null)
                }
            }
            .firstOrNull()
        val sortie = layout.buildDirectory.dir("distributions").get().asFile
        sortie.mkdirs()
        for ((module, nom) in serveurs) {
            val distribution = project(module).layout.buildDirectory
                .dir("distribution/$nom").get().asFile
            // ADR 0011 (lot L9) : le compilateur de l'étage 2 (55 Mo à
            // dexer) est EXCLU du pack ART — l'hôte Android le provisionne
            // séparément (docs/limites.md) ; le serveur dexé dégrade
            // honnêtement sans lui (l'ancre ne le trouve pas).
            val jars = distribution.resolve("lib")
                .listFiles { f: File -> f.name.endsWith(".jar") }
                .orEmpty()
                .filterNot { it.name.startsWith("kotlin-compiler-embeddable") }
            check(jars.isNotEmpty()) { "packsArt : aucun jar dans ${distribution.resolve("lib")}" }
            val dexes = project(module).layout.buildDirectory.dir("art").get().asFile.apply { mkdirs() }
            dexes.listFiles()?.forEach { it.delete() }
            val commande = mutableListOf(
                System.getProperty("java.home") + "/bin/java", "-cp", r8.absolutePath,
                "com.android.tools.r8.D8", "--release", "--min-api", "26",
            )
            androidJar?.let { commande.addAll(listOf("--lib", it.absolutePath)) }
            commande.addAll(listOf("--output", dexes.absolutePath))
            commande.addAll(jars.map { it.absolutePath })
            val processus = ProcessBuilder(commande).redirectErrorStream(true).start()
            val journal = processus.inputStream.bufferedReader().readText()
            val code = processus.waitFor()
            check(code == 0) { "packsArt : d8 a échoué pour $nom (code $code) :\n$journal" }
            val fichiersDex = dexes.listFiles { f: File -> f.name.endsWith(".dex") }.orEmpty()
            check(fichiersDex.isNotEmpty() && fichiersDex.all { it.length() > 0 }) {
                "packsArt : $nom dexé sans classes.dex exploitable"
            }
            val archive = java.util.zip.ZipOutputStream(
                sortie.resolve("$nom-art-${project.version}.zip").outputStream()
            )
            fun entrer(nomEntree: String, fichier: File) {
                archive.putNextEntry(java.util.zip.ZipEntry(nomEntree))
                fichier.inputStream().use { it.copyTo(archive) }
                archive.closeEntry()
            }
            fichiersDex.sortedBy { it.name }.forEach { entrer(it.name, it) }
            entrer("LISEZMOI-ART.md", ecrireLisezMoiArt(nom, fichiersDex.map { it.name }))
            entrer("LICENSE", rootProject.file("LICENSE"))
            entrer("NOTICE", rootProject.file("NOTICE"))
            archive.close()
            println(
                "packsArt : $nom-art-${project.version}.zip — " +
                    "${fichiersDex.size} dex, ${fichiersDex.sumOf { it.length() }} octets" +
                    (androidJar?.let { " (désucrage informé par ${it.name})" } ?: " (sans SDK local, miroir ADR 0004)")
            )
        }
    }
}

/** Le LISEZMOI du pack ART (généré : le nom du serveur et les dex vont dedans). */
fun ecrireLisezMoiArt(nom: String, dexes: List<String>): File {
    val fichier = layout.buildDirectory.file("tmp/lisezmoi-$nom.md").get().asFile
    fichier.parentFile.mkdirs()
    val version = project.version.toString()
    fichier.writeText(
        """
        # Pack ART — $nom $version

        Le serveur $nom dexé pour Android Runtime (ART, min-api 26) :
        ${dexes.joinToString(", ") { "`$it`" }}. L'hôte Android (CodeIDE)
        charge ces dex sur son classloader et démarre le serveur par sa
        classe principale — le protocole LSP circule sur les flux que
        l'hôte fournit (ADR 0010). Dexage : d8 (r8 8.6.27, Google,
        Apache-2.0), --release --min-api 26 — la combinaison mesurée par
        l'ADR 0004 du dépôt.

        Licences : Apache-2.0 (forge-lsp et dépendances), EPL-2.0 pour
        ECJ (server-java : ecj-art) — voir LICENSE et NOTICE de l'archive.
        """.trimIndent()
    )
    return fichier
}
