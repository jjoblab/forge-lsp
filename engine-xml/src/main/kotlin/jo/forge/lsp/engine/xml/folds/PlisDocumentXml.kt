package jo.forge.lsp.engine.xml.plis

import jo.forge.lsp.engine.xml.api.RangePliableXml
import jo.forge.lsp.engine.xml.parse.DocumentXml
import jo.forge.lsp.engine.xml.parse.XmlElement

/**
 * Génération de la liste `textDocument/foldingRange` (XP11 — plan de
 * stabilisation LSP §3.3 S2) : chaque balise fermée est UNE plage
 * pliable, du DÉBUT de la balise ouvrante à la FIN de la fermante.
 *
 * Le DOM porte déjà tout : [XmlElement.plageOuvrante] et
 * [XmlElement.plageFermante] — aucune sémantique de genre (layout/
 * values/manifest) : TOUS les genres se plient de la même façon, le
 * XML est le langage naturellement pliable (même patron que les serveurs tiers de référence).
 *
 * Chantier I du plan de parité XML — les COMMENTAIRES se replient
 * AUSSI : un commentaire MULTI-LIGNES refermé (`<!--\n…-->`) est une
 * plage pliable (le DOM porte ses plages légères — elles n'entrent
 * jamais dans la structure). Un commentaire MONO-LIGNE ne se plie
 * JAMAIS (rien à replier) ; un commentaire NON REFERMÉ (frappe en
 * cours) non plus (la fin du pli ne serait pas prouvée).
 *
 * Tolérance (X1) : un document vide/malformé rend une liste VIDE
 * (jamais d'exception) ; les auto-fermantes et les éléments en édition
 * ne produisent RIEN (pas de fermante à replier) ; les fermantes
 * implicites de reprise (XP14 — le DOM porte leur plage) se plient
 * comme les explicites.
 */
internal object PlisDocumentXml {
    /**
     * Plages pliables du document (texte [texte] — le test des
     * commentaires multi-lignes s'y lit), en ORDRE DU DOCUMENT
     * (l'ouvrante précède ses enfants, chaque fermeture clôt sa
     * propre plage — les plis de commentaires s'y entrelacent par
     * offset).
     */
    internal fun since(
        document: DocumentXml,
        text: CharSequence,
    ): List<RangePliableXml> {
        val ranges = mutableListOf<RangePliableXml>()
        document.roots.forEach { root -> visit(root, ranges) }
        // Chantier I : les commentaires MULTI-LIGNES refermés.
        for (comment in document.comments) {
            val estReferme = comment.end - comment.start >= 5 &&
                text.startsWith("-->", comment.end - 3)
            val estMultiligne = text.subSequence(comment.start, comment.end).contains('\n')
            if (estReferme && estMultiligne) {
                ranges += RangePliableXml(comment.start, comment.end)
            }
        }
        return ranges.sortedBy { it.start }
    }

    /** Marche récursive : l'élément d'abord, ses enfants ensuite. */
    private fun visit(
        element: XmlElement,
        ranges: MutableList<RangePliableXml>,
    ) {
        element.rangeClosing?.let { closing ->
            ranges += RangePliableXml(element.rangeOpening.start, closing.end)
        }
        element.children.forEach { child -> visit(child, ranges) }
    }
}
