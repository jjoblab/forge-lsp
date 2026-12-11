// forge-lsp — diagnostics de FLUX DE CONTRÔLE (chantier B4 du plan de
// parité Kotlin — docs/plan-parite-kotlin.md §5-B4). Code NEUF jjoblab
// (clean-room) : `kt.uninitializedVariable` et
// `kt.breakOrContinueOutsideLoop` — les deux codes par l'arbre de la
// région propre (position et imbrication seules : aucune inférence de
// types). La discipline « preuve ou silence » (D3) gouverne chaque
// borne : un nom qui pourrait lier un MEMBRE ou un sommet du document
// reste muet, un `break` étiqueté (cible de bloc étiqueté légale)
// reste muet.
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.DiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.SeverityKotlin
import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.kt.KtFile
import jo.forge.lsp.engine.kotlin.parse.kt.RangeText
import org.jetbrains.kotlin.kmp.lexer.KtTokens
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * La passe FLUX DE CONTRÔLE d'une région propre (pure — aucun état,
 * appelée sous verrou de lecture) : les deux familles du chantier B4.
 *
 * ## `kt.uninitializedVariable` — la locale lue avant sa déclaration
 *
 * La portée d'une locale couvre TOUT son bloc déclarant (la résolution
 * hisse le nom — seul le DROIT de lecture est positionnel) : une
 * référence qui précède TEXTUELLEMENT sa déclaration lit une variable
 * non initialisée. La preuve : le nom est déclaré PLUS TARD dans la
 * région par un conteneur qui ENGLEOBE la référence (bloc déclarant ou
 * lambda capturant), ET AUCUNE déclaration antérieure du même nom ne
 * vit dans la région, ET le nom n'est déclaré NULLE PART ailleurs dans
 * le document comme propriété de premier niveau ou MEMBRE de classe (la
 * référence lierait le membre — le silence est l'erreur de bon aloi).
 * Les paramètres de la fonction région et des `for` comptent comme
 * déclarés (les paramètres du for dès le nœud entier).
 *
 * ## `kt.breakOrContinueOutsideLoop` — le saut sans boucle
 *
 * Un `break`/`continue` (nœud BREAK/CONTINUE) hors de toute boucle
 * englobante (`for`/`while`/`do-while`) — la profondeur se RÉINITIALISE
 * aux frontières qui ne transmettent pas le saut : le littéral de
 * LAMBDA et la fonction LOCALE (un `break` de lambda ne vise JAMAIS la
 * boucle englobante). Un `break`/`continue` ÉTIQUETÉ reste MUET : sa
 * cible peut être un BLOC étiqueté légal (`run etiq@{ break@etiq }`).
 */
internal object DiagnosticsFlow {

    /**
     * Calcule les diagnostics de flux d'une région propre.
     *
     * @param region la déclaration propre visitée (fonction, propriété) ;
     * @param document le document ouvert (l'arbre du document entier —
     * la garde des noms membres/sommets s'y collecte) ;
     * @param diagnostics l'accumulateur des émissions.
     */
    internal fun verify(
        region: NodeTree,
        document: DocumentOpened,
        diagnostics: MutableList<DiagnosticKotlin>,
    ) {
        verifyUninitialized(region, document, diagnostics)
        verifyJumpOutsideLoop(region, diagnostics)
    }

    // ------------------------------------------------------------------
    // kt.uninitializedVariable — la locale lue avant sa déclaration.
    // ------------------------------------------------------------------

    /** Une locale de la région : son nom, sa position, son conteneur. */
    private class LocalDeclaration(
        internal val name: String,
        internal val position: Int,
        internal val container: NodeTree,
    )

    /**
     * La preuve d'INITIALISATION MANQUANTE : chaque référence dont le
     * nom se lie positionnellement à une déclaration POSTÉRIEURE.
     */
    private fun verifyUninitialized(
        region: NodeTree,
        document: DocumentOpened,
        diagnostics: MutableList<DiagnosticKotlin>,
    ) {
        // Les locales de la région : propriétés de bloc (conteneur =
        // le bloc) et paramètres de for (conteneur = le for entier —
        // la référence à l'intérieur y est après, hors de l'englobement
        // extérieur : silencieuse par construction).
        val locals = mutableListOf<LocalDeclaration>()
        fun collectLocals(node: NodeTree, parent: NodeTree?) {
            when (node.kind) {
                KtNodeTypes.PROPERTY -> {
                    if (parent != null && parent.kind == KtNodeTypes.BLOCK) {
                        nameTokenOf(node)?.let { name ->
                            locals.add(LocalDeclaration(name.text, node.start, parent))
                        }
                    }
                }
                KtNodeTypes.FOR -> {
                    val parameter = node.children.firstOrNull { it.kind == KtNodeTypes.VALUE_PARAMETER }
                    nameTokenOf(parameter ?: node)?.let { name ->
                        locals.add(LocalDeclaration(name.text, node.start, node))
                    }
                }
            }
            for (child in node.children) {
                collectLocals(child, node)
            }
        }
        collectLocals(region, null)
        if (locals.isEmpty()) return
        val localNames = locals.map { it.name }.toSet()

        // Les noms PARAMÈTRES de la région (déclarés d'entrée : ils
        // éteignent toute référence homonyme).
        val parameterNames = mutableSetOf<String>()
        for (list in childrenOfKindAll(region, KtNodeTypes.VALUE_PARAMETER_LIST)) {
            for (parameter in list.children.filter { it.kind == KtNodeTypes.VALUE_PARAMETER }) {
                nameTokenOf(parameter)?.let { parameterNames.add(it.text) }
            }
        }

        // La garde DU DOCUMENT : les noms déclarés HORS de la région
        // comme propriété de premier niveau ou MEMBRE de corps de classe
        // (la référence lierait la propriété — jamais un faux positif).
        val root = document.tree.node
        val declaredElsewhere = mutableSetOf<String>()
        fun collectElsewhere(node: NodeTree, parent: NodeTree?) {
            if (node.kind == KtNodeTypes.PROPERTY) {
                val topLevel = parent != null && (
                    parent === root ||
                        parent.kind == KtNodeTypes.SCRIPT ||
                        parent.kind == KtNodeTypes.CLASS_BODY
                    )
                if (topLevel && !containsRange(region, node)) {
                    nameTokenOf(node)?.let { declaredElsewhere.add(it.text) }
                }
            }
            for (child in node.children) {
                collectElsewhere(child, node)
            }
        }
        collectElsewhere(root, null)
        val candidates = localNames - parameterNames - declaredElsewhere
        if (candidates.isEmpty()) return

        // La marche des références : une référence PREND son nom dans la
        // région, le nom se lie à une locale POSTÉRIEURE dont le
        // conteneur englobe la référence, et AUCUNE déclaration
        // antérieure du nom ne vit dans la région.
        fun visitReferences(node: NodeTree) {
            if (node.kind == KtNodeTypes.REFERENCE_EXPRESSION && node.textCanonique in candidates) {
                val name = node.textCanonique
                val declaredBefore = locals.any { it.name == name && it.position < node.start }
                if (!declaredBefore) {
                    val later = locals.firstOrNull {
                        it.name == name &&
                            it.position > node.end &&
                            containsRange(it.container, node)
                    }
                    if (later != null) {
                        diagnostics.add(
                            DiagnosticKotlin(
                                code = CodeDiagnosticKotlin.VARIABLE_NOT_INITIALIZED,
                                severity = SeverityKotlin.ERROR,
                                range = RangeText(node.start, node.end),
                                message = "La variable « $name » est utilisée avant d'être " +
                                    "initialisée — sa déclaration vient plus bas",
                                tags = emptyList(),
                                informationsLiees = emptyList(),
                            ),
                        )
                    }
                }
            }
            node.children.forEach { visitReferences(it) }
        }
        visitReferences(region)
    }

    // ------------------------------------------------------------------
    // kt.breakOrContinueOutsideLoop — le saut sans boucle.
    // ------------------------------------------------------------------

    /**
     * La preuve de SAUT HORS BOUCLE : chaque `break`/`continue` dont la
     * PROFONDEUR de boucle est NULLE — la profondeur se réinitialise aux
     * frontières LAMBDA et FONCTION LOCALE (le saut ne se transmet pas),
     * un saut ÉTIQUETÉ reste muet (cible de bloc étiqueté légale).
     */
    private fun verifyJumpOutsideLoop(region: NodeTree, diagnostics: MutableList<DiagnosticKotlin>) {
        fun walk(node: NodeTree, loopDepth: Int) {
            when (node.kind) {
                KtNodeTypes.BREAK, KtNodeTypes.CONTINUE -> {
                    val labeled = node.children.any { it.kind == KtNodeTypes.LABEL_QUALIFIER } ||
                        node.children.any { it.kind == KtNodeTypes.LABEL }
                    if (!labeled && loopDepth == 0) {
                        val keyword = if (node.kind == KtNodeTypes.BREAK) "break" else "continue"
                        diagnostics.add(
                            DiagnosticKotlin(
                                code = CodeDiagnosticKotlin.JUMP_OUTSIDE_LOOP,
                                severity = SeverityKotlin.ERROR,
                                range = RangeText(node.start, node.end),
                                message = "« $keyword » hors boucle : aucune boucle " +
                                    "for/while/do englobe l'instruction",
                                tags = emptyList(),
                                informationsLiees = emptyList(),
                            ),
                        )
                    }
                }
                KtNodeTypes.FUNCTION_LITERAL, KtNodeTypes.FUN -> {
                    // La frontière qui ne transmet PAS le saut.
                    for (child in node.children) {
                        walk(child, 0)
                    }
                    return
                }
                KtNodeTypes.FOR, KtNodeTypes.WHILE, KtNodeTypes.DO_WHILE -> {
                    for (child in node.children) {
                        walk(child, loopDepth + 1)
                    }
                    return
                }
            }
            node.children.forEach { walk(it, loopDepth) }
        }
        walk(region, 0)
    }

    // ------------------------------------------------------------------
    // Aides de marche (l'arbre ne porte pas de liens vers le haut).
    // ------------------------------------------------------------------

    /** Le jeton NOM d'une déclaration (premier IDENTIFIER propre). */
    private fun nameTokenOf(node: NodeTree?): jo.forge.lsp.engine.kotlin.parse.TokenRaw? {
        return node?.tokensPropres?.firstOrNull { it.kind == KtTokens.IDENTIFIER }
    }

    /** Tous les nœuds du genre donné dans le sous-arbre. */
    private fun childrenOfKindAll(root: NodeTree, kind: com.intellij.platform.syntax.SyntaxElementType): List<NodeTree> {
        val result = mutableListOf<NodeTree>()
        fun walk(node: NodeTree) {
            if (node.kind == kind) result.add(node)
            node.children.forEach { walk(it) }
        }
        walk(root)
        return result
    }

    /** Le conteneur ENGLOBÉ-il la cible (par plages) ? */
    private fun containsRange(container: NodeTree, target: NodeTree): Boolean {
        return container.start <= target.start && target.end <= container.end
    }
}
