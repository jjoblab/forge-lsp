package jo.forge.lsp.engine.xml.format

import jo.forge.lsp.engine.xml.api.EditXml
import jo.forge.lsp.engine.xml.parse.DocumentXml
import jo.forge.lsp.engine.xml.parse.XmlAttribute
import jo.forge.lsp.engine.xml.parse.XmlElement
import jo.forge.lsp.engine.xml.rules.KindDocument

/**
 * La RÉ-ORGANISATION Android Studio du document (chantier C du plan de
 * parité XML — le plus grand écart VISIBLE d'avant : le formateur ne
 * faisait que RÉ-INDENTER). TROIS passes émettent des éditions NEUTRES
 * (décalages du texte ORIGINAL, jamais superposées, jamais hors plage) :
 *
 * - **L'ORDRE CANONIQUE des attributs** (tous genres) : `xmlns:android`
 *   > autres `xmlns` > `android:id` > `android:name` > `name` > `style`
 *   > non-préfixés > `layout_width` > `layout_height` > `layout_*` >
 *   `width`/`height` > `android:*` > reste — un ÉCHANGE des PAIRES
 *   `nom="valeur"` (le texte de la paire voyage ENTIER : le contenu
 *   des valeurs n'est JAMAIS retouché), tri STABLE (les ex-æquo
 *   gardent l'ordre du document) ;
 * - **LE RE-LIGNE** (un attribut par ligne selon le genre) : LAYOUT et
 *   MANIFEST toujours (dès DEUX attributs — chaque attribut vit sur SA
 *   propre ligne, la première comprise) ; VALUES seulement SI LONG
 *   (l'ouvrante dépasse [SEUIL_LONG] — l'entrée courte reste en ligne) ;
 *   les autres genres ne re-lignent pas (l'ordre seul s'applique) ;
 * - **LES BLOCS du MANIFEST** : une ligne VIDE entre enfants directs
 *   de `<manifest>`/`<application>` de GENRES différents (les blocs
 *   homonymes restent collés — deux `<activity>` voisines ne se
 *   séparent pas).
 *
 * Le contenu MIXTE est intouché : un séparateur qui porte du texte
 * (pas seulement du blanc) ne reçoit JAMAIS d'édition ; un élément sous
 * `xml:space="preserve"` (ou un ancêtre tel) est ÉVITÉ entièrement —
 * la ré-organisation déplacerait des espaces SIGNIFIANTS.
 *
 * La PLAGE est sacrée : seuls les éléments dont l'ouvrante ENTIÈRE vit
 * dans la plage sont ré-organisés, et toute édition reste DANS la
 * plage. Les éditions des trois passes sont DISJOINTES de la
 * ré-indentation ([FormatXml]) : elles vivent dans le CORPS des lignes
 * (paires, séparateurs), jamais dans le blanc de tête que la
 * ré-indentation possède.
 */
internal object ReorganisationXml {
    /** Une ouvrante de values ne re-ligne que SI LONG (caractères). */
    private const val SEUIL_LONG: Int = 100

    /**
     * Les éditions de ré-organisation de [document] (texte [texte],
     * genre [genre], [tailleIndentation] espaces par niveau) BORNÉES à
     * la plage [debutPlage, finPlage) — liste VIDE si rien à changer.
     */
    internal fun editer(
        document: DocumentXml,
        text: CharSequence,
        kind: KindDocument,
        tailleIndentation: Int,
        startRange: Int,
        endRange: Int,
    ): List<EditXml> {
        val edits = mutableListOf<EditXml>()
        val elements =
            document.roots
                .flatMap { listOf(it) + it.descendants() }
                .filter { element ->
                    element.rangeOpening.start >= startRange && element.rangeOpening.end <= endRange
                }
        for (element in elements) {
            if (enPreserve(element)) continue
            reordonner(element, text, edits)
            if (religne(kind, element)) {
                religner(element, text, tailleIndentation, edits)
            }
        }
        if (kind == KindDocument.MANIFEST) {
            blocs(elements, text, tailleIndentation, startRange, endRange, edits)
        }
        return edits
    }

    // ── L'ordre canonique ─────────────────────────────────────────

    /**
     * Le RANG canonique d'un attribut (l'ordre Android Studio — voir le
     * contrat de l'objet) ; les ex-æquo départagent par le tri STABLE.
     */
    private fun rank(attribute: XmlAttribute): Int {
        if (attribute.isXmlns) {
            return if (attribute.prefixDeclare == "android") 0 else 1
        }
        return when {
            attribute.name == "android:id" -> 2
            attribute.name == "android:name" -> 3
            attribute.prefix == null && attribute.name == "name" -> 4
            attribute.prefix == null && attribute.name == "style" -> 5
            attribute.prefix == null -> 6
            attribute.name == "android:layout_width" -> 7
            attribute.name == "android:layout_height" -> 8
            attribute.prefix == "android" && attribute.locale.startsWith("layout_") -> 9
            attribute.name == "android:width" || attribute.name == "android:height" -> 10
            attribute.prefix == "android" -> 11
            else -> 12
        }
    }

    /**
     * ÉCHANGE des paires `nom="valeur"` vers l'ordre canonique — le
     * texte de la paire cible voyage ENTIER (guillemets compris) à la
     * position écrite ; une paire identique à sa cible ne produit PAS
     * d'édition (jamais de bruit).
     */
    private fun reordonner(
        element: XmlElement,
        text: CharSequence,
        edits: MutableList<EditXml>,
    ) {
        val attributes = element.attributes
        if (attributes.size < 2) return
        val canoniques = attributes.sortedBy { rank(it) }
        if ((canoniques zip attributes).all { (a, b) -> a === b }) return
        for ((position, ecrit) in attributes.withIndex()) {
            val cible = canoniques[position]
            val texteCible = paire(text, cible)
            if (paire(text, ecrit) != texteCible) {
                edits.add(
                    EditXml(
                        start = ecrit.rangeName.start,
                        end = finDePaire(text, ecrit),
                        text = texteCible,
                    ),
                )
            }
        }
    }

    /** Le texte ENTIER d'une paire `nom="valeur"` (guillemets compris). */
    private fun paire(
        text: CharSequence,
        attribute: XmlAttribute,
    ): String {
        val (debut, fin) = spanOfPair(text, attribute)
        return text.substring(debut, fin)
    }

    /** La FIN d'une paire (après le guillemet fermant, ou le nom nu). */
    private fun finDePaire(
        text: CharSequence,
        attribute: XmlAttribute,
    ): Int {
        val range = attribute.rangeValue ?: return attribute.rangeName.end
        val quote = text.getOrNull(range.end)
        return if (quote == '"' || quote == '\'') range.end + 1 else range.end
    }

    // ── Le re-ligne (un attribut par ligne) ──────────────────────

    /** Le genre ré-ligne-t-il TOUJOURS ses attributs (dès deux) ? */
    private fun religne(
        kind: KindDocument,
        element: XmlElement,
    ): Boolean =
        when (kind) {
            KindDocument.LAYOUT, KindDocument.MANIFEST -> true
            // VALUES : seulement SI LONG — l'entrée courte reste en
            // ligne (IF_LONG de la référence).
            KindDocument.VALUES -> element.rangeOpening.end - element.rangeOpening.start > SEUIL_LONG
            else -> false
        }

    /**
     * Chaque attribut (le PREMIER compris) vit sur SA propre ligne :
     * un séparateur SANS saut de ligne est remplacé par un saut + le
     * retrait de l'attribut (un niveau SOUS sa balise) ; un séparateur
     * qui porte DÉJÀ un saut de ligne n'édite pas (la ré-indentation
     * possède le blanc de tête de cette ligne).
     */
    private fun religner(
        element: XmlElement,
        text: CharSequence,
        tailleIndentation: Int,
        edits: MutableList<EditXml>,
    ) {
        val attributes = element.attributes
        if (attributes.size < 2) return
        val retrait = " ".repeat((profondeur(element) + 1) * tailleIndentation)
        val frontieres = mutableListOf(element.rangeName.end)
        for (index in 1 until attributes.size) {
            frontieres.add(finDePaire(text, attributes[index - 1]))
        }
        for ((index, attribute) in attributes.withIndex()) {
            val debut = frontieres[index]
            val fin = attribute.rangeName.start
            if (debut >= fin) continue
            val separateur = text.substring(debut, fin)
            if (separateur.contains('\n')) continue
            edits.add(EditXml(start = debut, end = fin, text = "\n$retrait"))
        }
    }

    // ── Les blocs du manifest ─────────────────────────────────────

    /**
     * Une ligne VIDE entre enfants directs de `<manifest>`/
     * `<application>` de genres DIFFÉRENTS : le séparateur de blancs
     * reçoit UN saut de plus (jamais touché s'il porte du texte —
     * contenu mixte — ou si le blanc existe déjà).
     */
    private fun blocs(
        elements: List<XmlElement>,
        text: CharSequence,
        tailleIndentation: Int,
        startRange: Int,
        endRange: Int,
        edits: MutableList<EditXml>,
    ) {
        for (parent in elements) {
            if (parent.name != "manifest" && parent.name != "application") continue
            val enfants = parent.children
            for (index in 1 until enfants.size) {
                val precedent = enfants[index - 1]
                val next = enfants[index]
                if (precedent.name == next.name) continue
                val finPrecedent =
                    precedent.rangeClosing?.end ?: precedent.rangeOpening.end
                val debut = finPrecedent
                val fin = next.rangeOpening.start
                val separateur = text.substring(debut, fin)
                if (!separateur.isBlank()) continue
                if (separateur.count { it == '\n' } >= 2) continue
                if (debut < startRange || fin > endRange) continue
                val lineStart = separateur.lastIndexOf('\n').let { if (it < 0) -1 else debut + it + 1 }
                if (lineStart < 0) {
                    // Même ligne : le blanc ET le retrait du prochain
                    // (aucune ligne originale ne porte son blanc de
                    // tête — la ré-indentation n'y touchera pas).
                    val retrait = " ".repeat(profondeur(next) * tailleIndentation)
                    edits.add(EditXml(start = debut, end = fin, text = "\n\n$retrait"))
                } else {
                    edits.add(EditXml(start = debut, end = lineStart, text = "\n\n"))
                }
            }
        }
    }

    // ── Gardes ─────────────────────────────────────────────────────

    /**
     * L'élément vit-il sous un régime `xml:space="preserve"` (le sien
     * ou un ancêtre) ? — les espaces y sont SIGNIFIANTS : aucune
     * ré-organisation.
     */
    private fun enPreserve(element: XmlElement): Boolean {
        var courant: XmlElement? = element
        while (courant != null) {
            val preserve = courant.attributes.any { it.name == "xml:space" && it.value == "preserve" }
            if (preserve) return true
            courant = courant.parent
        }
        return false
    }

    /** Profondeur d'un élément (la racine du document est au niveau 0). */
    private fun profondeur(element: XmlElement): Int {
        var niveau = 0
        var courant = element.parent
        while (courant != null) {
            niveau += 1
            courant = courant.parent
        }
        return niveau
    }

    /** La paire `nom="valeur"` d'un attribut (bornes dans le texte). */
    private fun spanOfPair(
        text: CharSequence,
        attribute: XmlAttribute,
    ): Pair<Int, Int> = attribute.rangeName.start to finDePaire(text, attribute)
}
