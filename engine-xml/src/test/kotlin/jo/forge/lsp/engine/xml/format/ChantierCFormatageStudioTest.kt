package jo.forge.lsp.engine.xml.format

import jo.forge.lsp.engine.xml.api.EditXml
import jo.forge.lsp.engine.xml.parse.ParseurXml
import jo.forge.lsp.engine.xml.rules.KindDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier C du plan de parité XML — le FORMATAGE Android Studio : le
 * formateur ne ré-INDENTE plus seulement, il ré-ORGANISE. Les golden
 * par genre (layout, manifest, values), l'IDEMPOTENCE (formater deux
 * fois = une édition), le respect de la PLAGE et les zones intouchables
 * (`xml:space="preserve"`, contenu des valeurs).
 */
class ChantierCFormatageStudioTest {
    private val parseur = ParseurXml()

    /** Applique les éditions (ordonnées, non superposées) à un texte. */
    private fun apply(
        text: String,
        edits: List<EditXml>,
    ): String {
        val sb = StringBuilder()
        var cursor = 0
        for (edit in edits) {
            sb.append(text, cursor, edit.start)
            sb.append(edit.text)
            cursor = edit.end
        }
        sb.append(text, cursor, text.length)
        return sb.toString()
    }

    private fun formater(
        source: String,
        kind: KindDocument,
        taille: Int = 4,
    ): String = apply(source, FormatXml.editer(parseur.analyze(source), source, taille, kind))

    private fun editsOf(
        source: String,
        kind: KindDocument,
    ): List<EditXml> = FormatXml.editer(parseur.analyze(source), source, 4, kind)

    // ── LAYOUT : ordre canonique + un attribut par ligne ───────────

    @Test
    fun `layout — ordre canonique et un attribut par ligne`() {
        val source =
            "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\" " +
                "android:text=\"x\" android:id=\"@+id/racine\" " +
                "android:layout_height=\"wrap_content\" android:layout_width=\"match_parent\">\n" +
                "<TextView android:clickable=\"true\" style=\"@style/B\" android:id=\"@+id/btn\"/>\n" +
                "</LinearLayout>\n"
        val attendu =
            "<LinearLayout\n" +
                "    xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                "    android:id=\"@+id/racine\"\n" +
                "    android:layout_width=\"match_parent\"\n" +
                "    android:layout_height=\"wrap_content\"\n" +
                "    android:text=\"x\">\n" +
                "    <TextView\n" +
                "        android:id=\"@+id/btn\"\n" +
                "        style=\"@style/B\"\n" +
                "        android:clickable=\"true\"/>\n" +
                "</LinearLayout>\n"
        assertEquals(attendu, formater(source, KindDocument.LAYOUT))
    }

    @Test
    fun `layout — un seul attribut reste en ligne, ordre deja canonique — silence`() {
        val juste =
            "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
                "    <TextView android:id=\"@+id/btn\"/>\n" +
                "</LinearLayout>\n"
        assertTrue(editsOf(juste, KindDocument.LAYOUT).isEmpty())
    }

    // ── MANIFEST : blocs + un attribut par ligne ───────────────────

    @Test
    fun `manifest — ligne vide entre blocs de genres differents, homonymes colles`() {
        val source =
            "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
                "<application android:label=\"App\" android:icon=\"@drawable/i\">\n" +
                "<activity android:name=\".Main\"/>\n" +
                "<activity android:name=\".Aide\"/>\n" +
                "<service android:name=\".S\"/>\n" +
                "</application>\n" +
                "<uses-permission android:name=\"P\"/>\n" +
                "</manifest>\n"
        val attendu =
            "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
                "    <application\n" +
                "        android:label=\"App\"\n" +
                "        android:icon=\"@drawable/i\">\n" +
                "        <activity android:name=\".Main\"/>\n" +
                "        <activity android:name=\".Aide\"/>\n" +
                "\n" +
                "        <service android:name=\".S\"/>\n" +
                "    </application>\n" +
                "\n" +
                "    <uses-permission android:name=\"P\"/>\n" +
                "</manifest>\n"
        assertEquals(attendu, formater(source, KindDocument.MANIFEST))
    }

    @Test
    fun `manifest — le blanc existant entre blocs reste, aucune edition`() {
        val deja =
            "<manifest>\n" +
                "    <application>\n" +
                "        <activity/>\n" +
                "\n" +
                "        <service/>\n" +
                "    </application>\n" +
                "</manifest>\n"
        assertTrue(editsOf(deja, KindDocument.MANIFEST).isEmpty())
    }

    // ── VALUES : IF_LONG ────────────────────────────────────────────

    @Test
    fun `values — l entree courte reste en ligne, la longue re-ligne`() {
        val court = "<resources>\n<string name=\"a\" translatable=\"false\">Bonjour</string>\n</resources>\n"
        assertEquals(
            "<resources>\n    <string name=\"a\" translatable=\"false\">Bonjour</string>\n</resources>\n",
            formater(court, KindDocument.VALUES),
        )
        // L'ouvrante dépasse le seuil (100) : les attributs re-lignent.
        val longNom = "nom".repeat(20)
        val long =
            "<resources>\n" +
                "<string name=\"$longNom\" translatable=\"false\" description=\"une description volontairement longue\">x</string>\n" +
                "</resources>\n"
        val rendu = formater(long, KindDocument.VALUES)
        assertTrue(
            rendu.contains(
                "    <string\n" +
                    "        name=\"$longNom\"\n" +
                    "        translatable=\"false\"\n" +
                    "        description=\"une description volontairement longue\">x</string>",
            ),
        )
    }

    // ── Les autres genres : l'ordre seul, pas de re-ligne ─────────

    @Test
    fun `drawable — ordre canonique sans re-ligne`() {
        val source =
            "<shape android:shape=\"oval\" xmlns:android=\"http://schemas.android.com/apk/res/android\"/>\n"
        val attendu =
            "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"oval\"/>\n"
        assertEquals(attendu, formater(source, KindDocument.DRAWABLE))
    }

    // ── Les zones intouchables ─────────────────────────────────────

    @Test
    fun `xml space preserve — aucun echange, aucune coupe`() {
        val source = "<resources>\n<string xml:space=\"preserve\" name=\"a\">  x  </string>\n</resources>\n"
        // Le tri canonique voudrait name AVANT xml:space — le régime
        // preserve ne touche RIEN (seule l'indentation vit).
        assertEquals(
            "<resources>\n    <string xml:space=\"preserve\" name=\"a\">  x  </string>\n</resources>\n",
            formater(source, KindDocument.VALUES),
        )
    }

    @Test
    fun `contenu des valeurs — jamais retouche`() {
        val source =
            "<LinearLayout>\n<TextView android:text=\"du  texte  precis\" android:id=\"@+id/x\"/>\n</LinearLayout>\n"
        val rendu = formater(source, KindDocument.LAYOUT)
        assertTrue(rendu.contains("android:text=\"du  texte  precis\""))
        assertTrue(rendu.contains("android:id=\"@+id/x\""))
    }

    @Test
    fun `document casse — refus honnete, liste vide`() {
        val casse = "<LinearLayout>\n<TextView android:text=\"x\"\n</LinearLayout>\n"
        assertTrue(editsOf(casse, KindDocument.LAYOUT).isEmpty())
    }

    // ── L'idempotence : formater deux fois = une édition ──────────

    @Test
    fun `idempotence — le second formatage ne produit RIEN`() {
        val sources =
            listOf(
                "<LinearLayout xmlns:android=\"u\" android:text=\"x\" android:id=\"@+id/r\" " +
                    "android:layout_height=\"h\" android:layout_width=\"w\">\n" +
                    "<TextView style=\"@s\" android:id=\"@+id/b\" android:clickable=\"true\"/>\n" +
                    "</LinearLayout>\n" to KindDocument.LAYOUT,
                "<manifest>\n<application android:label=\"A\" android:icon=\"i\">\n<activity/>\n<service/>\n</application>\n<uses-permission/>\n</manifest>\n" to KindDocument.MANIFEST,
                "<resources>\n<string name=\"a\" translatable=\"false\">x</string>\n</resources>\n" to KindDocument.VALUES,
            )
        for ((source, kind) in sources) {
            val premiers = FormatXml.editer(parseur.analyze(source), source, 4, kind)
            val rendu = apply(source, premiers)
            val seconds = FormatXml.editer(parseur.analyze(rendu), rendu, 4, kind)
            assertTrue("le second passage doit être VIDE ($kind)", seconds.isEmpty())
        }
    }

    // ── La plage est sacrée ────────────────────────────────────────

    @Test
    fun `plage — les editions restent dedans, l element a cheval epargne`() {
        val source =
            "<LinearLayout>\n" +
                "<TextView android:text=\"x\" android:id=\"@+id/y\"/>\n" +
                "<TextView android:text=\"z\" android:id=\"@+id/w\"/>\n" +
                "</LinearLayout>\n"
        val debutPlage = source.indexOf("<TextView")
        val finPlage = source.indexOf("<TextView", debutPlage + 1)
        val edits =
            FormatXml.editer(parseur.analyze(source), source, 4, debutPlage, finPlage, KindDocument.LAYOUT)
        assertTrue(edits.isNotEmpty())
        assertTrue(edits.all { it.start >= debutPlage && it.end <= finPlage })
        // Le rendu : le PREMIER TextView ré-organisé, le second INTACT.
        val rendu = apply(source, edits)
        assertTrue(rendu.contains("android:id=\"@+id/y\""))
        assertTrue(rendu.contains("<TextView android:text=\"z\" android:id=\"@+id/w\"/>"))
    }
}
