package jo.forge.lsp.engine.xml.catalog

import jo.forge.lsp.engine.xml.parse.XmlElement

/**
 * PREUVE PARTAGÉE des attributs admissibles sur un élément (chantier B
 * du plan de parité XML) : le catalogue des styleables qui NOURRISSAIT
 * déjà la complétion d'attributs (XE2) devient la source UNIQUE de la
 * règle `xml.attributInconnu` — complétion et validation ne peuvent
 * plus diverger (ce que l'une propose, l'autre ne le signale pas, et
 * réciproquement).
 *
 * L'ensemble admissible d'un élément (les noms SANS préfixe) :
 * - les styleables de la CHAÎNE de super-classes de sa balise
 *   (`TextView` → `text`, `bufferType`… ; `View` → `background`…) ;
 * - les paramètres de mise en page du PARENT (sémantique Android :
 *   `layout_*` appartient au parent — styleables `<classe>_Layout`
 *   de la chaîne du parent + les universels du gonfleur) ; en racine,
 *   la chaîne du parent vaut `[ViewGroup]`.
 *
 * Sans preuve (chaîne inconnue, styleables absents) : les RÈGLES se
 * taisent (X4 conservatoire) ; la COMPLÉTION retombe sur `[View]`.
 */
internal object AttributsAdmissibles {
    /**
     * Styleables de mise en page TOUJOURS admissibles sur un élément de
     * layout : les paramètres du gonfleur (ViewGroup_Layout =
     * width/height, ViewGroup_MarginLayout = marges).
     */
    private val STYLEABLES_LAYOUT_UNIVERSAUX: List<String> =
        listOf("ViewGroup_Layout", "ViewGroup_MarginLayout")

    /**
     * Noms LOCAUX d'attributs admissibles sur [element] — styleables de
     * sa chaîne de classes + mise en page du PARENT (en racine : la
     * chaîne `[ViewGroup]`). Le catalogue absent rend l'ensemble VIDE
     * (la complétion n'a plus que `tools:`/`xmlns:` à servir).
     */
    internal fun on(
        element: XmlElement,
        catalog: CatalogPlateforme?,
    ): Set<String> {
        val names = LinkedHashSet<String>()
        for (classe in chainOf(element, catalog)) {
            catalog?.attributesOfStyleable(classe)?.forEach { names.add(it) }
        }
        val parent = element.parent
        val chainParent = if (parent != null) chainOf(parent, catalog) else listOf("ViewGroup")
        for (styleable in styleablesLayout(chainParent)) {
            catalog?.attributesOfStyleable(styleable)?.forEach { names.add(it) }
        }
        return names
    }

    /**
     * La preuve EXISTE-t-elle pour [element] (règle `xml.attributInconnu`
     * — chantier B) ? Oui ssi le catalogue EST là, la chaîne de classes
     * de sa balise est CONNUE et AU MOINS UN styleable de cette chaîne
     * porte des attributs — sans preuve, la règle se tait (jamais de
     * « attribut inconnu » sur une balise que le catalogue ne voit pas,
     * X4).
     */
    internal fun isProved(
        element: XmlElement,
        catalog: CatalogPlateforme?,
    ): Boolean {
        if (catalog == null) return false
        val chain = catalog.chainOf(element.name) ?: return false
        return chain.any { classe -> catalog.attributesOfStyleable(classe).isNotEmpty() }
    }

    /** Chaîne de classes (SIMPLES) d'un élément — [View] en repli. */
    private fun chainOf(
        element: XmlElement,
        catalog: CatalogPlateforme?,
    ): List<String> =
        if (catalog != null) {
            catalog.chainOf(element.name) ?: listOf("View")
        } else {
            listOf("View")
        }

    /** Styleables de mise en page de la chaîne du PARENT. */
    private fun styleablesLayout(chainParent: List<String>): List<String> {
        val styleables = mutableListOf<String>()
        styleables.addAll(STYLEABLES_LAYOUT_UNIVERSAUX)
        for (classe in chainParent) {
            styleables.add("${classe}_Layout")
        }
        return styleables
    }
}
