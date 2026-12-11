package jo.forge.lsp.engine.xml.completion

import jo.forge.lsp.engine.xml.api.KindCompletionXml
import jo.forge.lsp.engine.xml.api.ProposalCompletionXml
import jo.forge.lsp.engine.xml.context.Context

/**
 * Complétion du MANIFESTE (chantier D du plan de parité XML) — le
 * catalogue CURÉ par table : les BALISES enfants admissibles du
 * parent (jamais une balise interdite — le négatif fait foi), les
 * ATTRIBUTS de la balise, et les VALEURS FERMÉES connues
 * (`android:exported` → true|false — la même épreuve que le chantier
 * B : l'ensemble fermé sert la complétion de valeur).
 *
 * Conservatoire (X4) : une balise INCONNUE du catalogue ne propose
 * RIEN (ni enfants, ni attributs) ; en racine de document, seule la
 * balise racine `manifest` se propose.
 */
internal object CompletionManifesteXml {
    /**
     * Complétion du NOM DE BALISE : les enfants ADMISSIBLES du parent
     * (le parent `null` = racine du document → `manifest` seul).
     */
    internal fun balises(context: Context.NameOfBalise): List<ProposalCompletionXml> {
        val prefix = context.prefixTape
        val candidates =
            if (context.parent == null) {
                CatalogueManifeste.RACINES
            } else {
                CatalogueManifeste.BALISES[context.parent.name]?.enfants ?: return emptyList()
            }
        return candidates
            .filter { name -> prefix.isEmpty() || name.startsWith(prefix) }
            .map { name ->
                ProposalCompletionXml(
                    label = name,
                    kind = KindCompletionXml.BALISE,
                    detail = detailOfBalise(name),
                    textTri = RankingXml.keyTri(RankingXml.rankBalise(name), name),
                )
            }.sortedBy { it.textTri }
    }

    /**
     * Complétion du NOM D'ATTRIBUT : la table de la balise (les
     * déclarations `xmlns:` en frappe restent servies par la liste
     * générique).
     */
    internal fun attributes(context: Context.NameAttribute): List<ProposalCompletionXml> {
        val prefix = context.prefixTape
        if (CompletionXml.frappeOfDeclarationXmlns(prefix)) {
            return CompletionXml.attributesXmlns(prefix)
        }
        val element = context.element ?: return emptyList()
        val balise = CatalogueManifeste.BALISES[element.name] ?: return emptyList()
        return balise.attributs.keys
            .filter { name -> CompletionXml.mappingPrefix(prefix, name) }
            .map { name ->
                ProposalCompletionXml(
                    label = name,
                    kind = KindCompletionXml.ATTRIBUTE,
                    detail = balise.attributs.getValue(name).take(RankingXml.PREVIEW_VALUES)
                        .joinToString("|").let { valeurs ->
                            if (valeurs.isEmpty()) null else "enum: $valeurs"
                        },
                    textTri = RankingXml.keyTri(RankingXml.rankAttribute(name), name),
                )
            }.sortedBy { it.textTri }
    }

    /**
     * Complétion de VALEUR : l'ensemble FERMÉ de l'attribut (la table
     * curée — `android:exported` → true|false) ; sans ensemble fermé :
     * liste VIDE (une valeur libre ne se devine pas).
     */
    internal fun values(context: Context.Value): List<ProposalCompletionXml> {
        val element = context.element ?: return emptyList()
        val fermes =
            CatalogueManifeste.BALISES[element.name]?.attributs?.get(context.attribute)
                ?: return emptyList()
        return fermes
            .filter { value -> context.prefixTape.isEmpty() || value.startsWith(context.prefixTape) }
            .map { value ->
                ProposalCompletionXml(
                    label = value,
                    kind = KindCompletionXml.ENTRY_VALUES,
                    detail = null,
                    textTri = RankingXml.keyTri(RankingXml.RANK_VALUE, value),
                )
            }.sortedBy { it.textTri }
    }

    /** Le détail d'une balise du manifeste (ses enfants admissibles). */
    private fun detailOfBalise(name: String): String {
        val enfants = CatalogueManifeste.BALISES[name]?.enfants ?: return ""
        return if (enfants.isEmpty()) {
            "manifest — feuille"
        } else {
            "manifest — enfants : ${enfants.joinToString("|")}"
        }
    }
}
