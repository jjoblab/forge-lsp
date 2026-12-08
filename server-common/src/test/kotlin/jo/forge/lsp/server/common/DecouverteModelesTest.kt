package jo.forge.lsp.server.common

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.assertEquals

/**
 * La chaîne de découverte des fournisseurs (lot L8, §6) : le fichier
 * Forge PRIME sur le fichier à la main, qui prime sur les conventions —
 * et un répertoire sans code rend le mode vide HONNÊTE (jamais un
 * modèle inventé).
 */
class DecouverteModelesTest {

    /** Un répertoire temporaire par test. */
    private val racine: Path = Files.createTempDirectory("decouverte-l8")

    @Test
    fun `le fichier forge workspace-json prime sur tout`() {
        Files.createDirectories(racine.resolve(".forge"))
        Files.writeString(racine.resolve(".forge/workspace.json"), MODELE_MINIMAL)
        Files.writeString(racine.resolve(".forge-lsp.json"), MODELE_MINIMAL)
        Files.createDirectories(racine.resolve("src/main/java"))

        val trouve = DecouverteModeles.decouvrir(racine)
        val fournisseur = assertIs<DecouverteModeles.Decouverte.Fournisseur>(trouve)
        assertEquals("file", fournisseur.fournisseur.id, "le fournisseur « file » gagne (priorité 100)")
        assertTrue(fournisseur.modele.file.toString().endsWith(".forge/workspace.json"))
    }

    @Test
    fun `le fichier a la main sert sans fichier forge`() {
        Files.writeString(racine.resolve(".forge-lsp.json"), MODELE_MINIMAL)

        val trouve = DecouverteModeles.decouvrir(racine)
        val fournisseur = assertIs<DecouverteModeles.Decouverte.Fournisseur>(trouve)
        assertEquals("static", fournisseur.fournisseur.id, "sans .forge/, le fournisseur « static » prend le relais")
    }

    @Test
    fun `sans fichier les conventions reconnaissent le code`() {
        Files.createDirectories(racine.resolve("src/main/java"))

        val trouve = DecouverteModeles.decouvrir(racine)
        val conventions = assertIs<DecouverteModeles.Decouverte.ConventionsDetectees>(trouve)
        assertTrue(conventions.detection.model.modules.isNotEmpty(), "un module :app par conventions")
    }

    @Test
    fun `un répertoire sans code rend le mode vide honnête`() {
        val trouve = DecouverteModeles.decouvrir(racine)
        assertIs<DecouverteModeles.Decouverte.AucunModele>(trouve)
        assertTrue("mode limité" in trouve.description)
    }

    private companion object {
        private val MODELE_MINIMAL = """
            {
              "schemaVersion": "1.0.0",
              "workspaceRoot": "/tmp/fixture",
              "modules": []
            }
        """.trimIndent()
    }
}
