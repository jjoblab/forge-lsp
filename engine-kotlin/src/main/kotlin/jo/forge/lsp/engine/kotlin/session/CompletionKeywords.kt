// forge-lsp — complétion MOTS-CLÉS PAR POSITION (chantier D du plan de
// parité Kotlin — docs/plan-parite-kotlin.md §5-D). Code NEUF jjoblab
// (clean-room) : la table des positions sur NOTRE arbre vendoré — la
// grammaire seule décide des jeux (l'arbre DIT la position : racine,
// membre de classe, instruction, expression) et l'anti-rebond du
// préfixe filtre. Fini le régime uniforme qui proposait `companion`
// dans un corps de fonction.
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.kt.KtFile
import org.jetbrains.kotlin.kmp.lexer.KtTokens
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * Les MOTS-CLÉS PAR POSITION du régime de nom (chantier D) : quatre jeux,
 * choisis par la structure ENGLOBANTE du caret — la position est un FAIT
 * DE GRAMMAIRE, lue sur l'arbre, jamais devinée.
 *
 * ## Les positions (et leurs jeux)
 *
 * - **TOP-LEVEL** (la zone racine d'un `.kt` entre les déclarations ; le
 *   bloc de premier niveau d'un `.kts`) : les déclarations et
 *   modificateurs — `class`, `fun`, `val`, `package`, `import`…
 *   JAMAIS `return` ni `companion` (illégaux à la racine).
 * - **CLASS BODY** (la position de membre — le corps de classe englobe
 *   le caret sans bloc ni expression entre eux) : les membres et leurs
 *   modificateurs — `fun`, `val`, `init`, `companion`, `override`…
 *   JAMAIS `return` (illégal hors fonction).
 * - **STATEMENT** (la position d'instruction — le bloc englobant le plus
 *   proche sans contenant d'EXPRESSION entre eux) : les déclarations
 *   locales ET les instructions — `val`, `fun`, `return`, `if`,
 *   `for`… les sauts `break`/`continue` ne s'y proposent QUE DANS une
 *   boucle (frontière lambda/frappe non franchie).
 * - **EXPRESSION** (le caret vit DANS une expression — arguments d'appel,
 *   condition, initialisateur après `=`, gabarit de chaîne, entrée de
 *   `when`, opérande) : les expressions — `true`, `null`, `if`, `when`,
 *   `this`… `return` y vit (une expression Kotlin de type `Nothing`) ;
 *   `class`/`val` n'y vivent PAS (des déclarations).
 *
 * ## La règle du prefixe

 * Les jeux se FILTRENT par le préfixe frappé (l'anti-rebond visuel du
 * régime de nom — fiche 043 : le témoin mots-clés reste visible à
 * préfixe VIDE, honnête sur sa position).
 */
internal object CompletionKeywords {

    /**
     * Les mots-clés de la position TOP-LEVEL : déclarations et
     * modificateurs de premier niveau (alphabétique — l'ordre
     * d'insertion ne compte pas, la chaîne de rangement départage).
     */
    private val TOP_LEVEL: List<String> = listOf(
        "abstract", "actual", "annotation", "class", "const", "data",
        "enum", "expect", "external", "fun", "import", "infix", "inline",
        "interface", "internal", "lateinit", "object", "open", "operator",
        "package", "private", "public", "sealed", "suspend", "tailrec",
        "typealias", "val", "var",
    )

    /** Les mots-clés de la position CLASS BODY : membres et modificateurs. */
    private val CLASS_BODY: List<String> = listOf(
        "abstract", "actual", "annotation", "class", "companion", "const",
        "constructor", "data", "enum", "expect", "external", "final",
        "fun", "infix", "init", "inline", "interface", "internal",
        "lateinit", "object", "open", "operator", "override", "private",
        "protected", "public", "sealed", "suspend", "tailrec",
        "typealias", "val", "var",
    )

    /** Les mots-clés de la position STATEMENT : déclarations et instructions. */
    private val STATEMENT: List<String> = listOf(
        "as", "class", "do", "false", "for", "fun", "if", "in", "is",
        "null", "object", "return", "super", "this", "throw", "true",
        "try", "val", "var", "when", "while",
    )

    /** Les mots-clés de la position EXPRESSION : les expressions seules. */
    private val EXPRESSION: List<String> = listOf(
        "as", "false", "if", "in", "is", "null", "object", "return",
        "super", "this", "throw", "true", "try", "when",
    )

    /** Les sauts — uniquement dans une boucle (frontière lambda non franchie). */
    private val JUMPS: List<String> = listOf("break", "continue")

    /**
     * Les mots-clés proposés au point, choisis par la position du caret.
     *
     * @param arbre l'arbre du document ;
     * @param deplacement l'offset du caret ;
     * @return les mots-clés du jeu de la position (le préfixe filtre à la
     * pose) ; liste vide sans position lisible — jamais `null`.
     */
    internal fun wordsAtPosition(tree: KtFile, move: Int): List<String> {
        val chain = ancestorChain(tree.node, move)
        return when (classify(chain, move)) {
            Position.TOP_LEVEL -> TOP_LEVEL
            Position.CLASS_BODY -> CLASS_BODY
            Position.STATEMENT -> STATEMENT + jumpsIfInLoop(chain)
            Position.EXPRESSION -> EXPRESSION + jumpsIfInLoop(chain)
        }
    }

    /**
     * La POSITION du caret (chantier H5 — les MODÈLES VIVANTS la lisent
     * aussi : un modèle vit au jeu de SA position, miroir des mots-clés).
     *
     * @param arbre l'arbre du document ;
     * @param deplacement l'offset du caret ;
     * @return la position de grammaire du caret.
     */
    internal fun positionAt(tree: KtFile, move: Int): Position {
        val chain = ancestorChain(tree.node, move)
        return classify(chain, move)
    }

    // ------------------------------------------------------------------
    // La classification (la position est un fait de grammaire).
    // ------------------------------------------------------------------

    /** Les quatre positions lisibles du caret (internal — les modèles vivants du chantier H5 la lisent). */
    internal enum class Position {
        TOP_LEVEL,
        CLASS_BODY,
        STATEMENT,
        EXPRESSION,
    }

    /**
     * Les genres STRUCTURELS d'expression : quand l'un d'eux vit ENTRE le
     * conteneur (bloc, corps de classe) et le caret, la position est
     * EXPRESSION — le caret complète une expression, pas une instruction.
     */
    private val STRUCTURAL_EXPRESSION: Set<com.intellij.platform.syntax.SyntaxElementType> = setOf(
        KtNodeTypes.VALUE_ARGUMENT_LIST,
        KtNodeTypes.VALUE_PARAMETER_LIST,
        KtNodeTypes.PARENTHESIZED,
        KtNodeTypes.CONDITION,
        KtNodeTypes.LOOP_RANGE,
        KtNodeTypes.STRING_TEMPLATE,
        KtNodeTypes.WHEN,
        KtNodeTypes.WHEN_ENTRY,
        KtNodeTypes.BINARY_EXPRESSION,
    )

    /**
     * La chaîne des ANCÊTRES du caret (de la racine au plus profond qui
     * couvre l'offset — fin incluse : le caret à la fin d'un jeton vit
     * dans son expression).
     */
    private fun ancestorChain(root: NodeTree, move: Int): List<NodeTree> {
        val chain = mutableListOf<NodeTree>()
        fun descend(node: NodeTree) {
            if (move < node.start || move > node.end) return
            chain.add(node)
            for (child in node.children) {
                descend(child)
            }
        }
        descend(root)
        return chain
    }

    /**
     * La position du caret par sa chaîne d'ancêtres : le PREMIER
     * conteneur en REMONTANT (le plus profond) décide — corps de classe
     * (membre), bloc (instruction), racine (premier niveau) ; les nœuds
     * STRUCTURELS d'expression entre le conteneur et le caret déplacent
     * la position en EXPRESSION (une PROPRIÉTÉ y déplace si son `=` est
     * déjà franchi — l'initialiseur se complète).
     */
    private fun classify(chain: List<NodeTree>, move: Int): Position {
        // Le premier conteneur en remontant depuis le plus profond.
        for (i in chain.indices.reversed()) {
            val node = chain[i]
            when (node.kind) {
                KtNodeTypes.CLASS_BODY -> {
                    val between = chain.subList(i + 1, chain.size)
                    if (between.any { isExpressionContext(it, move) }) return Position.EXPRESSION
                    return Position.CLASS_BODY
                }
                KtNodeTypes.BLOCK -> {
                    // Le bloc de premier niveau d'un SCRIPT porte les
                    // déclarations de script : la position est TOP-LEVEL.
                    val parent = chain.getOrNull(i - 1)
                    if (parent != null && parent.kind == KtNodeTypes.SCRIPT) {
                        return Position.TOP_LEVEL
                    }
                    val between = chain.subList(i + 1, chain.size)
                    if (between.any { isExpressionContext(it, move) }) return Position.EXPRESSION
                    return Position.STATEMENT
                }
                KtNodeTypes.SCRIPT -> return Position.TOP_LEVEL
            }
        }
        // AUCUN conteneur (bloc, corps de classe, script) sous la racine :
        // la zone RACINE — sauf si le caret vit dans une EXPRESSION du
        // préambule (la valeur d'un attribut d'annotation qui avale la
        // déclaration suivante, par exemple) : la position est alors
        // EXPRESSION, pas racine.
        val belowRoot = chain.drop(1)
        if (belowRoot.any { isExpressionContext(it, move) }) return Position.EXPRESSION
        return Position.TOP_LEVEL
    }

    /**
     * Le nœud témoigne-t-il d'un contexte d'EXPRESSION : un contenant
     * STRUCTUREL, ou une PROPRIÉTÉ dont le `=` est déjà FRANCHI par le
     * caret (l'INITIALISEUR se complète — `val x = |` propose `true` ;
     * `val|` ou `val x: In|` restent des déclarations).
     */
    private fun isExpressionContext(node: NodeTree, move: Int): Boolean {
        if (node.kind in STRUCTURAL_EXPRESSION) return true
        if (node.kind == KtNodeTypes.PROPERTY) {
            return node.tokensPropres.any { it.kind == KtTokens.EQ && it.end <= move }
        }
        return false
    }

    /**
     * Les SAUTS (`break`/`continue`) : une boucle `for`/`while`/`do`
     * englobe-t-elle le caret SANS frontière de lambda ou de fonction
     * locale entre la boucle et le caret ? (Le `break` d'un lambda ne
     * vise jamais la boucle englobante — miroir de la famille flux.)
     */
    private fun jumpsIfInLoop(chain: List<NodeTree>): List<String> {
        for (i in chain.indices.reversed()) {
            when (chain[i].kind) {
                KtNodeTypes.FUNCTION_LITERAL, KtNodeTypes.FUN -> return emptyList()
                KtNodeTypes.FOR, KtNodeTypes.WHILE, KtNodeTypes.DO_WHILE -> return JUMPS
            }
        }
        return emptyList()
    }
}
