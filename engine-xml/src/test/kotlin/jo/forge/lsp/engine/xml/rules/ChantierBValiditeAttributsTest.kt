package jo.forge.lsp.engine.xml.rules

import jo.forge.lsp.engine.xml.catalog.AttributsAdmissibles
import jo.forge.lsp.engine.xml.parse.ParseurXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier B du plan de parité XML — la VALIDITÉ des attributs d'un
 * layout : B1 `xml.attributInconnu` (attribut préfixé `android:` absent
 * des styleables de la chaîne de balise) et B2 `xml.valeurHorsEnsemble`
 * (valeur littérale hors ensemble fermé — énumérations pures, fanions
 * purs, booléens purs). La preuve est PARTAGÉE avec la complétion
 * ([AttributsAdmissibles]) : ce que la complétion propose, la règle
 * l'accepte.
 *
 * Le catalogue fixture porte :
 * - TextView : `text` (string), `bufferType` (énumérations pures
 *   normal|spannable), `gravity` (fanions purs top|bottom|left|right),
 *   `layout_width` (MIXTE — format dimension + énumérations : registre
 *   NON fermé) ;
 * - View : `background` (color|reference), `clickable` (boolean) ;
 * - ViewGroup_Layout : `layout_height` (énumérations pures) ;
 * - LinearLayout_Layout : `layout_weight` (float) — chaîne du parent ;
 * - ViewGroup_MarginLayout : `layout_marginTop` (dimension) — universel.
 */
class ChantierBValiditeAttributsTest {
    private val parseur = ParseurXml()

    private fun catalog() =
        CatalogFixture.withAttrs(
            balises = setOf("TextView", "LinearLayout"),
            attrsXml =
                "<resources>" +
                    "<declare-styleable name=\"View\">" +
                    "<attr name=\"background\" format=\"color|reference\"/>" +
                    "<attr name=\"clickable\" format=\"boolean\"/>" +
                    "</declare-styleable>" +
                    "<declare-styleable name=\"TextView\">" +
                    "<attr name=\"text\" format=\"string\"/>" +
                    "<attr name=\"bufferType\">" +
                    "<enum name=\"normal\"/><enum name=\"spannable\"/>" +
                    "</attr>" +
                    "<attr name=\"gravity\">" +
                    "<flag name=\"top\"/><flag name=\"bottom\"/>" +
                    "<flag name=\"left\"/><flag name=\"right\"/>" +
                    "</attr>" +
                    "<attr name=\"layout_width\" format=\"dimension\">" +
                    "<enum name=\"match_parent\"/><enum name=\"wrap_content\"/>" +
                    "</attr>" +
                    "</declare-styleable>" +
                    "<declare-styleable name=\"ViewGroup_Layout\">" +
                    "<attr name=\"layout_height\">" +
                    "<enum name=\"match_parent\"/><enum name=\"wrap_content\"/>" +
                    "</attr>" +
                    "</declare-styleable>" +
                    "<declare-styleable name=\"LinearLayout_Layout\">" +
                    "<attr name=\"layout_weight\" format=\"float\"/>" +
                    "</declare-styleable>" +
                    "<declare-styleable name=\"ViewGroup_MarginLayout\">" +
                    "<attr name=\"layout_marginTop\" format=\"dimension\"/>" +
                    "</declare-styleable>" +
                    "</resources>",
        )

    private fun diagnose(source: String) = ReglesAttributs.diagnose(parseur.analyze(source), catalog())

    // ── B1 : attribut inconnu ──────────────────────────────────────

    @Test
    fun `attribut android inconnu — signalé sur le nom`() {
        val source = "<LinearLayout><TextView android:xyz=\"1\"/></LinearLayout>"
        val diagnostics = diagnose(source)
        assertEquals(listOf("xml.attributInconnu"), diagnostics.map { it.code })
        val attribute = parseur.analyze(source).root?.children?.single()?.attribute("android:xyz")
        assertEquals(attribute?.rangeName?.start, diagnostics.single().start)
        assertTrue(diagnostics.single().message.contains("android:xyz"))
        assertTrue(diagnostics.single().message.contains("TextView"))
    }

    @Test
    fun `attributs admissibles — silence (chaîne + mise en page du parent)`() {
        val source =
            "<LinearLayout><TextView " +
                "android:text=\"salut\" " +
                "android:background=\"#fff\" " +
                "android:gravity=\"top|left\" " +
                "android:layout_width=\"42dp\" " +
                "android:layout_height=\"wrap_content\" " +
                "android:layout_weight=\"1\" " +
                "android:layout_marginTop=\"8dp\" " +
                "/></LinearLayout>"
        assertTrue(diagnose(source).isEmpty())
    }

    @Test
    fun `sans preuve — balise inconnue du catalogue, silence`() {
        // La chaîne de classes est inconnue : AUCUNE preuve d'attribut.
        assertTrue(diagnose("<LinearLayout><MonBouton android:xyz=\"1\"/></LinearLayout>").isEmpty())
    }

    @Test
    fun `sans preuve — balise speciale du gonfleur, silence`() {
        // <include>/<merge>/<fragment> : hors classes de vues.
        assertTrue(diagnose("<merge><include android:layout_width=\"wrap_content\"/></merge>").isEmpty())
    }

    @Test
    fun `attributs hors android — jamais signalés`() {
        // tools:, xmlns:, app:, nus (style, layout) : pas prouvables
        // par le catalogue du framework.
        val source =
            "<TextView " +
                "xmlns:app=\"http://schemas.android.com/apk/res-auto\" " +
                "xmlns:tools=\"http://schemas.android.com/tools\" " +
                "tools:ignore=\"MissingTranslation\" " +
                "app:comportement=\"1\" " +
                "style=\"@style/X\" " +
                "text=\"nu\"/>"
        assertTrue(diagnose(source).isEmpty())
    }

    // ── B2 : valeur hors ensemble fermé ──────────────────────────

    @Test
    fun `valeur hors enumeration — signalée avec les valeurs attendues`() {
        val diagnostics = diagnose("<TextView android:bufferType=\"spam\"/>")
        assertEquals(listOf("xml.valeurHorsEnsemble"), diagnostics.map { it.code })
        assertTrue(diagnostics.single().message.contains("normal | spannable"))
    }

    @Test
    fun `valeur d enumeration — silence`() {
        assertTrue(diagnose("<TextView android:bufferType=\"spannable\"/>").isEmpty())
    }

    @Test
    fun `fanions combines — chaque morceau eprouve`() {
        assertTrue(diagnose("<TextView android:gravity=\"top|bottom\"/>").isEmpty())
        val diagnostics = diagnose("<TextView android:gravity=\"top|spam\"/>")
        assertEquals(listOf("xml.valeurHorsEnsemble"), diagnostics.map { it.code })
        assertTrue(diagnostics.single().message.contains("top | bottom"))
    }

    @Test
    fun `booleen — attendu true ou false`() {
        assertTrue(diagnose("<TextView android:clickable=\"true\"/>").isEmpty())
        val diagnostics = diagnose("<TextView android:clickable=\"peutetre\"/>")
        assertEquals(listOf("xml.valeurHorsEnsemble"), diagnostics.map { it.code })
        assertTrue(diagnostics.single().message.contains("true | false"))
    }

    @Test
    fun `registre non ferme — format dimension avec enums, silence`() {
        // layout_width porte format="dimension" ET ses énumérations :
        // l'ensemble n'est PAS fermé, la valeur littérale reste admise.
        assertTrue(diagnose("<TextView android:layout_width=\"42dp\"/>").isEmpty())
    }

    @Test
    fun `valeurs de reference — jamais eprouvees`() {
        // @…, ?… et @{…} (lieur data-binding) : pas des littéraux.
        assertTrue(diagnose("<TextView android:text=\"@string/hello\"/>").isEmpty())
        assertTrue(diagnose("<TextView android:background=\"?attr/couleur\"/>").isEmpty())
        assertTrue(diagnose("<TextView android:bufferType=\"@{item.type}\"/>").isEmpty())
    }

    @Test
    fun `attribut inconnu — pas de second marqueur de valeur`() {
        // Un seul diagnostic par attribut : l'inconnu prime, la valeur
        // n'a pas de preuve.
        val diagnostics = diagnose("<TextView android:xyz=\"spam\"/>")
        assertEquals(listOf("xml.attributInconnu"), diagnostics.map { it.code })
    }

    // ── La preuve partagée : complétion et règle ne divergent pas ──

    @Test
    fun `ce que la completion propose, la regle l accepte`() {
        // L'ensemble admissible de la complétion (chaîne + parent) est
        // exactement celui de la règle : chaque label proposé sous
        // android: ne signale JAMAIS.
        val source = "<LinearLayout><TextView android:layout_marginTop=\"8dp\"/></LinearLayout>"
        val element = parseur.analyze(source).root?.children?.single()
        val admissibles = AttributsAdmissibles.on(element!!, catalog())
        assertTrue("layout_marginTop" in admissibles)
        assertTrue("layout_weight" in admissibles)
        assertTrue("bufferType" in admissibles)
        assertTrue("background" in admissibles)
        assertTrue(diagnose(source).isEmpty())
    }
}
