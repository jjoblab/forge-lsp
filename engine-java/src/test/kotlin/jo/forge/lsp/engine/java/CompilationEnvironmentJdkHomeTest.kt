// engine-java — forge-lsp (v0.1.5). Le home JDK du MODÈLE : le rapport
// d'appareil du 2026-12-11 (« java.io/java.lang n'ont aucune suggestion ») —
// un hôte embarqué (JoIDE) tourne sur ART, son runtime n'a NI jrt lisible
// NI `bin/java` ; le JDK du terminal porte `lib/modules` (la plateforme
// java.* complète) et `lib/src.zip` (les sources attachées du survol).
package jo.forge.lsp.engine.java

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.io.TempDir

/**
 * La garde de [CompilationEnvironment.remplacerJdkHome] : un home COMPLET
 * (`bin/java` + `lib/modules`) remplace, un home INCOMPLET est IGNORÉ
 * (le régime android.jar d'avant tient la plateforme, v1.1.4), un home
 * ÉGAL est un no-op chaud.
 */
class CompilationEnvironmentJdkHomeTest {

    @TempDir
    lateinit var root: Path

    /** Un home JDK complet de carton (les DEUX fichiers que la garde exige). */
    private fun jdkCarton(nom: String): Path {
        val maison = root.resolve(nom)
        Files.createDirectories(maison.resolve("bin"))
        Files.createDirectories(maison.resolve("lib"))
        Files.writeString(maison.resolve("bin").resolve(javaExecutable()), "#!/bin/sh\n")
        Files.writeString(maison.resolve("lib").resolve("modules"), "jrt-carton")
        return maison
    }

    @Test
    fun `un home complet remplace celui du constructeur`() {
        val environnement = CompilationEnvironment()
        assertNull(environnement.jdkHomeCourant, "le constructeur par défaut vit au runtime courant")
        val maison = jdkCarton("jdk-17")
        environnement.remplacerJdkHome(maison)
        assertEquals(maison, environnement.jdkHomeCourant, "le home du modèle est posé")
    }

    @Test
    fun `un home sans lib modules est ignore`() {
        val environnement = CompilationEnvironment()
        val incomplet = root.resolve("jdk-incomplet")
        Files.createDirectories(incomplet.resolve("bin"))
        Files.writeString(incomplet.resolve("bin").resolve(javaExecutable()), "#!/bin/sh\n")
        environnement.remplacerJdkHome(incomplet)
        assertNull(
            environnement.jdkHomeCourant,
            "un home sans lib/modules n'est PAS un jrt — le régime d'avant reste",
        )
    }

    @Test
    fun `un home absent du disque est ignore`() {
        val environnement = CompilationEnvironment()
        environnement.remplacerJdkHome(root.resolve("jdk-fantome"))
        assertNull(environnement.jdkHomeCourant, "un home fantôme ne remplace rien")
    }

    @Test
    fun `le retour au runtime courant reste possible`() {
        val environnement = CompilationEnvironment(jdkHomeCartonDuConstructeur())
        environnement.remplacerJdkHome(null)
        assertNull(environnement.jdkHomeCourant, "null = le runtime courant (l'hôte s'excuse)")
    }

    private fun jdkHomeCartonDuConstructeur(): Path = jdkCarton("jdk-constructeur")

    /** Le nom de l'exécutable sur CE hôte. */
    private fun javaExecutable(): String =
        if (System.getProperty("os.name", "").lowercase().contains("windows")) "java.exe" else "java"
}
