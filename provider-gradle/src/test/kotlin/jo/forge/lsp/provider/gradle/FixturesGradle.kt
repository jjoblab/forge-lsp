package jo.forge.lsp.provider.gradle

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

/**
 * Le harnais des fixtures Gradle (lot L7) : chaque test exécute une VRAIE
 * build Gradle en sous-processus — le wrapper du dépôt, le script
 * d'initialisation extrait depuis `src/main/resources`, la tâche
 * `forgeLspModel` — puis relit `.forge/workspace.json`.
 */
internal object FixturesGradle {

    /** Le JDK du bac à sable (convention des tests L7), s'il est présent. */
    private val JDK_OUTILS: Path = Path.of("/home/z/my-project/tools/jdk-17.0.21.1+2")

    /** Le SDK Android du bac à sable, avec la plateforme de compilation 34. */
    private val SDK_OUTILS: Path = Path.of("/home/z/my-project/tools/android-sdk")

    /** La racine du dépôt, retrouvée en remontant depuis le répertoire de travail du test. */
    fun racineDuDepot(): Path {
        var dir = Path.of(System.getProperty("user.dir")).toAbsolutePath()
        while (dir != null) {
            if (Files.isRegularFile(dir.resolve("settings.gradle.kts")) &&
                Files.isRegularFile(dir.resolve("gradlew"))
            ) {
                return dir
            }
            dir = dir.parent
        }
        error("racine du dépôt introuvable depuis ${System.getProperty("user.dir")}")
    }

    /** Extrait le script d'initialisation depuis les ressources du module. */
    fun extraireScript(cible: Path): Path {
        FixturesGradle::class.java.getResourceAsStream("/forge-lsp/forge-lsp-model.init.gradle").use { flux ->
            requireNotNull(flux) { "ressource /forge-lsp/forge-lsp-model.init.gradle absente du classpath" }
            Files.copy(flux, cible, StandardCopyOption.REPLACE_EXISTING)
        }
        return cible
    }

    /**
     * Le JAVA_HOME transmis au sous-processus : le JDK du bac à sable d'abord
     * (Java 17, la version du dépôt), sinon l'environnement, sinon la JVM du
     * test.
     */
    fun javaHome(): String {
        if (Files.isDirectory(JDK_OUTILS)) return JDK_OUTILS.toAbsolutePath().toString()
        val deLenvironnement = System.getenv("JAVA_HOME")
        if (!deLenvironnement.isNullOrBlank()) return deLenvironnement
        return System.getProperty("java.home")
    }

    /**
     * Le ANDROID_HOME transmis au sous-processus Android : le SDK du bac à
     * sable (avec platforms/android-34) s'il est là, sinon l'environnement —
     * null si aucun.
     */
    fun androidHome(): String? {
        if (Files.isRegularFile(SDK_OUTILS.resolve("platforms/android-34/android.jar"))) {
            return SDK_OUTILS.toAbsolutePath().toString()
        }
        return System.getenv("ANDROID_HOME")?.takeIf { it.isNotBlank() }
    }

    /** Le SDK Android avec la plateforme 34 est-il disponible (sinon : test sauté) ? */
    fun sdkAndroidPresent(): Boolean = androidHome() != null

    /** La version majeure du JDK qui exécutera les fixtures (fichier `release`). */
    fun versionMajeureDuJdk(): Int {
        val fiche = Path.of(javaHome()).resolve("release")
        require(Files.isRegularFile(fiche)) { "fichier release introuvable : $fiche" }
        val ligne = Files.readAllLines(fiche).first { it.startsWith("JAVA_VERSION=") }
        val version = ligne.substringAfter('=').trim().trim('"')
        return version.split('.').first().toInt()
    }

    /** La version du wrapper Gradle du dépôt (celle qui exécute les fixtures). */
    fun versionGradle(): String {
        val lignes = Files.readAllLines(racineDuDepot().resolve("gradle/wrapper/gradle-wrapper.properties"))
        val distribution = lignes.first { it.startsWith("distributionUrl=") }
        val nom = distribution.substringAfterLast('/')
        return nom.removePrefix("gradle-").substringBefore("-")
    }

    /**
     * Le chemin d'un artefact dans le cache local de Gradle (modules-2) —
     * c'est de là que le script lit les jars du classpath ; le test golden en
     * a besoin pour prédire les chemins SANS lire le modèle.
     */
    fun artefactDuCache(groupe: String, module: String, version: String, fichier: String): Path {
        val maison: Path = System.getenv("GRADLE_USER_HOME")?.takeIf { it.isNotBlank() }
            ?.let { Path.of(it) }
            ?: Path.of(System.getProperty("user.home"), ".gradle")
        val base = maison.resolve("caches/modules-2/files-2.1/$groupe/$module/$version")
        val trouves = Files.walk(base).use { flux ->
            flux.filter { Files.isRegularFile(it) && it.fileName.toString() == fichier }.toList()
        }
        return trouves.singleOrNull()
            ?: error("artefact $fichier introuvable ou ambigu dans $base (${trouves.size} correspondances)")
    }

    /** Le résultat d'une exécution Gradle : code de sortie, sortie console (stdout + stderr). */
    class ResultatGradle(val code: Int, val sortie: String) {
        fun reussit(): Boolean = code == 0
    }

    /**
     * Exécute `gradlew -p <fixture> --init-script <script> forgeLspModel`.
     * [options] s'ajoute en fin de ligne de commande (--offline, --configuration-cache…)
     * et [envSupplementaire] s'ajoute à l'environnement (ANDROID_HOME…).
     * JAVA_HOME est TOUJOURS transmis (le JDK du bac à sable).
     */
    fun executer(
        cheminScript: Path,
        fixture: Path,
        vararg options: String,
        tache: String = "forgeLspModel",
        envSupplementaire: Map<String, String> = emptyMap(),
    ): ResultatGradle {
        val racine = racineDuDepot()
        val commande = mutableListOf(
            racine.resolve("gradlew").toString(),
            "-p", fixture.toAbsolutePath().normalize().toString(),
            "--init-script", cheminScript.toAbsolutePath().toString(),
            tache,
            "--console=plain",
            "--no-daemon",
        )
        commande.addAll(options)
        val constructeur = ProcessBuilder(commande)
            .redirectErrorStream(true)
        // L'environnement se pose sur le CONSTRUCTEUR (avant start()) :
        // Process n'expose pas environment().
        constructeur.environment()["JAVA_HOME"] = javaHome()
        envSupplementaire.forEach { (cle, valeur) -> constructeur.environment()[cle] = valeur }
        val processus = constructeur.start()
        val sortie = StringBuilder()
        val lecteur = Thread {
            processus.inputStream.bufferedReader().forEachLine { ligne ->
                sortie.appendLine(ligne)
            }
        }
        lecteur.isDaemon = true
        lecteur.start()
        val termine = processus.waitFor(10, TimeUnit.MINUTES)
        if (!termine) {
            processus.destroyForcibly()
            error("la build Gradle n'a pas rendu la main en 10 minutes :\n$commande\n${sortie}")
        }
        lecteur.join(5000)
        return ResultatGradle(processus.exitValue(), sortie.toString())
    }

    /** Crée un dossier de fixture temporaire (nettoyage à la charge de l'appelant). */
    fun nouvelleFixture(nom: String): Path = Files.createTempDirectory("forge-lsp-fixture-$nom")

    /** Le chemin du modèle écrit par la tâche. */
    fun cheminDuModele(fixture: Path): Path =
        fixture.toAbsolutePath().normalize().resolve(".forge/workspace.json")
}
