// CodeIDE — LE CHANTIER PLAGES de la complétion XML (le plan de parité
// XML, à la facture de la référence) : la proposition embarque la PLAGE
// du jeton partiel sous le caret (le deux-points `android:te`, la barre
// `@string/ho` y vivent ENTIERS) et l'ATTRIBUT porte son INSERTION
// `nom=""` au gabarit `$0` (le curseur ENTRE les guillemets). Code NEUF
// jjoblab (banc de session).
package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.parse.TextRange
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * Chantier plages — LES PLAGES ET LES INSERTIONS voyagent jusqu'à la
 * proposition neutre : chaque genre (balise, attribut, valeur) porte la
 * plage du PRÉFIXE TAPÉ (remplacée à l'acceptation), l'attribut porte
 * `nom="$0"` (la déclaration xmlns son URI ENTIÈRE).
 */
class ChantierPlagesCompletionXmlTest {
    private val uriDrawable = "file:///projets/app/src/main/res/drawable/fond.xml"
    private val uriMenu = "file:///projets/app/src/main/res/menu/principal.xml"
    private val uriManifeste = "file:///p/app/src/main/AndroidManifest.xml"

    private fun session() = SessionLanguageXmlImpl(jo.forge.lsp.engine.xml.parse.ParseurXml())

    // ── La BALISE : la plage du préfixe tapé ────────────────────────

    @Test
    fun `la balise porte la plage du prefixe tape apres le chevron`() {
        val session = session()
        val source = "<shape><corn"
        session.openDocument(uriDrawable, source)
        val proposals = session.completion(uriDrawable, source.length)
        val corners = proposals.firstOrNull { it.label == "corners" }
        assertNotNull(corners, "corners se propose au préfixe corn")
        assertEquals(
            TextRange(source.length - "corn".length, source.length),
            corners.rangeReplacement,
            "la plage couvre le préfixe tapé SANS le chevron",
        )
        assertNull(corners.textInsertion, "la balise s'insère sous son libellé nu")
    }

    @Test
    fun `la balise au prefixe vide porte la plage pointee au caret`() {
        val session = session()
        val source = "<shape><"
        session.openDocument(uriDrawable, source)
        val proposals = session.completion(uriDrawable, source.length)
        assertTrue(proposals.isNotEmpty(), "les balises de forme se proposent au chevron nu")
        proposals.forEach { proposal ->
            assertEquals(
                TextRange(source.length, source.length),
                proposal.rangeReplacement,
                "la plage vide vit AU caret quand rien n'est tapé",
            )
        }
    }

    // ── L'ATTRIBUT : la plage du préfixe ESPACÉ + l'insertion `=""` ──

    @Test
    fun `l attribut porte la plage du prefixe espace de noms compris`() {
        val session = session()
        val source = "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\"><stroke android:wi"
        session.openDocument(uriDrawable, source)
        val proposals = session.completion(uriDrawable, source.length)
        val width = proposals.firstOrNull { it.label == "android:width" }
        assertNotNull(width, "android:width se propose au préfixe android:wi")
        // La plage couvre `android:wi` ENTIÈREMENT — le deux-points y
        // vit (la frontière de mot de l'hôte le couperait).
        assertEquals(
            TextRange(source.length - "android:wi".length, source.length),
            width.rangeReplacement,
            "la plage couvre le préfixe tapé, deux-points compris",
        )
        assertEquals(
            "android:width=\"\$0\"",
            width.textInsertion,
            "l'attribut pose name=\"\" — le gabarit \$0 entre les guillemets",
        )
    }

    @Test
    fun `la declaration xmlns pose son uri entiere`() {
        val session = session()
        val source = "<shape xmln"
        session.openDocument(uriDrawable, source)
        val proposals = session.completion(uriDrawable, source.length)
        val declaration = proposals.firstOrNull { it.label == "xmlns:android" }
        assertNotNull(declaration, "xmlns:android se propose à la frappe xmln")
        assertEquals(
            "xmlns:android=\"http://schemas.android.com/apk/res/android\"",
            declaration.textInsertion,
            "la déclaration pose le préfixe ET son URI ENTIÈRE",
        )
        assertTrue(
            declaration.textInsertion != null && "$" !in declaration.textInsertion!!,
            "aucun gabarit : le curseur vit à la fin",
        )
    }

    // ── La VALEUR : la plage du préfixe DANS les guillemets ─────────

    @Test
    fun `la valeur enum porte la plage du prefixe dans les guillemets`() {
        val session = session()
        val source = "<shape android:shape=\"rect"
        session.openDocument(uriDrawable, source)
        val proposals = session.completion(uriDrawable, source.length)
        val rectangle = proposals.firstOrNull { it.label == "rectangle" }
        assertNotNull(rectangle, "rectangle se propose au préfixe rect")
        assertEquals(
            TextRange(source.length - "rect".length, source.length),
            rectangle.rangeReplacement,
            "la plage couvre le préfixe tapé dans la valeur",
        )
        assertNull(rectangle.textInsertion, "la valeur s'insère sous son libellé nu")
    }

    @Test
    fun `le fanion de menu porte la plage de son prefixe tape`() {
        val session = session()
        val source = "<menu><item android:showAsAction=\"nev"
        session.openDocument(uriMenu, source)
        val proposals = session.completion(uriMenu, source.length)
        val never = proposals.firstOrNull { it.label == "never" }
        assertNotNull(never, "never se propose au préfixe nev")
        assertEquals(
            TextRange(source.length - "nev".length, source.length),
            never.rangeReplacement,
            "la plage couvre le préfixe du fanion",
        )
    }

    // ── Le MANIFESTE : la même facture sur la table curée ───────────

    @Test
    fun `l attribut du manifeste porte plage et insertion`() {
        val session = session()
        val source = "<manifest><application><activity andro"
        session.openDocument(uriManifeste, source)
        val proposals = session.completion(uriManifeste, source.length)
        val name = proposals.firstOrNull { it.label == "android:name" }
        assertNotNull(name, "android:name se propose au préfixe andro")
        assertEquals(
            TextRange(source.length - "andro".length, source.length),
            name.rangeReplacement,
            "la plage couvre le préfixe du manifeste",
        )
        assertEquals(
            "android:name=\"\$0\"",
            name.textInsertion,
            "l'attribut du manifeste pose aussi name=\"\"",
        )
    }
}
