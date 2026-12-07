package jo.forge.lsp.model.cli

import jo.forge.lsp.model.Echantillons
import jo.forge.lsp.model.ModelWriter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * La commande `forge-lsp model validate <fichier>` (livrable L1) : codes de
 * sortie 0/1/2 et rapport lisible, sans lancer de processus.
 */
class ModelCliTest {

    private fun sortie(vararg args: String): Pair<Int, String> {
        val tampon = StringBuilder()
        val err = StringBuilder()
        val code = ModelCli.execute(args.toList().toTypedArray(), tampon, err)
        return code to (tampon.toString() + err.toString())
    }

    @Test
    fun `usage sans argument`() {
        val (code, texte) = sortie()
        assertEquals(2, code)
        assertTrue("forge-lsp model validate" in texte, "sortie : $texte")
    }

    @Test
    fun `sous-commande inconnue`() {
        val (code, texte) = sortie("compile")
        assertEquals(2, code)
        assertTrue("sous-commande inconnue" in texte)
    }

    @Test
    fun `argument manquant`() {
        val (code, _) = sortie("model", "validate")
        assertEquals(2, code)
    }

    @Test
    fun `modèle valide - sortie 0 avec résumé`() {
        val fichier = Files.createTempFile("modele-valide", ".json")
        Files.writeString(fichier, ModelWriter.write(Echantillons.minimal()))
        val (code, texte) = sortie("model", "validate", fichier.toString())
        assertEquals(0, code)
        assertTrue(texte.startsWith("valide"), "sortie : $texte")
        assertTrue("0 erreur" in texte)
        Files.deleteIfExists(fichier)
    }

    @Test
    fun `modèle invalide - sortie 1 avec erreurs et pointeurs`() {
        val fichier = Files.createTempFile("modele-invalide", ".json")
        Files.writeString(fichier, """{"schemaVersion":"2.0.0","workspaceRoot":"/x","modules":[]}""")
        val (code, texte) = sortie("model", "validate", fichier.toString())
        assertEquals(1, code)
        assertTrue(texte.startsWith("INVALIDE"), "sortie : $texte")
        assertTrue("[ERREUR] /schemaVersion" in texte, "le pointeur doit apparaître : $texte")
        assertTrue("famille 1" in texte)
        Files.deleteIfExists(fichier)
    }

    @Test
    fun `fichier illisible - sortie 2`() {
        val introuvable = Path.of("/tmp/nexiste-pas-8347/model.json")
        val (code, _) = sortie("model", "validate", introuvable.toString())
        assertEquals(2, code)
    }

    @Test
    fun `l'aide est une commande qui réussit`() {
        val (code, texte) = sortie("aide")
        assertEquals(0, code)
        assertTrue("forge-lsp" in texte)
    }
}
