package jo.forge.lsp.engine.xml.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier I du plan de parité XML — les plis de COMMENTAIRES : le DOM
 * ne modélisait pas les commentaires (le parseur les consommait sans
 * les garder), les plis s'arrêtaient aux corps de balises. Le parseur
 * note désormais leurs PLAGES (nœuds LÉGERS sans contenu — ils
 * n'entrent JAMAIS dans la structure), le plieur replie un commentaire
 * MULTI-LIGNES refermé ; un MONO-LIGNE jamais, un NON REFERMÉ jamais.
 */
class ChantierIPlisCommentairesTest {
    private fun session() = SessionLanguageXmlImpl(jo.forge.lsp.engine.xml.parse.ParseurXml())

    private fun plis(source: String) =
        session().let { session ->
            val uri = "file:///p/res/layout/main.xml"
            session.openDocument(uri, source)
            session.rangesPliables(uri)
        }

    @Test
    fun `commentaire multi-lignes — pliable`() {
        val source =
            "<resources>\n" +
                "<!-- Le catalogue du projet.\n" +
                "     Les entrées suivent l'ordre alphabétique. -->\n" +
                "<string name=\"a\">x</string>\n" +
                "</resources>\n"
        val plis = plis(source)
        // Le pli du commentaire : de `<!--` à la FIN du `-->`.
        val debutCommentaire = source.indexOf("<!--")
        val finCommentaire = source.indexOf("-->") + 3
        assertEquals(
            listOf(debutCommentaire to finCommentaire),
            plis.filter { it.start == debutCommentaire }.map { it.start to it.end },
        )
        // Les balises fermées se plient toujours (le plieur
        // historique ne distingue pas les mono-lignes de BALISES).
        assertTrue(plis.any { it.start == 0 })
    }

    @Test
    fun `commentaire mono-ligne — JAMAIS pliable`() {
        val source =
            "<resources>\n" +
                "<!-- entrées -->\n" +
                "<string name=\"a\">x</string>\n" +
                "</resources>\n"
        val debutCommentaire = source.indexOf("<!--")
        assertTrue(plis(source).none { it.start == debutCommentaire })
    }

    @Test
    fun `commentaire non referme — jamais pliable`() {
        val source =
            "<resources>\n" +
                "<!-- en cours de frappe\n" +
                "sur plusieurs lignes\n" +
                "<string name=\"a\">x</string>\n" +
                "</resources>\n"
        val debutCommentaire = source.indexOf("<!--")
        assertTrue(plis(source).none { it.start == debutCommentaire })
    }

    @Test
    fun `les plis vivent en ordre du document`() {
        val source =
            "<resources>\n" + // 0 : pliable (balise)
                "<!-- bloc\n" +
                "multi -->\n" + // pliable (commentaire)
                "<string name=\"a\">x</string>\n" + // pliable (balise)
                "</resources>\n"
        val debuts = plis(source).map { it.start }
        assertEquals(debuts.sorted(), debuts)
        assertEquals(3, debuts.size)
    }

    // ── Les golden de parsing : la structure ne change PAS ─────────

    @Test
    fun `le commentaire n entre JAMAIS dans la structure`() {
        val source = "<a><!-- un commentaire --><b/></a>"
        val document = jo.forge.lsp.engine.xml.parse.ParseurXml().analyze(source)
        // L'enfant de <a> reste <b> SEUL : le nœud commentaire est
        // LÉGER (plage), pas un enfant.
        assertEquals(listOf("b"), document.root?.children?.map { it.name })
        // Sa plage vit dans le document.
        assertEquals(1, document.comments.size)
        assertEquals(source.indexOf("<!--"), document.comments.single().start)
        assertEquals(source.indexOf("-->") + 3, document.comments.single().end)
        // Aucun diagnostic de reprise : le commentaire est consommé.
        assertTrue(document.recuperations.isEmpty())
    }

    @Test
    fun `plusieurs commentaires — toutes les plages notees`() {
        val source = "<!-- a --><r><!-- b --></r>"
        val document = jo.forge.lsp.engine.xml.parse.ParseurXml().analyze(source)
        assertEquals(2, document.comments.size)
        // Le premier est mono-ligne (pas de pli), le second aussi.
        assertTrue(plis(source).none { it.start == source.indexOf("<!--") })
    }
}
