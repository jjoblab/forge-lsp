package jo.forge.lsp.model

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Les six échantillons golden : valides, réécrits à l'identique octet par
 * octet (forme canonique = point fixe de lecture/écriture), et l'écriture
 * est déterministe (deux écritures, mêmes octets).
 *
 * Régénération (motif forge des golden files) :
 * `./gradlew :workspace-model:test --tests '*Echantillons*' -DforgeLsp.golden.regenerate=true`
 */
class EchantillonsGoldenTest {

    companion object {
        private val REGENERER = System.getProperty("forgeLsp.golden.regenerate") == "true"
        private val DOSSIER: Path = Path.of("src/test/resources/echantillons")
    }

    @Test
    fun `les six échantillons sont valides et canoniques`() {
        assertEquals(6, Echantillons.tous().size, "le contrat exige six échantillons golden")
        for ((nom, modele) in Echantillons.tous()) {
            val fichier = DOSSIER.resolve(nom)
            if (REGENERER) {
                Files.createDirectories(DOSSIER)
                Files.writeString(fichier, ModelWriter.write(modele))
                println("régénéré : ${fichier.absolutePathString()}")
                continue
            }
            assertTrue(Files.exists(fichier), "l'échantillon $nom devrait exister (régénérer avec -DforgeLsp.golden.regenerate=true)")
            val texte = fichier.readText()
            val resultat = ModelReader.read(texte)
            assertTrue(resultat.isValid, "$nom devrait être valide, problèmes : ${resultat.problems}")
            assertEquals(0, resultat.errors.size, "$nom : aucune erreur attendue")

            // Point fixe : réécrire ce qu'on a lu rend les MÊMES octets.
            val reecrit = ModelWriter.write(resultat.model!!)
            assertEquals(texte, reecrit, "$nom : la réécriture canonique devrait être identique à l'original")

            // Déterminisme : une seconde écriture ne change rien.
            assertEquals(reecrit, ModelWriter.write(resultat.model))
        }
    }

    @Test
    fun `l'échantillon application android couvre Compose KSP ViewBinding et plugins`() {
        val fichier = DOSSIER.resolve("application-android.json")
        if (REGENERER) return
        val modele = ModelReader.read(fichier.readText()).model!!
        val app = modele.module(":app")!!
        assertTrue(app.compilerPlugins.any { it.id == "compose" }, "plugin compose attendu")
        assertTrue(app.sourceSets.any { ss -> ss.generatedRoots.any { it.origin == "ksp" } }, "racine ksp attendue")
        assertTrue(app.sourceSets.any { ss -> ss.generatedRoots.any { it.origin == "viewbinding" } }, "racine viewbinding attendue")
        assertTrue(app.dependencies!!.kspProcessors.isNotEmpty(), "processeur KSP attendu")
        assertTrue(app.android!!.buildFeatures!!.compose == true, "compose activé attendu")
        assertTrue(modele.diagnostics.isNotEmpty(), "un diagnostic du générateur est attendu")
    }

    @Test
    fun `l'échantillon multi modules contient un module imbriqué`() {
        val fichier = DOSSIER.resolve("multi-modules-imbriques.json")
        if (REGENERER) return
        val modele = ModelReader.read(fichier.readText()).model!!
        assertEquals(listOf(":a", ":a:b", ":app"), modele.modules.map { it.id }, "modules triés par id")
        assertEquals(listOf(":a"), modele.module(":a:b")!!.dependencies!!.modules.map { it.module })
    }

    @Test
    fun `le tri des modules est déterministe même si la construction ne l'est pas`() {
        // On reconstruit le multi-modules dans l'ordre INVERSE : l'écriture
        // doit être identique à celle de l'échantillon trié.
        val original = Echantillons.multiModulesImbriques()
        val melange = original.copy(modules = original.modules.reversed())
        assertEquals(ModelWriter.write(original), ModelWriter.write(melange))
    }
}
