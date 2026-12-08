package jo.forge.lsp.core.documents

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier

/**
 * Le magasin des documents ouverts (§8 : « documents ») : tampon incrémental
 * conforme LSP (plages en unités de code UTF-16), versions, ouvert vs disque.
 *
 * Un document NON ouvert se lit sur le disque (dégradation honnête : les
 * requêtes hors documents ouverts restent possibles, sur l'état du disque).
 *
 * Le languageId (ADR 0007) sert au ROUTAGE des requêtes vers l'engine du
 * langage du document.
 */
public class DocumentStore public constructor() {

    /** Un document ouvert : URI, version, languageId, contenu, index de lignes. */
    public class OpenDocument(
        public val uri: String,
        public val version: Int,
        public val languageId: String,
        public val content: String,
    ) {
        public val index: LineIndex = LineIndex(content)
    }

    private val opened = ConcurrentHashMap<String, OpenDocument>()

    /** didOpen. */
    public fun didOpen(params: DidOpenTextDocumentParams) {
        val document = params.textDocument
        opened[document.uri] = OpenDocument(document.uri, document.version, document.languageId, document.text)
    }

    /** didChange incrémental ou complet (la plage manquante = contenu entier). */
    public fun didChange(params: DidChangeTextDocumentParams) {
        val identifiant = params.textDocument
        opened.compute(identifiant.uri) { _, courant ->
            var contenu = courant?.content ?: return@compute null
            var version = courant.version
            for (changement in params.contentChanges) {
                contenu = applyChange(contenu, changement)
            }
            if (identifiant is VersionedTextDocumentIdentifier) {
                version = identifiant.version
            }
            OpenDocument(identifiant.uri, version, courant?.languageId ?: "", contenu)
        }
    }

    /** didClose : le document retombe sur l'état du disque. */
    public fun didClose(params: DidCloseTextDocumentParams) {
        opened.remove(params.textDocument.uri)
    }

    /** didSave : sans contenu de secours, le tampon ouvert fait déjà foi. */
    public fun didSave(params: DidSaveTextDocumentParams) {
        params.text?.let { texte ->
            opened.computeIfPresent(params.textDocument.uri) { _, courant ->
                OpenDocument(courant.uri, courant.version, courant.languageId, texte)
            }
        }
    }

    /** Le document ouvert, ou null. */
    public fun open(uri: String): OpenDocument? = opened[uri]

    /** Le languageId du document ouvert, ou null (inconnu / non ouvert). */
    public fun languageOf(uri: String): String? = opened[uri]?.languageId?.takeIf { it.isNotBlank() }

    /** Le contenu effectif : tampon ouvert si présent, sinon le disque, sinon null. */
    public fun content(uri: String): String? {
        opened[uri]?.let { return it.content }
        return readFromDisk(uri)
    }

    /** L'index de lignes du contenu effectif (recalculé pour le disque). */
    public fun index(uri: String): LineIndex? =
        opened[uri]?.index ?: readFromDisk(uri)?.let { LineIndex(it) }

    /** Les URIs ouvertes (instantané). */
    public val openUris: List<String>
        get() = opened.keys.toList()

    /**
     * Les documents OUVERTS, triés par URI (ordre stable) — le rejeu de la
     * reprise après crash d'un moteur (lot L8) y puise les didOpen.
     */
    public fun openDocuments(): List<OpenDocument> =
        opened.values.sortedBy { it.uri }

    public fun clear(): Unit = opened.clear()

    /** Applique un changement LSP : incrémental si plage, complet sinon. */
    private fun applyChange(contenu: String, changement: TextDocumentContentChangeEvent): String {
        val plage = changement.range ?: return changement.text
        val index = LineIndex(contenu)
        val debut = index.offsetOf(plage.start)
        val fin = index.offsetOf(plage.end)
        val borneFin = fin.coerceAtLeast(debut)
        return StringBuilder(contenu).replace(debut, borneFin, changement.text).toString()
    }

    private fun readFromDisk(uri: String): String? = runCatching {
        val path = path(uri) ?: return null
        if (!Files.isRegularFile(path)) return null
        Files.readString(path)
    }.getOrNull()

    /** URI « file:// » → chemin ; null pour les schémas inconnus. */
    public fun path(uri: String): Path? {
        if (!uri.startsWith("file:")) return null
        return runCatching { Path.of(java.net.URI(uri)) }.getOrElse {
            // Repli : certains clients envoient des URI file: non percent-encodés.
            Path.of(uri.removePrefix("file://"))
        }
    }
}
