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

    /** Le JAVA_HOME à transmettre au sous-processus : l'environnement, sinon la JVM du test. */
    fun javaHome(): String {
        val deLenvironnement = System.getenv("JAVA_HOME")
        if (!deLenvironnement.isNullOrBlank()) return deLenvironnement
        return System.getProperty("java.home")
    }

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

    /** Le résultat d'une exécution Gradle : code de sortie, sortie console. */
    class ResultatGradle(val code: Int, val sortie: String) {
        fun reussit(message: String = ""): Boolean = code == 0
    }

    /**
     * Exécute `gradlew -p <fixture> --init-script <script> forgeLspModel`.
     * [options] s'ajoute en fin de ligne de commande (--offline, --configuration-cache…).
     */
    fun executer(cheminScript: Path, fixture: Path, vararg options: String, tache: String = "forgeLspModel"): ResultatGradle {
        val racine = racineDuDepot()
        val commande = mutableListOf(
            racine.resolve("gradlew").toString(),
            "-p", fixture.toString(),
            "--init-script", cheminScript.toString(),
            tache,
            "--console=plain",
            "--no-daemon",
        )
        commande.addAll(options)
        val processus = ProcessBuilder(commande)
            .redirectErrorStream(true)
            .start()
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
