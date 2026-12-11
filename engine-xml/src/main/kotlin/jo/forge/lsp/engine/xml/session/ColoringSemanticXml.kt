package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.api.KindTokenSemanticXml
import jo.forge.lsp.engine.xml.api.TokenSemanticXml
import jo.forge.lsp.engine.xml.parse.DocumentXml
import jo.forge.lsp.engine.xml.parse.XmlElement
import jo.forge.lsp.engine.xml.resolution.ReferencesXml

/**
 * La coloration SÉMANTIQUE du document XML (chantier H du plan de
 * parité XML — miroir XML de la coloration Kotlin V-I2) : DEUX
 * légendes suffisent au XML, chacune classée par sa PREUVE —
 *
 * - **PRÉFIXE DE NAMESPACE** : la DÉCLARATION `xmlns:android="…"`
 *   (le nom ENTIER de l'attribut, modificateur `declaration`) et ses
 *   USAGES (la partie préfixe d'un attribut `android:…`, émise
 *   seulement pour un préfixe DÉCLARÉ dans le document — un préfixe
 *   non déclaré relève du diagnostic, pas d'une couleur) ;
 * - **RÉFÉRENCE DE RESSOURCE** : chaque `@type/nom`, `?attr/nom` et
 *   `@+id/…` d'une valeur d'attribut (le NOM visé — la machine
 *   [ReferencesXml.referenceSub]) ; `@+id/…` porte le modificateur
 *   `declaration` (il DÉCLARE l'identifiant).
 *
 * **Honnêtetés** : une valeur du LIEUR data-binding (`@{…}`) ne
 * jetonnise PAS (ce n'est pas une référence de ressource) ; les
 * attributs `xmlns` eux-mêmes ne portent PAS de jeton d'usage (ils
 * SONT la déclaration) ; un document cassé rend la PARTIE parsable
 * (le parseur tolérant rend toujours un arbre partiel — silence
 * honnête sur le reste, jamais une couleur fausse).
 */
internal object ColoringSemanticXml {
    /**
     * Calcule les jetons sémantiques du document — TRIÉS par offset
     * croissant, DÉDOUPLONNÉS par offset.
     */
    internal fun tokens(document: DocumentXml): List<TokenSemanticXml> {
        // Les préfixes DÉCLARÉS dans le document (les usages ne se
        // colorent que pour un préfixe déclaré — preuve minimale).
        val declares = mutableSetOf<String>()
        for (root in document.roots) {
            collecterDeclarations(root, declares)
        }
        val tokens = mutableListOf<TokenSemanticXml>()
        for (root in document.roots) {
            sonder(root, declares, tokens)
        }
        return tokens.sortedBy { it.offset }.distinctBy { it.offset }
    }

    /** Collecte les préfixes déclarés (`xmlns:xxx`). */
    private fun collecterDeclarations(
        element: XmlElement,
        declares: MutableSet<String>,
    ) {
        for (attribute in element.attributes) {
            attribute.prefixDeclare?.let { declares.add(it) }
        }
        element.children.forEach { collecterDeclarations(it, declares) }
    }

    /** Sonne un élément (récursivement) : déclarations, usages, références. */
    private fun sonder(
        element: XmlElement,
        declares: Set<String>,
        tokens: MutableList<TokenSemanticXml>,
    ) {
        for (attribute in element.attributes) {
            if (attribute.isXmlns) {
                // La DÉCLARATION : le nom ENTIER (`xmlns:android`).
                tokens.add(
                    TokenSemanticXml(
                        offset = attribute.rangeName.start,
                        length = attribute.rangeName.end - attribute.rangeName.start,
                        kind = KindTokenSemanticXml.NAMESPACE,
                        declaration = true,
                    ),
                )
                continue
            }
            // L'USAGE : la partie PRÉFIXE d'un attribut déclaré.
            val prefix = attribute.prefix
            if (prefix != null && prefix in declares) {
                tokens.add(
                    TokenSemanticXml(
                        offset = attribute.rangeName.start,
                        length = prefix.length,
                        kind = KindTokenSemanticXml.NAMESPACE,
                        declaration = false,
                    ),
                )
            }
            // Les RÉFÉRENCES de la valeur : chaque forme @/? par la
            // machine de résolution (la plage rendue est celle du NOM).
            val value = attribute.value ?: continue
            val range = attribute.rangeValue ?: continue
            var curseur = 0
            while (curseur < value.length) {
                val c = value[curseur]
                if (c == '@' || c == '?') {
                    val reference = ReferencesXml.referenceSub(value, curseur, range)
                    if (reference != null) {
                        tokens.add(
                            TokenSemanticXml(
                                offset = reference.rangeName.start,
                                length = reference.rangeName.end - reference.rangeName.start,
                                kind = KindTokenSemanticXml.RESOURCE,
                                declaration = reference.declaring,
                            ),
                        )
                        // Suite : après le nom trouvé.
                        curseur = (reference.rangeName.end - range.start).coerceAtLeast(curseur + 1)
                    } else {
                        curseur += 1
                    }
                } else {
                    curseur += 1
                }
            }
        }
        element.children.forEach { sonder(it, declares, tokens) }
    }
}
