package jo.forge.lsp.engine.xml.rules

import jo.forge.lsp.engine.xml.api.CodesDiagnosticsXml
import jo.forge.lsp.engine.xml.api.DiagnosticXml
import jo.forge.lsp.engine.xml.api.SeverityXml
import jo.forge.lsp.engine.xml.catalog.AttributsAdmissibles
import jo.forge.lsp.engine.xml.catalog.CatalogPlateforme
import jo.forge.lsp.engine.xml.parse.DocumentXml
import jo.forge.lsp.engine.xml.parse.XmlElement

/**
 * La VALIDITÉ des attributs d'un LAYOUT (chantier B du plan de parité
 * XML — le plus grand écart de validation d'avant : un attribut inconnu
 * sur une balise connue et une valeur hors ensemble fermé passaient
 * SILENCIEUX). Deux règles cousues sur la même PREUVE — le catalogue
 * des styleables qui nourrit DÉJÀ la complétion
 * ([AttributsAdmissibles]) : ce que la complétion propose, la règle
 * l'accepte ; ce qu'elle ne propose pas, la règle le signale.
 *
 * - **B1 `xml.attributInconnu`** (AVERTISSEMENT) : un attribut préfixé
 *   `android:` absent des styleables de la chaîne de la balise — le
 *   correctif SUPPRIMER l'attribut vit dans [QuickfixesXml] ;
 * - **B2 `xml.valeurHorsEnsemble`** (AVERTISSEMENT) : une valeur
 *   LITTÉRALE hors ensemble FERMÉ de l'attribut (énumérations pures,
 *   fanions purs, booléens purs du registre) — le message liste les
 *   valeurs attendues (≤ 8).
 *
 * Couture CONSERVATRICE (X4) — sans preuve, SILENCE : catalogue absent,
 * balise inconnue du catalogue, chaîne sans styleable porteur,
 * attribut sans préfixe `android:` (`tools:`, `app:`, `xmlns:`, nus),
 * balise EN ÉDITION (le marqueur viendrait sous le curseur), valeur de
 * référence (`@…`, `?…`, `@{…}`) ou attribut au registre NON fermé
 * (un autre format déclaré — `dimension` + énumérations — accepte la
 * valeur littérale).
 */
internal object ReglesAttributs {
    /** Valeurs attendues listées dans le message de B2 (≤ 8). */
    private const val CAP_VALUES: Int = 8

    /**
     * Diagnostique les attributs d'un document LAYOUT — ordre du
     * parcours ; la SESSION trie par position.
     */
    internal fun diagnose(
        document: DocumentXml,
        catalog: CatalogPlateforme?,
    ): List<DiagnosticXml> {
        if (catalog == null) return emptyList()
        val diagnostics = mutableListOf<DiagnosticXml>()
        for (root in document.roots) {
            sonder(root, catalog, diagnostics)
        }
        return diagnostics
    }

    /** Sonne un élément (récursivement) : ses attributs sont éprouvés. */
    private fun sonder(
        element: XmlElement,
        catalog: CatalogPlateforme,
        diagnostics: MutableList<DiagnosticXml>,
    ) {
        // Garde : balise EN ÉDITION — le marqueur viendrait sous le
        // curseur (même décision que l'exemption de tailles).
        if (!element.enEdit && AttributsAdmissibles.isProved(element, catalog)) {
            val admissibles = AttributsAdmissibles.on(element, catalog)
            for (attribute in element.attributes) {
                // Seuls les attribut PRÉFIXÉS android: : `tools:`
                // (design-time), `app:` (bibliothèques), `xmlns:` et
                // les nus (style, layout) ne sont PAS prouvables par
                // le catalogue du framework.
                if (attribute.prefix != "android" || attribute.isXmlns) continue
                val locale = attribute.name.substringAfter(':')
                if (locale !in admissibles) {
                    diagnostics.add(
                        DiagnosticXml(
                            code = CodesDiagnosticsXml.ATTRIBUTE_UNKNOWN,
                            severity = SeverityXml.WARNING,
                            message =
                                "attribut « ${attribute.name} » inconnu sur « ${element.name} » " +
                                    "(styleables de la chaîne de classes)",
                            start = attribute.rangeName.start,
                            end = attribute.rangeName.end,
                        ),
                    )
                    // Pas de second marqueur sur un attribut déjà
                    // inconnu : la valeur n'a pas de preuve.
                    continue
                }
                sondeValue(attribute, locale, catalog, diagnostics)
            }
        }
        for (child in element.children) {
            sonder(child, catalog, diagnostics)
        }
    }

    /**
     * L'ENSEMBLE FERMÉ d'un attribut du registre (énumérations pures,
     * fanions purs, booléens purs), `null` sinon — la PREUVE PARTAGÉE
     * de la règle `xml.valeurHorsEnsemble` (B2) et de l'AIDE DE
     * SIGNATURE (chantier E) : une seule définition fait foi.
     */
    internal fun ensembleFerme(attr: CatalogPlateforme.AttrCatalog): List<String>? =
        when {
            attr.enumerations.isNotEmpty() && attr.formats.all { it == "enum" } ->
                attr.enumerations

            attr.fanions.isNotEmpty() && attr.enumerations.isEmpty() &&
                attr.formats.all { it == "flag" } ->
                attr.fanions

            attr.formats == setOf("boolean") -> listOf("true", "false")

            else -> null
        }

    /**
     * B2 : la VALEUR littérale de l'attribut est-elle dans son
     * ensemble FERMÉ (énumérations pures, fanions purs, booléens
     * purs) ? — un registre NON fermé (un autre format déclaré :
     * `dimension` + énumérations de `layout_width`…) accepte la
     * valeur littérale : SILENCE (X4, jamais de faux positif).
     */
    private fun sondeValue(
        attribute: jo.forge.lsp.engine.xml.parse.XmlAttribute,
        locale: String,
        catalog: CatalogPlateforme,
        diagnostics: MutableList<DiagnosticXml>,
    ) {
        val value = attribute.value ?: return
        if (value.isEmpty() || isValueOfReference(value)) return
        val attr = catalog.attributes[locale] ?: return
        // L'ensemble fermé ET sa sémantique (combinaison `|` pour les
        // fanions purs) — chaque branche est une preuve DISTINCTE.
        val expected =
            ensembleFerme(attr)
                ?: return
        val combination = attr.fanions.isNotEmpty() && attr.enumerations.isEmpty()
        val legal =
            if (combination) {
                // Fanions COMBINABLES : chaque morceau (séparateur
                // `|`) doit être un fanion déclaré.
                value.split('|').all { it.trim() in expected }
            } else {
                value in expected
            }
        if (!legal) {
            diagnostics.add(
                DiagnosticXml(
                    code = CodesDiagnosticsXml.VALUE_OUT_OF_SET,
                    severity = SeverityXml.WARNING,
                    message =
                        "valeur « $value » hors ensemble de « ${attribute.name} » — " +
                            "attendu : ${expected.take(CAP_VALUES).joinToString(" | ")}",
                    start = attribute.rangeValue?.start ?: attribute.rangeName.start,
                    end = attribute.rangeValue?.end ?: attribute.rangeName.end,
                ),
            )
        }
    }

    /** Valeur de référence (ressource `@…`, thème `?…`, lieur `@{…}`). */
    private fun isValueOfReference(value: String): Boolean =
        value.startsWith("@") || value.startsWith("?") || value.contains("@{")
}
