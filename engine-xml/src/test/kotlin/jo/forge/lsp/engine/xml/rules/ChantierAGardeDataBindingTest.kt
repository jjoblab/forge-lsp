package jo.forge.lsp.engine.xml.rules

import jo.forge.lsp.engine.xml.api.ViewNamesXml
import jo.forge.lsp.engine.xml.parse.ParseurXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier A du plan de parité XML — la garde data-binding SYMÉTRIQUE.
 *
 * L'asymétrie d'avant : l'exemption de tailles connaissait les balises
 * du lieur data-binding (`<layout>`/`<data>`/`<variable>`/`<import>`)
 * mais la garde « balise inconnue » NON — un layout data-binding pouvait
 * signaler `xml.tagInconnu` sur son propre conteneur. La preuve : UNE
 * SEULE liste partagée ([ReglesLayout.BALISES_SPECIALES]) fait foi pour
 * les DEUX règles — le même document traverse l'exemption de tailles ET
 * la garde inconnue sans jamais diverger.
 */
class ChantierAGardeDataBindingTest {
    private val parseur = ParseurXml()

    /** Vue de noms factice : ne connaît RIEN (le catalogue décide seul). */
    private class ViewNamesVide : ViewNamesXml {
        override fun namesCommencantPer(prefix: String, limit: Int): List<String> = emptyList()
    }

    private fun diagnose(source: String): List<String> =
        ReglesTagUnknown
            .diagnose(parseur.analyze(source), CatalogFixture.withBalises(setOf("TextView")), ViewNamesVide())
            .map { it.code }

    // ── La garde inconnue couvre le data-binding ───────────────────

    @Test
    fun `layout data-binding complet — jamais tagInconnu`() {
        val source =
            "<layout>" +
                "<data>" +
                "<import type=\"java.util.Date\"/>" +
                "<variable name=\"item\" type=\"com.exemple.Item\"/>" +
                "</data>" +
                "<TextView android:text=\"@{item.nom}\"/>" +
                "</layout>"
        assertTrue(diagnose(source).isEmpty())
    }

    @Test
    fun `la racine layout seule — silence aussi`() {
        // Racine data-binding sans section <data> : même garde.
        assertTrue(diagnose("<layout><TextView/></layout>").isEmpty())
    }

    // ── La balise réellement inconnue signale TOUJOURS ────────────

    @Test
    fun `balise inconnue dans un layout data-binding — signalée quand même`() {
        val source =
            "<layout>" +
                "<data><variable name=\"item\" type=\"com.exemple.Item\"/></data>" +
                "<TextVie/>" +
                "</layout>"
        assertEquals(listOf("xml.tagInconnu"), diagnose(source))
    }

    @Test
    fun `les balises speciales du gonfleur restent couvertes`() {
        // La liste partagée garde ses QUATRE balises du gonfleur —
        // le chantier A ne retire rien, il AJOUTE le data-binding.
        val source = "<merge><include layout=\"@layout/x\"/><requestFocus/></merge>"
        assertTrue(diagnose(source).isEmpty())
    }

    // ── La symétrie : le MÊME document traverse les DEUX règles ───

    @Test
    fun `l exemption de tailles et la garde inconnue ne divergent jamais`() {
        val source =
            "<layout>" +
                "<data>" +
                "<import type=\"java.util.Date\"/>" +
                "<variable name=\"item\" type=\"com.exemple.Item\"/>" +
                "</data>" +
                "<TextVie/>" +
                "</layout>"
        // Les DEUX règles sur le même document : les marqueurs
        // éventuels ne visent QUE la balise réellement inconnue
        // (<TextVie> — tailles ET inconnue), RIEN sur <layout>/
        // <data>/<variable>/<import> — ni tailles (exemption), ni
        // tagInconnu (garde).
        val document = parseur.analyze(source)
        val inconnue = document.root?.children?.get(1)
        assertEquals("TextVie", inconnue?.name)
        val diagnostics =
            ReglesStructure.diagnose(document, KindDocument.LAYOUT) +
                ReglesTagUnknown.diagnose(
                    document,
                    CatalogFixture.withBalises(setOf("TextView")),
                    ViewNamesVide(),
                )
        // La seule balise visée par les règles est l'inconnue.
        for (diagnostic in diagnostics) {
            val rangeCible = inconnue?.rangeName
            assertTrue(
                "le marqueur ${diagnostic.code} vise une balise data-binding",
                rangeCible != null &&
                    diagnostic.start >= rangeCible.start &&
                    diagnostic.end <= rangeCible.end,
            )
        }
        // Et l'inconnue EST signalée (les deux règles vivantes).
        assertTrue(diagnostics.any { it.code == "xml.tagInconnu" })
        assertTrue(diagnostics.any { it.code == "xml.taillesManquantes" })
    }
}
