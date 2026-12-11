package jo.forge.lsp.engine.xml.rules

import jo.forge.lsp.engine.xml.parse.ParseurXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier G du plan de parité XML — les règles manquantes : l'ENFANT
 * ILLÉGAL (G1, une vue non-ViewGroup qui contient une vue — la chaîne
 * du catalogue le prouve), le FRAGMENT SANS CLASSE (G2) et le TEXTE EN
 * DUR (G3, le miroir XML de la règle Java — `android:text`/`hint`/
 * `contentDescription` littéraux). Les CORRECTIFS (G3 extrait, G4
 * tailles) vivent dans le test session du même chantier.
 */
class ChantierGReglesManquantesTest {
    private val parseur = ParseurXml()

    // ── G1 : l'enfant illégal ──────────────────────────────────────

    /** TextView est une FEUILLE, LinearLayout un CONTENEUR. */
    private fun catalog() =
        CatalogFixture.withChains(
            mapOf(
                "TextView" to listOf("View", "Object"),
                "ImageView" to listOf("View", "Object"),
                "LinearLayout" to listOf("ViewGroup", "View", "Object"),
            ),
        )

    private fun sonderEnfantIllegal(source: String): List<jo.forge.lsp.engine.xml.api.DiagnosticXml> {
        val catalog = catalog()
        val diagnostics = mutableListOf<jo.forge.lsp.engine.xml.api.DiagnosticXml>()
        fun sonder(element: jo.forge.lsp.engine.xml.parse.XmlElement) {
            ReglesLayout.regleEnfantIllegal(element, catalog, diagnostics)
            element.children.forEach { sonder(it) }
        }
        parseur.analyze(source).roots.forEach { sonder(it) }
        return diagnostics
    }

    @Test
    fun `vue non ViewGroup contenant une vue — enfant illegal`() {
        val source = "<TextView><ImageView/></TextView>"
        val diagnostics = sonderEnfantIllegal(source)
        assertEquals(listOf("xml.enfantIllegal"), diagnostics.map { it.code })
        val enfant = parseur.analyze(source).root?.children?.single()
        assertEquals(enfant?.rangeName?.start, diagnostics.single().start)
        assertTrue(diagnostics.single().message.contains("n'est pas un ViewGroup"))
    }

    @Test
    fun `ViewGroup contenant une vue — silence`() {
        assertTrue(sonderEnfantIllegal("<LinearLayout><TextView/></LinearLayout>").isEmpty())
    }

    @Test
fun `enfant NON vue — les balises speciales ne comptent pas`() {
        // requestFocus, include, merge : pas des vues du catalogue.
        assertTrue(sonderEnfantIllegal("<TextView><requestFocus/></TextView>").isEmpty())
        assertTrue(sonderEnfantIllegal("<TextView><include layout=\"@layout/x\"/></TextView>").isEmpty())
    }

    @Test
    fun `sans preuve — balise inconnue ou catalogue absent, silence`() {
        // Le parent est inconnu du catalogue : sa chaîne ne prouve rien.
        assertTrue(sonderEnfantIllegal("<MonBouton><TextView/></MonBouton>").isEmpty())
        // L'enfant seul est inconnu : pas une vue prouvée.
        assertTrue(sonderEnfantIllegal("<TextView><MonBouton/></TextView>").isEmpty())
        // Catalogue absent : silence total (X4).
        val diagnostics = mutableListOf<jo.forge.lsp.engine.xml.api.DiagnosticXml>()
        ReglesLayout.regleEnfantIllegal(
            parseur.analyze("<TextView><ImageView/></TextView>").root!!,
            null,
            diagnostics,
        )
        assertTrue(diagnostics.isEmpty())
    }

    // ── G2 : le fragment sans classe ─────────────────────────────

    private fun diagnostiquer(
        source: String,
        kind: KindDocument = KindDocument.LAYOUT,
    ) = ReglesStructure.diagnose(parseur.analyze(source), kind).map { it.code }

    @Test
    fun `fragment sans classe — erreur`() {
        assertEquals(listOf("xml.fragmentSansClasse"), diagnostiquer("<fragment/>"))
    }

    @Test
    fun `fragment avec android name OU class — silence`() {
        assertTrue(
            diagnostiquer("<fragment android:name=\"com.exemple.F\"/>")
                .none { it == "xml.fragmentSansClasse" },
        )
        assertTrue(
            diagnostiquer("<fragment class=\"com.exemple.F\"/>")
                .none { it == "xml.fragmentSansClasse" },
        )
    }

    @Test
    fun `fragment de NAVIGATION — la regle layout ne s applique pas`() {
        // En navigation, <fragment> est une DESTINATION (android:name
        // optionnel) — pas un fragment du gonfleur de layout.
        assertTrue(
            diagnostiquer(
                "<navigation><fragment android:id=\"@+id/d\"/></navigation>",
                KindDocument.NAVIGATION,
            ).none { it == "xml.fragmentSansClasse" },
        )
    }

    // ── G3 : le texte en dur ──────────────────────────────────────

    @Test
    fun `texte en dur — avertissement sur la valeur`() {
        val source =
            "<LinearLayout xmlns:android=\"u\" " +
                "android:layout_width=\"w\" android:layout_height=\"h\"><TextView " +
                "android:layout_width=\"w\" android:layout_height=\"h\" " +
                "android:text=\"Salut\"/></LinearLayout>"
        val diagnostics = ReglesStructure.diagnose(parseur.analyze(source), KindDocument.LAYOUT)
        assertEquals(listOf("xml.texteEnDur"), diagnostics.map { it.code })
        val valeur = source.indexOf("Salut")
        assertEquals(valeur, diagnostics.single().start)
    }

    @Test
    fun `hint et contentDescription aussi couverts`() {
        val source =
            "<TextView android:hint=\"Nom\" android:contentDescription=\"Logo\"/>"
        val diagnostics = ReglesStructure.diagnose(parseur.analyze(source), KindDocument.LAYOUT)
        assertEquals(2, diagnostics.count { it.code == "xml.texteEnDur" })
    }

    @Test
    fun `references et lieur — silence`() {
        assertTrue(
            diagnostiquer(
                "<TextView android:text=\"@string/x\" android:hint=\"?attr/h\" " +
                    "android:contentDescription=\"@{item.logo}\"/>",
            ).none { it == "xml.texteEnDur" },
        )
    }

    @Test
    fun `hors layout — la regle ne s applique pas`() {
        assertTrue(
            diagnostiquer(
                "<resources><string name=\"a\">Salut</string></resources>",
                KindDocument.VALUES,
            ).none { it == "xml.texteEnDur" },
        )
    }
}
