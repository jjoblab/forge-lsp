package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.api.KindTokenSemanticXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier H du plan de parité XML — les JETONS SÉMANTIQUES : DEUX
 * légendes suffisent au XML, classées par leur PREUVE — le PRÉFIXE de
 * namespace (déclaration `xmlns:` et usages du préfixe DÉCLARÉ) et la
 * RÉFÉRENCE de ressource (`@type/nom`, `?attr/nom`, `@+id/` — le nom
 * DÉCLARANT porte le modificateur `declaration`). Un document cassé
 * rend sa PARTIE parsable.
 */
class ChantierHTokensSemantiquesTest {
    private fun session() = SessionLanguageXmlImpl(jo.forge.lsp.engine.xml.parse.ParseurXml())

    private fun jetons(source: String) =
        session().let { session ->
            val uri = "file:///p/res/layout/main.xml"
            session.openDocument(uri, source)
            session.tokensSemantic(uri)
        }

    // ── Les préfixes de namespace ──────────────────────────────────

    @Test
    fun `declaration xmlns et usages du prefixe declare`() {
        val source =
            "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\" " +
                "xmlns:app=\"http://schemas.android.com/apk/res-auto\" " +
                "android:id=\"@+id/x\" app:comportement=\"1\"/>"
        val tokens = jetons(source)
        // Les DEUX déclarations (nom ENTIER, modificateur declaration).
        val declarations = tokens.filter { it.declaration && it.kind == KindTokenSemanticXml.NAMESPACE }
        assertEquals(2, declarations.size)
        assertEquals(source.indexOf("xmlns:android"), declarations[0].offset)
        assertEquals("xmlns:android".length, declarations[0].length)
        assertEquals(source.indexOf("xmlns:app"), declarations[1].offset)
        // Les DEUX usages (partie PRÉFIXE seule, sans declaration).
        val usages =
            tokens.filter { !it.declaration && it.kind == KindTokenSemanticXml.NAMESPACE }
                .sortedBy { it.offset }
        assertEquals(
            listOf("android", "app"),
            usages.map { u -> source.substring(u.offset, u.offset + u.length) },
        )
        assertEquals(source.indexOf("android:id"), usages[0].offset)
        assertEquals("android".length, usages[0].length)
        assertEquals(source.indexOf("app:comportement"), usages[1].offset)
        assertEquals("app".length, usages[1].length)
    }

    @Test
    fun `prefixe NON declare — aucun jeton d usage`() {
        // Aucune déclaration xmlns : les usages ne se colorent PAS
        // (un préfixe non déclaré relève du diagnostic, pas d'une
        // couleur).
        val source = "<TextView android:text=\"@string/x\"/>"
        val usages = jetons(source).filter { it.kind == KindTokenSemanticXml.NAMESPACE }
        assertTrue(usages.isEmpty())
    }

    // ── Les références de ressource ────────────────────────────────

    @Test
    fun `references at string, attr et declareuse`() {
        val source =
            "<LinearLayout xmlns:android=\"u\" " +
                "android:text=\"@string/hello\" " +
                "android:background=\"?attr/couleur\" " +
                "android:id=\"@+id/racine\" " +
                "android:tint=\"@android:color/blanc\"/>"
        val tokens = jetons(source)
        val references = tokens.filter { it.kind == KindTokenSemanticXml.RESOURCE }
        assertEquals(4, references.size)
        // `@string/hello` : le NOM seul, pas de modificateur.
        assertEquals(source.indexOf("hello"), references[0].offset)
        assertEquals("hello".length, references[0].length)
        assertTrue(!references[0].declaration)
        // `?attr/couleur` : le nom de l'attribut de style.
        assertEquals(source.indexOf("couleur"), references[1].offset)
        // `@+id/racine` : DÉCLARANTE — le modificateur declaration.
        assertEquals(source.indexOf("racine"), references[2].offset)
        assertTrue(references[2].declaration)
        // `@android:color/blanc` : framework — le nom quand même.
        assertEquals(source.indexOf("blanc"), references[3].offset)
    }

    @Test
    fun `valeur du lieur data binding — aucun jeton`() {
        val source = "<TextView android:text=\"@{item.nom}\"/>"
        assertTrue(jetons(source).isEmpty())
    }

    @Test
    fun `les references des attributs voisins — toutes rendues`() {
        val source =
            "<menu xmlns:app=\"u\" xmlns:android=\"u2\"><item " +
                "app:showAsAction=\"always\" " +
                "android:id=\"@+id/a\" " +
                "android:title=\"@string/b\"/></menu>"
        val tokens = jetons(source)
        val references = tokens.filter { it.kind == KindTokenSemanticXml.RESOURCE }
        assertEquals(
            listOf("a" to true, "b" to false),
            references.map { r -> source.substring(r.offset, r.offset + r.length) to r.declaration },
        )
    }

    // ── Les documents cassés rendent la partie parsable ──────────

    @Test
    fun `document casse — la partie parsable se rend quand meme`() {
        // Balise jamais fermée + guillemet en frappe : le parseur
        // tolérant rend l'arbre partiel — les jetons de la partie
        // comprise se rendent.
        val source = "<LinearLayout xmlns:android=\"u\" android:text=\"@string/hello\""
        val tokens = jetons(source)
        assertTrue(tokens.any { it.kind == KindTokenSemanticXml.NAMESPACE && it.declaration })
        assertTrue(tokens.any { it.kind == KindTokenSemanticXml.RESOURCE })
    }

    @Test
    fun `trie par offset et dedoublonne`() {
        val source =
            "<LinearLayout xmlns:android=\"u\" android:id=\"@+id/x\" android:text=\"@string/y\"/>"
        val offsets = jetons(source).map { it.offset }
        assertEquals(offsets.sorted(), offsets)
        assertEquals(offsets.distinct().size, offsets.size)
    }
}
