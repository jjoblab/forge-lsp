package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.api.ClasspathXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Chantier E du plan de parité XML — les INDICES INLAY (l'aperçu de la
 * valeur RÉSOLUE d'une référence `@type/nom` — l'index porte la valeur
 * littérale des entrées values pures) et l'AIDE DE SIGNATURE de valeur
 * (le format de l'attribut + son ensemble fermé — la même preuve que
 * B2).
 */
class ChantierEInlaySignatureTest {
    @get:Rule
    public val directoryTemp: TemporaryFolder = TemporaryFolder()

    private val session = SessionLanguageXmlImpl(jo.forge.lsp.engine.xml.parse.ParseurXml())
    private val uri = "file:///p/res/layout/main.xml"

    /** Racine source avec res/values + plateforme + classpath complets. */
    private fun projectComplet(): Pair<File, File> {
        val root = directoryTemp.newFolder("src")
        root.resolve("res/values").apply { mkdirs() }
            .resolve("strings.xml").writeText(
                "<resources>" +
                    "<string name=\"hello\">Salut le monde</string>" +
                    "<string name=\"long\">${"a".repeat(45)}</string>" +
                    "<plurals name=\"nb\"><item quantity=\"one\">un</item></plurals>" +
                    "</resources>",
            )
        val directory = directoryTemp.newFolder("platforms/android-test")
        val data = directory.resolve("data").apply { mkdirs() }
        data.resolve("widgets.txt").writeText(
            "Wandroid.widget.TextView android.widget.View android.view.View java.lang.Object\n",
        )
        data.resolve("res/values").apply { mkdirs() }
            .resolve("attrs.xml").writeText(
                "<resources>" +
                    "<declare-styleable name=\"TextView\">" +
                    "<attr name=\"text\" format=\"string\"/>" +
                    "<attr name=\"bufferType\">" +
                    "<enum name=\"normal\"/><enum name=\"spannable\"/>" +
                    "</attr>" +
                    "<attr name=\"clickable\" format=\"boolean\"/>" +
                    "</declare-styleable>" +
                    "</resources>",
            )
        return root to directory
    }

    private fun ouvrir(source: String) {
        val (root, plateforme) = projectComplet()
        session.definirClasspath(ClasspathXml(plateforme, listOf(root), null))
        session.openDocument(uri, source)
    }

    // ── E1 : l'aperçu inlay ────────────────────────────────────────

    @Test
    fun `l inlay rend la valeur d un @string declare`() {
        val source = "<TextView android:text=\"@string/hello\"/>"
        ouvrir(source)
        val indices = session.indicesInlay(uri)
        assertEquals(1, indices.size)
        // L'ancre : APRÈS le guillemet fermant (ouverture + valeur + fermeture).
        assertEquals(
            source.indexOf("\"@string/hello\"") + 1 + "@string/hello".length + 1,
            indices.single().offset,
        )
        assertEquals("Salut le monde", indices.single().label)
    }

    @Test
    fun `la valeur longue est tronquee honnetement a 30`() {
        ouvrir("<TextView android:text=\"@string/long\"/>")
        val label = session.indicesInlay(uri).single().label
        assertEquals(30, label.length)
        assertTrue(label.endsWith("…"))
    }

    @Test
    fun `framework, plurals et inconnues — aucun apercu invente`() {
        ouvrir(
            "<TextView android:text=\"@string/inconnue\" " +
                "android:contentDescription=\"@android:string/ok\" " +
                "android:hint=\"@string/nb\"/>",
        )
        assertTrue(session.indicesInlay(uri).isEmpty())
    }

    // ── E2 : l'aide de signature ──────────────────────────────────

    @Test
    fun `l aide de signature rend l ensemble ferme d un attribut enum`() {
        val source = "<TextView android:bufferType=\""
        ouvrir(source)
        val aide = session.aideSignature(uri, source.length)
        assertEquals("android:bufferType = normal | spannable", aide?.label)
        assertEquals(listOf("normal", "spannable"), aide?.valeurs)
        assertEquals(0, aide?.valeurActive)
    }

    @Test
    fun `le booleen se deploie et la frappe active la valeur proche`() {
        val source = "<TextView android:bufferType=\"spa"
        ouvrir(source)
        assertEquals(1, session.aideSignature(uri, source.length)?.valeurActive)
        val booleen = "<TextView android:clickable=\""
        session.modifierDocument(uri, booleen)
        assertEquals(
            "android:clickable = true | false",
            session.aideSignature(uri, booleen.length)?.label,
        )
    }

    @Test
    fun `sans preuve — null honnete`() {
        ouvrir("<TextView android:text=\"@string/hello\"")
        // Hors valeur d'attribut : null.
        assertNull(session.aideSignature(uri, 2))
        // Attribut sans registre : null.
        session.modifierDocument(uri, "<TextView android:inconnu=\"x")
        assertNull(session.aideSignature(uri, "<TextView android:inconnu=\"x".length))
        // Balise inconnue : null (la preuve de B1/B2 manque).
        session.modifierDocument(uri, "<MonBouton android:bufferType=\"n")
        assertNull(session.aideSignature(uri, "<MonBouton android:bufferType=\"n".length))
    }
}
