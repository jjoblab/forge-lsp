package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.api.CodesDiagnosticsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier G du plan de parité XML — les CORRECTIFS de bout en bout :
 * G4 `addSize` (les tailles manquantes s'INSÈRENT à `wrap_content`
 * après le dernier attribut) et G3 l'EXTRAIT (le littéral devient
 * `@string/<nom>` dans le document, l'entrée `values` voyage dans le
 * COLIS data — créée par l'hôte, ADR 0015).
 */
class ChantierGQuickfixesTest {
    private fun session() = SessionLanguageXmlImpl(jo.forge.lsp.engine.xml.parse.ParseurXml())

    private val uri = "file:///p/res/layout/main.xml"

    // ── G4 : le correctif addSize ──────────────────────────────────

    /** Le diagnostic TAILLES du TextView (le parent en porte un aussi). */
    private fun diagnosticTaillesDeTextView(
        session: SessionLanguageXmlImpl,
        source: String,
    ) =
        session.diagnostics(uri).single {
            it.code == CodesDiagnosticsXml.TAILLES_MANQUANTES &&
                it.start == source.indexOf("TextView")
        }

    @Test
    fun `tailles manquantes — insertion apres le dernier attribut`() {
        val session = session()
        val source = "<LinearLayout><TextView android:id=\"@+id/x\"/></LinearLayout>"
        session.openDocument(uri, source)
        val diagnostic = diagnosticTaillesDeTextView(session, source)
        val quickfix = session.quickfixes(uri, diagnostic.start).single()
        val insertion =
            " android:layout_width=\"wrap_content\" android:layout_height=\"wrap_content\""
        val edit = quickfix.edits.single()
        assertEquals(source.indexOf("/>"), edit.start)
        assertEquals(source.indexOf("/>"), edit.end)
        assertEquals(insertion, edit.text)
        assertEquals(
            "<LinearLayout><TextView android:id=\"@+id/x\"$insertion/></LinearLayout>",
            StringBuilder(source).insert(edit.start, edit.text).toString(),
        )
        session.close()
    }

    @Test
    fun `tailles manquantes — sans attribut, insertion apres le nom`() {
        val session = session()
        val source = "<LinearLayout><TextView/></LinearLayout>"
        session.openDocument(uri, source)
        val diagnostic = diagnosticTaillesDeTextView(session, source)
        val quickfix = session.quickfixes(uri, diagnostic.start).single()
        val edit = quickfix.edits.single()
        // L'insertion vit JUSTE après le nom de balise.
        assertEquals(source.indexOf("TextView") + "TextView".length, edit.start)
        assertEquals(
            "<LinearLayout><TextView android:layout_width=\"wrap_content\" " +
                "android:layout_height=\"wrap_content\"/></LinearLayout>",
            StringBuilder(source).insert(edit.start, edit.text).toString(),
        )
        session.close()
    }

    @Test
    fun `une seule taille manquante — une seule inseree`() {
        val session = session()
        val source =
            "<LinearLayout><TextView android:layout_width=\"wrap_content\"/></LinearLayout>"
        session.openDocument(uri, source)
        val diagnostic = diagnosticTaillesDeTextView(session, source)
        val quickfix = session.quickfixes(uri, diagnostic.start).single()
        assertEquals(" android:layout_height=\"wrap_content\"", quickfix.edits.single().text)
        session.close()
    }

    // ── G3 : l'extrait vers @string ───────────────────────────────

    @Test
    fun `texte en dur — l extrait remplace la valeur et porte le colis`() {
        val session = session()
        val source = "<LinearLayout><TextView android:text=\"Salut le monde !\"/></LinearLayout>"
        session.openDocument(uri, source)
        val diagnostic =
            session.diagnostics(uri).single { it.code == CodesDiagnosticsXml.TEXTE_EN_DUR }
        val quickfix = session.quickfixes(uri, diagnostic.start).single()
        assertEquals("Extraire « Salut le monde ! » vers @string/salut_le_monde", quickfix.title)
        val edit = quickfix.edits.single()
        val valeur = source.indexOf("Salut le monde !")
        assertEquals(valeur, edit.start)
        assertEquals(valeur + "Salut le monde !".length, edit.end)
        assertEquals("@string/salut_le_monde", edit.text)
        // Le COLIS data : l'entrée values que l'HÔTE crée (ADR 0015).
        assertEquals(
            mapOf("type" to "string", "name" to "salut_le_monde", "value" to "Salut le monde !"),
            quickfix.data,
        )
        assertEquals(
            "<LinearLayout><TextView android:text=\"@string/salut_le_monde\"/></LinearLayout>",
            StringBuilder(source).replace(edit.start, edit.end, edit.text).toString(),
        )
        session.close()
    }

    @Test
    fun `litteral sans lettre — nom de repli`() {
        val session = session()
        val source = "<LinearLayout><TextView android:text=\"123\"/></LinearLayout>"
        session.openDocument(uri, source)
        val diagnostic =
            session.diagnostics(uri).single { it.code == CodesDiagnosticsXml.TEXTE_EN_DUR }
        val quickfix = session.quickfixes(uri, diagnostic.start).single()
        assertEquals("@string/texte", quickfix.edits.single().text)
        assertEquals("texte", quickfix.data["name"])
        session.close()
    }

    @Test
    fun `texte deja en reference — aucun correctif`() {
        val session = session()
        val source = "<LinearLayout><TextView android:text=\"@string/hello\"/></LinearLayout>"
        session.openDocument(uri, source)
        assertTrue(
            session.diagnostics(uri).none { it.code == CodesDiagnosticsXml.TEXTE_EN_DUR },
        )
        session.close()
    }
}
