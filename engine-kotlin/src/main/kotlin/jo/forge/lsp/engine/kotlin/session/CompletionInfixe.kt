// CodeIDE — complétion INFIXE (module :kotlin, chantier H3 du plan de
// parité Kotlin — docs/plan-parite-kotlin.md §5-H3 : « complétion INFIXE
// à un opérateur binaire »). Code NEUF jjoblab (clean-room).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.NatureProposalKotlin
import jo.forge.lsp.engine.kotlin.api.ProposalKotlin
import jo.forge.lsp.engine.kotlin.parse.kt.KtFile
import jo.forge.lsp.engine.kotlin.resolve.MarcheTypee
import jo.forge.lsp.engine.kotlin.resolve.StackThis
import jo.forge.lsp.engine.kotlin.resolve.TypeValue
import jo.forge.lsp.engine.kotlin.resolve.TypingBound
import jo.forge.lsp.engine.kotlin.resolve.UniversPreuves

/**
 * Le régime INFIX du pipeline (chantier H3 du plan de parité Kotlin) : le
 * caret vit dans le SEGMENT OPÉRATEUR d'une expression binaire NOMMÉE
 * (`1 sh|`, `recepteur un|` — l'opération écrite est un IDENTIFIEUR, la
 * classification de [CompletionContexts] l'a prouvé). La position attend
 * un OPÉRATEUR : le régime propose
 *
 *  1. les EXTENSIONS INFIXES DU PROJET sur le récepteur TYPÉ (le
 *     modificateur `infix` ÉCRIT fait foi — le modèle du projet le porte,
 *     jamais inféré) ;
 *  2. les EXTENSIONS INFIXES DE L'INDEX (classpath) sur le récepteur et
 *     sa chaîne de supertypes (le drapeau `infix` lu des métadonnées) ;
 *  3. les MOTS-CLÉS OPÉRATEURS BINAIRES du langage (`in`, `is`, `as` —
 *     les trois continuations binaires d'une expression : `1 in
 *     liste`, `x is Type`, `e as Type`).
 *
 * Le régime est CONSERVATEUR : un récepteur non typable rend une liste
 * VIDE honnête (D3) ; une extension NON infixée ne se propose jamais (le
 * point d'appel exige `infix`) ; les locales, types et modèles vivants ne
 * se proposent pas (la position n'attend pas une expression — le mot-clé
 * opérateur seul la complète). Le préfixe filtre À LA COLLECTE (miroir
 * du régime de type du chantier H4 — l'espace est borné par le récepteur).
 */
internal object CompletionInfixe {

    /**
     * Les mots-clés OPÉRATEURS BINAIRES du langage — les continuations
     * d'une expression par MOT-CLÉ (les opérateurs non identifiés de la
     * grammaire : `in`, `is`, `as`) ; le préfixe filtre à la pose.
     */
    private val WORDS_KEYS_OPERATEURS: List<String> = listOf("as", "in", "is")

    /**
     * CHANTIER H6 — la garde anti-déluge POUSSÉE dans la requête
     * d'index : elle COUVRE le plafond du régime (le membre — l'espace
     * infixe est né court, le total rendu reste la vérité).
     */
    private const val LIMIT_QUERY: Int = jo.forge.lsp.engine.kotlin.api.ArrangementListKotlin.LIMIT_MEMBER

    /**
     * Collecte les propositions du régime INFIX au point.
     *
     * @param arbre l'arbre du document ;
     * @param univers l'univers des preuves (modèle + index) ;
     * @param liaison la liaison de la région porteuse ;
     * @param pile la pile des this au caret ;
     * @param deplacement l'offset du caret (dans le segment opérateur) ;
     * @return les propositions de la position (préfixe filtré) ; liste
     * vide sans récepteur typable — jamais d'exception.
     */
    internal fun collect(
        tree: KtFile,
        univers: UniversPreuves,
        link: MarcheTypee.Link,
        stack: StackThis,
        move: Int,
    ): List<ProposalKotlin> {
        // La binaire NOMMÉE du segment (la classification l'a prouvée —
        // le régime la RELIT : la matière du typage y vit).
        val binaire = CompletionContexts.expressionBinaireNominee(tree.node, move) ?: return emptyList()
        val receiver = CompletionContexts.operandeGauche(binaire) ?: return emptyList()
        val prefix = CompletionContexts.prefixAuPoint(tree.node, move)

        // Le récepteur TYPÉ (miroir du sélecteur membre — l'opérande
        // gauche se type par la liaison, les littéraux par leur famille).
        val typeReceiver = TypingBound.typeOfLexpression(receiver, univers, link, stack)
            ?: return emptyList()
        val fqcn = when (typeReceiver) {
            is TypeValue.Project -> typeReceiver.type.fqcn
            is TypeValue.Jvm -> typeReceiver.fqcn
        }

        val proposals = LinkedHashMap<String, ProposalKotlin>()

        fun place(
            name: String,
            nature: NatureProposalKotlin,
            detail: String? = null,
            poidsAppelable: Int = 0,
        ) {
            if (name.isEmpty() || name in proposals) return
            if (prefix.isNotEmpty() && !name.startsWith(prefix, ignoreCase = true)) return
            proposals[name] = ProposalKotlin(
                label = name,
                nature = nature,
                detail = detail,
                poidsAppelable = poidsAppelable,
            )
        }

        // 1. Les extensions INFIXES du PROJET sur le récepteur exact (le
        // modificateur `infix` écrit fait foi) — CHANTIER C1 : le projet
        // (poids 1) précède la bibliothèque (poids 2).
        for (extension in univers.model.extensionsOn(fqcn)) {
            if (!extension.isInfix) continue
            place(extension.name, NatureProposalKotlin.FUNCTION, extension.typeResultNomme, poidsAppelable = 1)
        }

        // 2. Les extensions INFIXES de l'INDEX — CHANTIER H6 : le PRÉFIXE
        // et la garde anti-déluge POUSSÉS dans la requête (récepteur ET
        // préfixe, les DEUX dimensions filtrées — recherche binaire par
        // maillon de la chaîne, plus de filtrage après lecture) ;
        // récepteur exact + supertypes (`kotlin.Int` y porte `until` et
        // `downTo` ; les infixées MEMBRES (`shl`, `shr`) ne se proposent
        // PAS ici : la position d'opérateur écrit attend un IDENTIFIEUR,
        // les membres vivent au sélecteur pointé, jamais un faux positif).
        for (extension in univers.extensionsInfixesOn(fqcn, prefix, LIMIT_QUERY)) {
            place(extension.name, NatureProposalKotlin.FUNCTION, extension.typeResult, poidsAppelable = 2)
        }

        // 3. Les mots-clés OPÉRATEURS BINAIRES (`in`, `is`, `as`) — la
        // position les admet après toute expression complète.
        for (word in WORDS_KEYS_OPERATEURS) {
            place(word, NatureProposalKotlin.WORD_KEY)
        }

        return proposals.values.toList()
    }
}
