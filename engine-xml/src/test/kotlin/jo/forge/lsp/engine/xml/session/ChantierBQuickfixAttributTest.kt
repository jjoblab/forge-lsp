package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.api.ClasspathXml
import jo.forge.lsp.engine.xml.api.CodesDiagnosticsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Chantier B du plan de parité XML — la SESSION de la validité des
 * attributs : le diagnostic `xml.attributInconnu` vit au régime LAYOUT
 * (la preuve partagée des styleables), et son correctif SUPPRIME
 * l'attribut entier (nom + valeur + blanc séparateur) SANS toucher au
 * voisin.
 */
class ChantierBQuickfixAttributTest {
    /** Dossiers temporaires (JUnit4 — plateforme fixture). */
    @get:Rule
    public val directoryTemp: TemporaryFolder = TemporaryFolder()

    private val session = SessionLanguageXmlImpl(jo.forge.lsp.engine.xml.parse.ParseurXml())

    /** Mini-plateforme : TextView/LinearLayout + styleables porteurs. */
    private fun plateformeFixture(): File {
        val directory = directoryTemp.newFolder("platforms/android-test")
        val data = directory.resolve("data").apply { mkdirs() }
        data.resolve("widgets.txt").writeText(
            "Wandroid.widget.TextView android.widget.View android.view.View java.lang.Object\n" +
                "Wandroid.widget.LinearLayout android.view.ViewGroup android.view.View java.lang.Object\n",
        )
        val values = data.resolve("res/values").apply { mkdirs() }
        values.resolve("attrs.xml").writeText(
            "<resources>" +
                "<declare-styleable name=\"View\">" +
                "<attr name=\"background\" format=\"color\"/>" +
                "</declare-styleable>" +
                "<declare-styleable name=\"TextView\">" +
                "<attr name=\"text\" format=\"string\"/>" +
                "</declare-styleable>" +
                "<declare-styleable name=\"ViewGroup_Layout\">" +
                "<attr name=\"layout_width\" format=\"dimension\"/>" +
                "</declare-styleable>" +
                "</resources>",
        )
        return directory
    }

    @Test
    fun `le correctif supprime nom, valeur et blanc separateur`() {
        session.definirClasspath(ClasspathXml(plateformeFixture(), emptyList(), null))
        val uri = "file:///p/res/layout/main.xml"
        val source = "<LinearLayout><TextView android:xyz=\"1\" android:text=\"ok\"/></LinearLayout>"
        session.openDocument(uri, source)
        val diagnostic = session.diagnostics(uri).single { it.code == CodesDiagnosticsXml.ATTRIBUTE_UNKNOWN }
        assertEquals("xml.attributInconnu", diagnostic.code)
        val quickfix = session.quickfixes(uri, diagnostic.start).single()
        assertEquals("Supprimer l'attribut « android:xyz »", quickfix.title)
        val edit = quickfix.edits.single()
        val start = source.indexOf(" android:xyz")
        assertEquals(start, edit.start)
        assertEquals(start + " android:xyz=\"1\"".length, edit.end)
        assertEquals("", edit.text)
        // Le texte corrigé : l'attribut VOISIN reste intact.
        val corrige = StringBuilder(source).delete(edit.start, edit.end).toString()
        assertEquals("<LinearLayout><TextView android:text=\"ok\"/></LinearLayout>", corrige)
    }

    @Test
    fun `sans classpath — silence honnete, aucun correctif`() {
        // Catalogue absent : la règle se tait (X4) et le correctif
        // n'existe pas (le diagnostic non plus).
        val uri = "file:///p/res/layout/main.xml"
        val source = "<LinearLayout><TextView android:xyz=\"1\"/></LinearLayout>"
        session.openDocument(uri, source)
        assertTrue(
            session.diagnostics(uri).none { it.code == CodesDiagnosticsXml.ATTRIBUTE_UNKNOWN },
        )
        assertTrue(session.quickfixes(uri, source.indexOf("android:xyz")).isEmpty())
    }

    @Test
    fun `hors layout — la regle ne s applique pas`() {
        session.definirClasspath(ClasspathXml(plateformeFixture(), emptyList(), null))
        // Un values.xml ne porte pas de styleables de vues : silence.
        val uri = "file:///p/res/values/strings.xml"
        val source = "<resources><string name=\"x\">salut</string></resources>"
        session.openDocument(uri, source)
        assertTrue(session.diagnostics(uri).none { it.code == CodesDiagnosticsXml.ATTRIBUTE_UNKNOWN })
    }
}
