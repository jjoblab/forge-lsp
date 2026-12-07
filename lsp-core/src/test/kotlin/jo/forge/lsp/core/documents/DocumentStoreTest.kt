package jo.forge.lsp.core.documents

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier

/**
 * Le magasin de documents : synchronisation incrémentale conforme LSP
 * (plages en unités de code UTF-16 — un emoji compte pour DEUX), repli
 * disque pour les fichiers non ouverts.
 */
class DocumentStoreTest {

    private fun ouvrir(uri: String, texte: String, version: Int = 1): DocumentStore {
        val store = DocumentStore()
        store.didOpen(DidOpenTextDocumentParams(TextDocumentItem(uri, "kotlin", version, texte)))
        return store
    }

    private fun changer(store: DocumentStore, uri: String, version: Int, vararg changements: TextDocumentContentChangeEvent) {
        store.didChange(
            DidChangeTextDocumentParams(VersionedTextDocumentIdentifier(uri, version), changements.toList())
        )
    }

    @Test
    fun `didChange complet remplace le contenu`() {
        val store = ouvrir("file:///a.kt", "val a = 1")
        changer(store, "file:///a.kt", 2, TextDocumentContentChangeEvent("val a = 2"))
        assertEquals("val a = 2", store.content("file:///a.kt"))
        assertEquals(2, store.open("file:///a.kt")?.version)
    }

    @Test
    fun `didChange incrémental remplace une plage`() {
        val store = ouvrir("file:///a.kt", "fun main() {\n    println(\"bonjour\")\n}")
        // Remplace « bonjour » par « salut » : ligne 1, caractères 13..20
        // (13 = début de « bonjour », 20 = AVANT le guillemet fermant).
        val plage = Range(Position(1, 13), Position(1, 20))
        changer(store, "file:///a.kt", 2, TextDocumentContentChangeEvent(plage, 7, "salut"))
        assertEquals("fun main() {\n    println(\"salut\")\n}", store.content("file:///a.kt"))
    }

    @Test
    fun `les plages comptent en unités utf-16 - un emoji vaut deux`() {
        // « 🙂 » = U+1F642 = DEUX unités de code UTF-16 (surrogate pair) :
        // guillemet ouvrant en 12, paire en 13-14, fermant en 15.
        val store = ouvrir("file:///e.kt", "val emoji = \"🙂\"")
        // Supprime l'emoji : caractères 13..15 (les deux unités de la paire).
        val plage = Range(Position(0, 13), Position(0, 15))
        changer(store, "file:///e.kt", 2, TextDocumentContentChangeEvent(plage, 2, ""))
        assertEquals("val emoji = \"\"", store.content("file:///e.kt"))
    }

    @Test
    fun `plusieurs changements s appliquent en séquence`() {
        val store = ouvrir("file:///a.kt", "abcdef")
        val premier = TextDocumentContentChangeEvent(Range(Position(0, 0), Position(0, 1)), 1, "X")
        val second = TextDocumentContentChangeEvent(Range(Position(0, 5), Position(0, 6)), 1, "Y")
        changer(store, "file:///a.kt", 2, premier, second)
        assertEquals("XbcdeY", store.content("file:///a.kt"))
    }

    @Test
    fun `un document fermé retombe sur le disque`() {
        val fichier = Files.createTempFile("doc", ".kt")
        Files.writeString(fichier, "sur le disque")
        val uri = fichier.toUri().toString()
        val store = ouvrir(uri, "dans le tampon")
        assertEquals("dans le tampon", store.content(uri))
        store.didClose(org.eclipse.lsp4j.DidCloseTextDocumentParams(org.eclipse.lsp4j.TextDocumentIdentifier(uri)))
        assertEquals("sur le disque", store.content(uri))
        Files.deleteIfExists(fichier)
    }

    @Test
    fun `les positions hors bornes sont ramenées aux bornes`() {
        val index = LineIndex("ligne1\nligne2")
        // Une position au-delà de la fin se colle à la fin du document (13).
        assertEquals(13, index.offsetOf(Position(99, 99)))
        assertEquals("ligne2", index.lineText(1))
        assertEquals(Position(0, 0), index.positionOf(-5))
        assertEquals(Position(1, 6), index.positionOf(Int.MAX_VALUE))
    }

    @Test
    fun `l index de lignes connait les fins de ligne windows`() {
        val index = LineIndex("a\r\nb")
        assertEquals("a", index.lineText(0))
        assertEquals("b", index.lineText(1))
        // Le \r compte dans la ligne 0 : le caractère 2 est après \r\n.
        assertEquals(3, index.offsetOf(Position(1, 0)))
    }

    @Test
    fun `un fichier absent répond null - jamais d exception`() {
        val store = DocumentStore()
        assertNull(store.content("file:///inexistant.kt"))
        assertNull(store.index("file:///inexistant.kt"))
    }
}
