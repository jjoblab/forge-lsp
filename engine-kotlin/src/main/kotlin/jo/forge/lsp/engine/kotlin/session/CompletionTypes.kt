// forge-lsp — le régime de RÉFÉRENCE DE TYPE (chantier H4 du plan de
// parité Kotlin — docs/plan-parite-kotlin.md §5-H4). Code NEUF jjoblab
// (clean-room) : une POSITION DE TYPE n'attend qu'un TYPE — le type
// écrit d'une déclaration (`val x: Str|`), l'entrée d'une liste de
// supertypes (`class C : Bas|`), l'opérande d'un `is`/`as` écrit, un
// argument de générique (`Array<Lis|`). Le régime propose DES TYPES
// SEULES : jamais de locales, jamais d'appelables, jamais de mots-clés —
// la référence de l'atelier y ouvre son panneau de types, nous en
// faisons un GENRE À PART du protocole.
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.NatureProposalKotlin
import jo.forge.lsp.engine.kotlin.api.ProposalKotlin
import jo.forge.lsp.engine.kotlin.parse.kt.KtFile
import jo.forge.lsp.engine.kotlin.resolve.KindMemberInherited
import jo.forge.lsp.engine.kotlin.resolve.KindTypeProject
import jo.forge.lsp.engine.kotlin.resolve.StackThis
import jo.forge.lsp.engine.kotlin.resolve.UniversPreuves
import jo.forge.lsp.engine.kotlin.resolve.ViewJvmMembers
import jo.forge.lsp.engine.kotlin.index.ViewCallables

/**
 * Le régime de RÉFÉRENCE DE TYPE (chantier H4) : les sources, dans
 * l'ordre de rencontre —
 *
 *  1. les TYPES IMBRIQUÉS de la pile des this (`Outer|` propose `Inner`
 *     quand `Outer` englobe le caret) ;
 *  2. les TYPES DU PROJET (nom simple, la nature fine lue du modèle) ;
 *  3. le CATALOGUE KP8 (types bien connus des paquets par défaut — à
 *     préfixe VIDE la source se BORNE, l'ordre alphabétique
 *     déterministe, miroir du régime de nom) ;
 *  4. les TYPES DU CLASSPATH par préfixe (auto-import : FQCN en détail
 *     et en import éditable — jamais à préfixe vide, jamais
 *     l'avalanche).
 *
 * Les bornes conservatrices D3 : une source absente se tait ; le
 * préfixe filtre à la pose ; RIEN d'autre ne se propose (ni locale, ni
 * appelable, ni mot-clé — une position de type n'attend pas ça).
 */
internal object CompletionTypes {

    /** La limite des types du classpath par préfixe (miroir du régime de nom). */
    private const val LIMIT_INDEX: Int = 24

    /** La borne du catalogue KP8 à préfixe VIDE (l'honnêteté du plafond). */
    private const val LIMIT_CATALOG_VIDE: Int = 80

    /**
     * Collecte les propositions de TYPES au point.
     *
     * @param arbre l'arbre du document ;
     * @param univers l'univers des preuves (document + scan + index) ;
     * @param pile la pile des this au caret (les types imbriqués y vivent) ;
     * @param deplacement l'offset du caret ;
     * @param index la vue des appelables (`null` = guichet muet) ;
     * @param vueJvm la vue JVM (`null` = pas d'annuaire de types) ;
     * @return les propositions de types (non filtrées par plafond — le
     * pipeline arrange) ; liste vide sans sources.
     */
    internal fun collect(
        tree: KtFile,
        univers: UniversPreuves,
        stack: StackThis,
        move: Int,
        index: ViewCallables?,
        viewJvm: ViewJvmMembers?,
    ): List<ProposalKotlin> {
        val prefix = CompletionContexts.prefixAuPoint(tree.node, move)
        val proposals = LinkedHashMap<String, ProposalKotlin>()

        // C3 — les FQCN DÉJÀ EN PORTÉE : les directives d'import écrites
        // et le paquet du document décident du coût d'acceptation.
        val importedPaths = tree.imports()
            .mapNotNull { it.nameQualifie() }
            .toSet()

        fun place(label: String, nature: NatureProposalKotlin, detail: String? = null, fqcnImport: String? = null) {
            if (label.isEmpty() || label in proposals) return
            if (prefix.isNotEmpty() && !label.startsWith(prefix, ignoreCase = true)) return
            val candidatePackage = fqcnImport?.substringBeforeLast('.')
            val defaultImported = candidatePackage != null && (
                candidatePackage == "kotlin" || candidatePackage.startsWith("kotlin.") ||
                    candidatePackage == "java.lang" || candidatePackage.startsWith("java.lang.")
                )
            proposals[label] = ProposalKotlin(
                label = label,
                nature = nature,
                detail = detail,
                fqcnImport = fqcnImport,
                inScope = fqcnImport == null ||
                    fqcnImport in importedPaths ||
                    candidatePackage == univers.pkg ||
                    defaultImported,
            )
        }

        // 1. Les types IMBRIQUÉS de la pile des this.
        for (member in stack.membersDetaillesSomeCouches) {
            if (member.kind == KindMemberInherited.TYPE_NESTED) {
                place(member.name, NatureProposalKotlin.CLASSE)
            }
        }

        // 2. Les types du projet (nom simple — la nature fine se lit du
        // modèle : interface, classe, objet, enum).
        for (nameSimple in univers.model.typesPerNameSimple()) {
            place(nameSimple, natureOfTypeProject(univers, nameSimple))
        }

        // 3. Le catalogue KP8 (borné à préfixe vide).
        val catalog = if (prefix.isEmpty()) {
            UniversPreuves.CATALOG_TYPES_DEFAUT.sorted().take(LIMIT_CATALOG_VIDE)
        } else {
            UniversPreuves.CATALOG_TYPES_DEFAUT
        }
        for (name in catalog) {
            place(name, NatureProposalKotlin.CLASSE)
        }

        // 4. Les types du classpath par préfixe (auto-import — jamais à
        // préfixe vide, l'avalanche n'y vit pas).
        if (prefix.isNotEmpty() && viewJvm != null) {
            for (fqcn in viewJvm.fqcnPerPrefix(prefix, LIMIT_INDEX)) {
                place(fqcn.substringAfterLast('.'), NatureProposalKotlin.CLASSE, fqcn, fqcn)
            }
        }

        return proposals.values.toList()
    }

    /** La NATURE d'un type du projet par nom simple (miroir du régime de nom). */
    private fun natureOfTypeProject(univers: UniversPreuves, nameSimple: String): NatureProposalKotlin {
        val type = univers.typeProjectOfNameEcrit(nameSimple) ?: return NatureProposalKotlin.CLASSE
        return if (type.kind == KindTypeProject.INTERFACE) {
            NatureProposalKotlin.INTERFACE
        } else {
            NatureProposalKotlin.CLASSE
        }
    }
}
