package jo.forge.lsp.engine.java.completion

import jo.forge.lsp.engine.java.internal.ReadAst
import org.eclipse.jdt.internal.compiler.ast.ASTNode
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration

/**
 * Les MOTS-CLÉS PAR POSITION (chantier C du plan de parité Java — §5-C) :
 * la référence propose les mots-clés UNIQUEMENT là où la grammaire les
 * admet ; notre régime de nom servait le MÊME jeu partout (55 mots-clés
 * uniformes — `brea|` hors boucle proposait `break`, le corps de classe
 * n'en avait AUCUN). La table des positions vit ICI : les jeux choisis
 * par la structure ENGLOBANTE du caret (la position est un fait de
 * grammaire lu sur l'arbre, jamais devinée) :
 *
 *  - TOP LEVEL (C1 — existe déjà, [ServiceCompletion.wordsKeysTopLevel]) :
 *    hors de tout corps de type, les déclarations et clauses de tête ;
 *  - CORPS DE CLASSE (C2) : modificateurs de membres, déclarations de
 *    types imbriqués, `void` et les primitives ;
 *  - CODE (C3) : instructions d'un corps de méthode — `break`/`continue`
 *    SEULEMENT dans une boucle (`break` aussi dans un switch), la porte
 *    remonte les parents jusqu'aux frontières méthode/lambda.
 */
internal object MotsClesPosition {

    /** Les modificateurs et déclarations du CORPS DE CLASSE (C2). */
    internal val CORPS_CLASSE: List<String> = listOf(
        "public", "private", "protected", "static", "final", "abstract",
        "synchronized", "native", "transient", "volatile", "strictfp",
        "default", "class", "interface", "enum", "record", "void",
        "boolean", "byte", "char", "short", "int", "long", "float", "double",
    )

    /** Les instructions du CODE (C3) — hors `break`/`continue` (portes). */
    private val CODE_BASE: List<String> = listOf(
        "if", "else", "for", "while", "do", "switch", "case", "default",
        "return", "throw", "try", "catch", "finally", "synchronized",
        "assert", "new", "instanceof", "this", "super", "var", "final",
        "class", "true", "false", "null", "yield",
        "boolean", "byte", "char", "short", "int", "long", "float", "double",
    )

    /** Les mots-clés de CODE au caret, AVEC les portes break/continue. */
    internal fun code(tree: CompilationUnitDeclaration?, caret: Int): List<String> =
        when (porteBoucleOuSwitch(tree, caret)) {
            PorteSaut.AUCUNE -> CODE_BASE
            PorteSaut.BOUCLE -> CODE_BASE + listOf("break", "continue")
            PorteSaut.SWITCH -> CODE_BASE + listOf("break")
        }

    /** Le verdict de la porte des sauts (`break`/`continue`). */
    internal enum class PorteSaut { AUCUNE, BOUCLE, SWITCH }

    /**
     * La PORTE des sauts : remonte la chaîne des nœuds ENGLOBANTS du
     * caret (du plus profond au plus englobant) jusqu'à une frontière
     * de MÉTHODE, CONSTRUCTEUR, INITIALISEUR ou LAMBDA — le saut d'un
     * lambda ne vise JAMAIS la boucle englobante :
     *  - une boucle rencontrée d'abord (for/foreach/while/do) : les
     *    DEUX sauts vivent (BOUCLE) ;
     *  - un switch rencontré d'abord : `break` seul (SWITCH) — un
     *    `continue` y vise la boucle englobante, pas le switch : il ne
     *    se propose QUE si la remonte en trouve une avant la frontière.
     */
    internal fun porteBoucleOuSwitch(tree: CompilationUnitDeclaration?, caret: Int): PorteSaut {
        if (tree == null) return PorteSaut.AUCUNE
        val collector = PathSauts(caret)
        ReadAst.traverseResilient(tree, collector)
        var vuSwitch = false
        for (node in collector.path.reversed()) {
            when (node) {
                is org.eclipse.jdt.internal.compiler.ast.ForStatement,
                is org.eclipse.jdt.internal.compiler.ast.ForeachStatement,
                is org.eclipse.jdt.internal.compiler.ast.WhileStatement,
                is org.eclipse.jdt.internal.compiler.ast.DoStatement,
                -> return PorteSaut.BOUCLE

                is org.eclipse.jdt.internal.compiler.ast.SwitchStatement,
                -> vuSwitch = true

                // Frontières : le saut ne sort JAMAIS d'une méthode, d'un
                // initialiseur ou d'un lambda — la remonte s'arrête.
                is org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration,
                is org.eclipse.jdt.internal.compiler.ast.LambdaExpression,
                is org.eclipse.jdt.internal.compiler.ast.Initializer,
                -> return if (vuSwitch) PorteSaut.SWITCH else PorteSaut.AUCUNE
            }
        }
        return if (vuSwitch) PorteSaut.SWITCH else PorteSaut.AUCUNE
    }

    /**
     * Collecteur de la chaîne des nœuds de SAUT couvrant la position,
     * du plus profond au plus englobant (l'ordre de traversal) — seuls
     * les nœuds PORTANT LA PORTE sont retenus (boucles, switch,
     * frontières), pas les expressions.
     */
    private class PathSauts(private val caret: Int) : ReadAst.VisitorResilient() {
        val path = mutableListOf<ASTNode>()

        private fun considerer(node: ASTNode): Boolean {
            if (couvre(node)) path.add(node)
            return true
        }

        /** Vrai ssi le nœud couvre le caret (plages de l'arbre). */
        private fun couvre(node: ASTNode): Boolean = try {
            node.sourceStart in 0..caret && node.sourceEnd + 1 >= caret
        } catch (_: Exception) {
            false
        }

        // Les ponts ECJ directs : VisitorResilient route vers ses points
        // d'extension pour les nœuds qu'il connaît ; les instructions de
        // boucle et de switch ne sont pas dans SES points d'extension —
        // les surcharges ECJ natives s'ajoutent sans les casser.
        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.ForStatement, scope: org.eclipse.jdt.internal.compiler.lookup.BlockScope?): Boolean = considerer(node)

        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.ForeachStatement, scope: org.eclipse.jdt.internal.compiler.lookup.BlockScope?): Boolean = considerer(node)

        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.WhileStatement, scope: org.eclipse.jdt.internal.compiler.lookup.BlockScope?): Boolean = considerer(node)

        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.DoStatement, scope: org.eclipse.jdt.internal.compiler.lookup.BlockScope?): Boolean = considerer(node)

        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.SwitchStatement, scope: org.eclipse.jdt.internal.compiler.lookup.BlockScope?): Boolean = considerer(node)

        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.LambdaExpression, scope: org.eclipse.jdt.internal.compiler.lookup.BlockScope?): Boolean =
            // Le lambda est AUSSI un point d'extension de VisitorResilient
            // (visitLambda) : passer par le pont natif garde les DEUX vues.
            considerer(node) && super.visitLambda(node, scope)

        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.MethodDeclaration, scope: org.eclipse.jdt.internal.compiler.lookup.ClassScope?): Boolean = considerer(node)

        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration, scope: org.eclipse.jdt.internal.compiler.lookup.ClassScope?): Boolean = considerer(node)

        override fun visit(node: org.eclipse.jdt.internal.compiler.ast.Initializer, scope: org.eclipse.jdt.internal.compiler.lookup.MethodScope?): Boolean = considerer(node)
    }
}
