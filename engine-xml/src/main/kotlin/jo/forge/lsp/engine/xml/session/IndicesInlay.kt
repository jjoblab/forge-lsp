package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.api.CAP_APERCU_INLAY
import jo.forge.lsp.engine.xml.api.InlayHintXml
import jo.forge.lsp.engine.xml.parse.DocumentXml
import jo.forge.lsp.engine.xml.parse.XmlElement
import jo.forge.lsp.engine.xml.resolution.ReferencesXml
import jo.forge.lsp.engine.xml.resources.IndexResources

/**
 * Les INDICES INLAY du document XML (chantier E du plan de parité XML)
 * : l'APERÇU de la valeur RÉSOLUE d'une référence `@type/nom` —
 * l'INDEX porte la valeur littérale des entrées values PURES
 * (`<string name="x">Salut</string>`), l'aperçu s'ancre APRÈS le
 * guillemet fermant (≤ [CAP_APERCU_INLAY] caractères).
 *
 * Honnêtetés (X4) : une référence FRAMEWORK ne s'aperçoit PAS (sa
 * valeur vit dans la plateforme, pas dans l'index) ; une entrée à
 * ENFANTS (`<plurals>`, `<style>`) ne porte pas de littéral unique ;
 * une référence non résolue ne montre RIEN (on n'invente jamais la
 * valeur).
 */
internal object IndicesInlay {
    /** Les indices inlay du document, en ORDRE DU DOCUMENT. */
    internal fun since(
        document: DocumentXml,
        text: CharSequence,
        index: IndexResources,
    ): List<InlayHintXml> {
        val indices = mutableListOf<InlayHintXml>()
        for (root in document.roots) {
            sonder(root, text, index, indices)
        }
        return indices.distinctBy { it.offset to it.label }
    }

    /** Sonne un élément (récursivement) : ses valeurs de référence. */
    private fun sonder(
        element: XmlElement,
        text: CharSequence,
        index: IndexResources,
        indices: MutableList<InlayHintXml>,
    ) {
        for (attribute in element.attributes) {
            val value = attribute.value ?: continue
            val range = attribute.rangeValue ?: continue
            // L'ANCRE : juste APRÈS le guillemet fermant (ou la fin de
            // valeur d'une frappe non refermée).
            val anchor =
                if (text.getOrNull(range.end) == '"' || text.getOrNull(range.end) == '\'') {
                    range.end + 1
                } else {
                    range.end
                }
            var cursor = 0
            while (cursor < value.length) {
                val c = value[cursor]
                if (c == '@' || c == '?') {
                    val reference = ReferencesXml.referenceSub(value, cursor, range)
                    if (reference != null) {
                        if (!reference.framework) {
                            val literal =
                                index.resolve(reference.type, reference.name)?.value
                            if (literal != null) {
                                indices.add(InlayHintXml(anchor, apercu(literal)))
                            }
                        }
                        cursor = (reference.rangeName.end - range.start).coerceAtLeast(cursor + 1)
                    } else {
                        cursor += 1
                    }
                } else {
                    cursor += 1
                }
            }
        }
        element.children.forEach { sonder(it, text, index, indices) }
    }

    /** L'aperçu borné : ≤ 30 caractères, tronqué honnêtement. */
    private fun apercu(literal: String): String =
        if (literal.length <= CAP_APERCU_INLAY) {
            literal
        } else {
            literal.take(CAP_APERCU_INLAY - 1) + "…"
        }
}
