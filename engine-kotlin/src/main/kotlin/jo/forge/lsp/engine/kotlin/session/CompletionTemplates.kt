// forge-lsp — les MODÈLES VIVANTS (chantier H5 du plan de parité Kotlin —
// docs/plan-parite-kotlin.md §5-H5). Code NEUF jjoblab (clean-room) :
// les squelettes de frappe de la référence de l'atelier — `fun`, `main`,
// `ifn`, `inn` — naissent dans le régime de nom comme des propositions à
// INSERTION MULTI-LIGNES (le format snippet LSP : `$0` y marque le
// caret). Un modèle vit au JEU DE SA POSITION (miroir des mots-clés du
// chantier D — la grammaire seule décide) et OMBRE le mot-clé nu de son
// libellé : accepter `fun` rend le SQUELETTE, le nom y attend le caret.
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.NatureProposalKotlin
import jo.forge.lsp.engine.kotlin.api.ProposalKotlin
import jo.forge.lsp.engine.kotlin.session.CompletionKeywords.Position

/**
 * Les MODÈLES VIVANTS du régime de nom (chantier H5) : la table des
 * squelettes par position de grammaire — la même discipline que les
 * mots-clés du chantier D, avec l'INSERTION qui change (un squelette
 * multi-lignes où `$0` marque le caret, l'hôte insère au format snippet
 * LSP).
 *
 * Les bornes conservatrices D3 : un modèle ne se propose QUE si son
 * libellé répond au préfixe frappé et QUE dans son jeu de positions —
 * `main` vit au premier niveau, `ifn`/`inn` dans les instructions et
 * les expressions, `fun` partout où une déclaration est légale.
 */
internal object CompletionTemplates {

    /**
     * Un modèle vivant : un libellé déclencheur, une insertion snippet et
     * le jeu de positions où le déclencheur vit.
     *
     * @property label le DÉCLENCHEUR (le préfixe frappé le filtre) ;
     * @property insertion le squelette INSÉRÉ (`$0` marque le caret
     * final — le format snippet LSP voyage dans `textInsertion`) ;
     * @property positions les positions de grammaire du déclencheur.
     */
    private class Template internal constructor(
        internal val label: String,
        internal val insertion: String,
        internal val positions: Set<Position>,
    )

    /** La table des modèles vivants (l'ordre de pose suit la table). */
    private val TEMPLATES: List<Template> = listOf(
        // Le squelette de FONCTION — le déclencheur `fun` ombre le
        // mot-clé nu : accepter rend le nom, les parenthèses et le corps.
        Template(
            label = "fun",
            insertion = "fun \$0() {\n\n}",
            positions = setOf(Position.TOP_LEVEL, Position.CLASS_BODY, Position.STATEMENT),
        ),
        // Le point d'entrée — `main` vit au PREMIER NIVEAU seul (un
        // main local n'existe pas).
        Template(
            label = "main",
            insertion = "fun main() {\n    \$0\n}",
            positions = setOf(Position.TOP_LEVEL),
        ),
        // La garde de nullité — `ifn` (si NUL) et `inn` (si NON NUL)
        // vivent dans les instructions et les expressions.
        Template(
            label = "ifn",
            insertion = "if (\$0 == null) {\n\n}",
            positions = setOf(Position.STATEMENT, Position.EXPRESSION),
        ),
        Template(
            label = "inn",
            insertion = "if (\$0 != null) {\n\n}",
            positions = setOf(Position.STATEMENT, Position.EXPRESSION),
        ),
    )

    /**
     * Pose les modèles vivants du point dans la table des propositions
     * (AVANT les mots-clés — le modèle OMBRE le mot-clé nu de son
     * libellé : le premier posé gagne).
     *
     * @param arbre l'arbre du document ;
     * @param deplacement l'offset du caret ;
     * @param prefixe le préfixe frappé (le déclencheur y répond) ;
     * @param proposals la table des propositions (le premier posé
     * gagne — le modèle passe avant le mot-clé).
     */
    internal fun place(
        tree: jo.forge.lsp.engine.kotlin.parse.kt.KtFile,
        move: Int,
        prefix: String,
        proposals: LinkedHashMap<String, ProposalKotlin>,
    ) {
        val position = CompletionKeywords.positionAt(tree, move)
        for (template in TEMPLATES) {
            if (position !in template.positions) continue
            if (prefix.isNotEmpty() && !template.label.startsWith(prefix, ignoreCase = true)) continue
            if (template.label in proposals) continue
            proposals[template.label] = ProposalKotlin(
                label = template.label,
                nature = NatureProposalKotlin.WORD_KEY,
                textInsertion = template.insertion,
            )
        }
    }
}
