// forge-lsp — diagnostics de la famille INUTILISÉ (chantier B2 du plan de
// parité Kotlin — docs/plan-parite-kotlin.md §5-B2). Code NEUF jjoblab
// (clean-room) : `kt.unusedLocal`, `kt.unusedParameter`, `kt.unusedPrivate`
// — trois codes PAR SYNTAXE SEULE (aucun besoin du classpath : la famille
// survit au régime dégradé, comme les imports). La discipline « preuve ou
// silence » (D3) gouverne chaque borne : un bloc porteur d'erreur suspend
// SES locaux, une fonction brisée SES paramètres, un fichier brisé SES
// privés — jamais un faux « inutilisé » sur une référence perdue.
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.DiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.SeverityKotlin
import jo.forge.lsp.engine.kotlin.api.TagDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.TokenRaw
import jo.forge.lsp.engine.kotlin.parse.kt.RangeText
import org.jetbrains.kotlin.kmp.lexer.KtTokens
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * La passe INUTILISÉ d'un document (pure — aucun état, appelée sous
 * verrou de lecture) : les trois familles du chantier B2.
 *
 * ## Les familles (et leurs bornes conservatrices)
 *
 * - **`kt.unusedLocal`** : un `val`/`var` LOCAUX (l'enfant `PROPERTY`
 *   d'un `BLOCK`) dont le nom n'est référencé NULLE PART dans son bloc de
 *   déclaration — les gabarits de chaîne (`"$x"`), les lambdas
 *   capturantes et les sélecteurs (`obj.x` — SUR-comptage assumé : un
 *   sélecteur homonyme compte comme un usage, le silence est toujours
 *   l'erreur de bon aloi) éteignent la preuve. Les noms `_` (convention
 *   d'intention) et les déclarations par déstructuration (modélisées à
 *   part) restent muets. Le BLOC déclarant doit être SAIN : une erreur de
 *   syntaxe dans son sous-arbre rend les usages illisibles — la famille
 *   s'y suspend (D3).
 * - **`kt.unusedParameter`** : un paramètre EXPLICITE que son contexte ne
 *   référence jamais — deux portées : la FONCTION NOMMÉE (comptage sur
 *   TOUT son sous-arbre : corps, valeurs par défaut des paramètres
 *   frères) et la LAMBDA (comptage sur le littéral). Les fonctions à
 *   signature CONTRACTUELLE sont exemptées (`override`/`open`/
 *   `abstract`/`operator`/`external`/`expect`/`actual`), les membres
 *   d'INTERFACE (l'implémenteur les utilise), `main` (point d'entrée),
 *   les paramètres annotés (cadres de traitement), les `val`/`var`
 *   (propriétés) et les lambdas par DESTRUCTURATION. Le paramètre
 *   implicite `it` n'est jamais signalé (aucun nœud paramètre).
 * - **`kt.unusedPrivate`** : une FONCTION ou PROPRIÉTÉ `private` de
 *   premier niveau ou de corps de classe dont le nom n'apparaît comme
 *   référence (`REFERENCE_EXPRESSION`) NULLE PART du fichier hors
 *   préambule package/import — un `private` vit au fichier ou à la
 *   classe, le balayage du fichier est sain. Les `operator` (conventions
 *   d'appel invisibles dans l'arbre : `+` appelle `plus` sans le nommer)
 *   et `override` restent muets ; les classes/objets/entrées d'enum ne
 *   sont PAS couverts (le premier chantier vise les fonctions et
 *   propriétés). Le FICHIER entier doit être SAIN (un usage perdu dans
 *   une région brisée fabriquerait un faux « inutilisé »).
 *
 * ## La survie au régime dégradé
 *
 * La famille est PAR SYNTAXE SEULE : aucun besoin du guichet d'index ni
 * du modèle — elle est servie comme les imports, avant la preuve
 * sémantique.
 */
internal object DiagnosticsUnused {

    /**
     * Un candidat INUTILISÉ (la matière des diagnostics ET des
     * correctifs — le miroir « un correctif si et seulement si le
     * diagnostic » tient par construction, les deux services dérivent la
     * MÊME liste par les MÊMES gardes).
     */
    internal sealed class UnusedCandidate {

        /** La plage du JETON nom du candidat (le correctif agit dessus). */
        internal abstract val nameToken: TokenRaw

        /** Un local `val`/`var` jamais référencé dans son bloc déclarant. */
        internal class Local(
            internal val declaration: NodeTree,
            internal val block: NodeTree,
            override val nameToken: TokenRaw,
        ) : UnusedCandidate()

        /** Un paramètre (fonction nommée ou lambda) jamais référencé. */
        internal class Parameter(
            internal val parameter: NodeTree,
            internal val lambda: Boolean,
            override val nameToken: TokenRaw,
        ) : UnusedCandidate()

        /** Une fonction ou propriété `private` jamais référencée dans le fichier. */
        internal class Private(
            internal val declaration: NodeTree,
            internal val isFunction: Boolean,
            override val nameToken: TokenRaw,
        ) : UnusedCandidate()
    }

    /**
     * Calcule les candidats inutilisés du document (les gardes des trois
     * familles y passent — la liste est la MATIÈRE des diagnostics et des
     * correctifs).
     *
     * @param document le document ouvert (texte + arbre) ;
     * @return les candidats en ordre du document ; liste vide pour un
     * document sans candidat — jamais `null`, jamais d'exception.
     */
    internal fun candidates(document: DocumentOpened): List<UnusedCandidate> {
        val root = document.tree.node
        val fileClean = subTreeClean(root)

        // Les candidats par la marche unique (parent à la main : l'arbre
        // ne porte pas de liens vers le haut).
        val locals = mutableListOf<Pair<NodeTree, NodeTree>>()
        val functions = mutableListOf<Pair<NodeTree, Boolean>>() // nœud, dans une interface ?
        val lambdas = mutableListOf<NodeTree>()
        val privates = mutableListOf<NodeTree>()
        val scriptBlock = scriptBlockOf(root)
        fun walk(node: NodeTree, parent: NodeTree?, topLevel: Boolean, inInterface: Boolean) {
            val isInterface = inInterface || (
                node.kind == KtNodeTypes.CLASS &&
                    node.tokensPropres.any { it.kind == KtTokens.INTERFACE_KEYWORD }
                )
            when (node.kind) {
                KtNodeTypes.PROPERTY -> {
                    if (parent != null && parent.kind == KtNodeTypes.BLOCK && parent !== scriptBlock) {
                        locals.add(node to parent)
                    }
                    if (topLevel && isPrivate(node)) privates.add(node)
                }
                KtNodeTypes.FUN -> {
                    functions.add(node to isInterface)
                    if (topLevel && isPrivate(node)) privates.add(node)
                }
                KtNodeTypes.FUNCTION_LITERAL -> lambdas.add(node)
            }
            val childTopLevel = node === root || node === scriptBlock ||
                node.kind == KtNodeTypes.CLASS_BODY
            for (child in node.children) {
                walk(child, node, childTopLevel, isInterface)
            }
        }
        walk(root, null, topLevel = false, inInterface = false)

        val result = mutableListOf<UnusedCandidate>()

        // ── kt.unusedLocal : le bloc déclarant sain, le nom jamais référencé.
        for ((declaration, block) in locals) {
            if (!subTreeClean(block)) continue
            val nameToken = nameTokenOf(declaration) ?: continue
            if (nameToken.text.startsWith("_")) continue
            if (referenceCount(block, nameToken.text) > 0) continue
            result.add(UnusedCandidate.Local(declaration, block, nameToken))
        }

        // ── kt.unusedParameter : les deux portées (fonction nommée, lambda).
        for ((function, inInterface) in functions) {
            if (!subTreeClean(function)) continue
            if (nameOf(function) == "main") continue
            if (hasExemptModifier(function)) continue
            if (inInterface) continue
            if (bodyOfFunction(function) == null) continue
            collectParameters(function, lambda = false, result)
        }
        for (lambda in lambdas) {
            if (!subTreeClean(lambda)) continue
            val list = lambda.children
                .firstOrNull { it.kind == KtNodeTypes.VALUE_PARAMETER_LIST } ?: continue
            val parameters = list.children.filter { it.kind == KtNodeTypes.VALUE_PARAMETER }
            if (parameters.isEmpty()) continue
            // Une lambda par DESTRUCTURATION se tient TOUTE entière (les
            // entrées ne sont pas des paramètres nommés).
            if (parameters.any { parameter -> parameter.hasDestructuring() }) continue
            if (lambda.children.none { it.kind == KtNodeTypes.BLOCK }) continue
            collectParameters(lambda, lambda = true, result)
        }

        // ── kt.unusedPrivate : le fichier sain, le nom hors des références.
        if (fileClean) {
            val referenced = referencedNames(root)
            for (declaration in privates) {
                if (!isPrivate(declaration)) continue // re-garde (operator/override exclus)
                val nameToken = nameTokenOf(declaration) ?: continue
                if (referenced.contains(nameToken.text)) continue
                val isFunction = declaration.kind == KtNodeTypes.FUN
                result.add(UnusedCandidate.Private(declaration, isFunction, nameToken))
            }
        }
        return result
    }

    /**
     * Calcule les diagnostics INUTILISÉ du document.
     *
     * @param document le document ouvert (texte + arbre) ;
     * @return les diagnostics en ordre du document ; liste vide sans
     * candidat — jamais `null`, jamais d'exception.
     */
    internal fun compute(document: DocumentOpened): List<DiagnosticKotlin> {
        return candidates(document).map { candidate ->
            when (candidate) {
                is UnusedCandidate.Local -> DiagnosticKotlin(
                    code = CodeDiagnosticKotlin.UNUSED_LOCAL,
                    severity = SeverityKotlin.WARNING,
                    range = RangeText(candidate.nameToken.start, candidate.nameToken.end),
                    message = "La variable « ${candidate.nameToken.text} » n'est jamais utilisée",
                    tags = listOf(TagDiagnosticKotlin.USELESS),
                    informationsLiees = emptyList(),
                )
                is UnusedCandidate.Parameter -> DiagnosticKotlin(
                    code = CodeDiagnosticKotlin.UNUSED_PARAMETER,
                    severity = SeverityKotlin.WARNING,
                    range = RangeText(candidate.nameToken.start, candidate.nameToken.end),
                    message = "Le paramètre « ${candidate.nameToken.text} » n'est jamais utilisé",
                    tags = listOf(TagDiagnosticKotlin.USELESS),
                    informationsLiees = emptyList(),
                )
                is UnusedCandidate.Private -> DiagnosticKotlin(
                    code = CodeDiagnosticKotlin.UNUSED_PRIVATE,
                    severity = SeverityKotlin.WARNING,
                    range = RangeText(candidate.nameToken.start, candidate.nameToken.end),
                    message = if (candidate.isFunction) {
                        "La fonction privée « ${candidate.nameToken.text} » n'est jamais utilisée"
                    } else {
                        "La propriété privée « ${candidate.nameToken.text} » n'est jamais utilisée"
                    },
                    tags = listOf(TagDiagnosticKotlin.USELESS),
                    informationsLiees = emptyList(),
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // Les gardes partagées (les mêmes servent aux correctifs texte).
    // ------------------------------------------------------------------

    /**
     * Le bloc de PREMIER NIVEAU d'un script (le `BLOCK` enfant du `SCRIPT`
     * de la racine) — les déclarations d'un `.kts` y sont de premier
     * niveau pour la famille privée.
     */
    private fun scriptBlockOf(root: NodeTree): NodeTree? {
        val script = root.children.firstOrNull { it.kind == KtNodeTypes.SCRIPT } ?: return null
        return script.children.firstOrNull { it.kind == KtNodeTypes.BLOCK }
    }

    /** Le sous-arbre est-il SAIN (aucun marqueur d'erreur) ? */
    internal fun subTreeClean(node: NodeTree): Boolean {
        if (node.messageError != null) return false
        return node.children.all { subTreeClean(it) }
    }

    /** Le jeton NOM d'une déclaration (premier IDENTIFIER propre). */
    private fun nameTokenOf(node: NodeTree): TokenRaw? {
        return node.tokensPropres.firstOrNull { it.kind == KtTokens.IDENTIFIER }
    }

    /** Le texte du NOM d'une déclaration (ou `null`). */
    private fun nameOf(node: NodeTree): String? = nameTokenOf(node)?.text

    /** La déclaration porte-t-elle le modificateur doux donné ? */
    private fun hasModifier(node: NodeTree, modifier: com.intellij.platform.syntax.SyntaxElementType): Boolean {
        return node.children
            .filter { it.kind == KtNodeTypes.MODIFIER_LIST }
            .any { list -> list.children.any { it.kind == modifier } }
    }

    /** La déclaration est-elle `private` (et NI operator NI override) ? */
    private fun isPrivate(node: NodeTree): Boolean {
        return hasModifier(node, KtTokens.PRIVATE_MODIFIER) &&
            !hasModifier(node, KtTokens.OPERATOR_MODIFIER) &&
            !hasModifier(node, KtTokens.OVERRIDE_MODIFIER)
    }

    /**
     * La fonction porte-t-elle un modificateur à signature CONTRACTUELLE
     * (le paramètre y est le contrat d'un autre : l'implémenteur, la
     * convention d'opérateur ou la cible externe l'utilisent) ?
     */
    private fun hasExemptModifier(function: NodeTree): Boolean {
        return hasModifier(function, KtTokens.OVERRIDE_MODIFIER) ||
            hasModifier(function, KtTokens.OPEN_MODIFIER) ||
            hasModifier(function, KtTokens.ABSTRACT_MODIFIER) ||
            hasModifier(function, KtTokens.OPERATOR_MODIFIER) ||
            hasModifier(function, KtTokens.EXTERNAL_MODIFIER) ||
            hasModifier(function, KtTokens.EXPECT_MODIFIER) ||
            hasModifier(function, KtTokens.ACTUAL_MODIFIER)
    }

    /**
     * Le CORPS d'une fonction : le premier enfant après la liste de
     * paramètres qui n'est NI le type de retour, NI la liste de paramètres
     * de type, NI une liste de modificateurs — un `BLOCK` (corps de
     * bloc) ou l'EXPRESSION du corps flèche (`= …`). `null` pour une
     * fonction SANS corps (membre d'interface, `expect`).
     */
    private fun bodyOfFunction(function: NodeTree): NodeTree? {
        val children = function.children
        val parameterList = children.indexOfFirst { it.kind == KtNodeTypes.VALUE_PARAMETER_LIST }
        if (parameterList < 0) return null
        for (i in (parameterList + 1) until children.size) {
            when (children[i].kind) {
                KtNodeTypes.TYPE_REFERENCE,
                KtNodeTypes.TYPE_PARAMETER_LIST,
                KtNodeTypes.MODIFIER_LIST,
                -> continue
                else -> return children[i]
            }
        }
        return null
    }

    /** Le paramètre porte-t-il une entrée de DESTRUCTURATION ? */
    private fun NodeTree.hasDestructuring(): Boolean {
        return children.any { it.kind == KtNodeTypes.DESTRUCTURING_DECLARATION }
    }

    /**
     * Les paramètres INUTILISÉS d'un porteur (fonction nommée ou lambda)
     * : chaque paramètre EXPLICITE, nommé, non annoté, non propriété
     * (`val`/`var`), jamais référencé dans le sous-arbre du porteur.
     */
    private fun collectParameters(
        holder: NodeTree,
        lambda: Boolean,
        result: MutableList<UnusedCandidate>,
    ) {
        val parameterList = holder.children
            .firstOrNull { it.kind == KtNodeTypes.VALUE_PARAMETER_LIST } ?: return
        for (parameter in parameterList.children.filter { it.kind == KtNodeTypes.VALUE_PARAMETER }) {
            val nameToken = nameTokenOf(parameter) ?: continue
            if (nameToken.text.startsWith("_")) continue
            // Un `val`/`var` de constructeur est une PROPRIÉTÉ (état
            // public), pas un paramètre « inutilisé ».
            if (parameter.tokensPropres.any {
                    it.kind == KtTokens.VAL_KEYWORD || it.kind == KtTokens.VAR_KEYWORD
                }
            ) {
                continue
            }
            // Un paramètre ANNOTÉ peut servir à un cadre de traitement.
            if (parameter.children.any { it.kind == KtNodeTypes.ANNOTATION_ENTRY }) continue
            if (referenceCount(holder, nameToken.text) > 0) continue
            result.add(UnusedCandidate.Parameter(parameter, lambda, nameToken))
        }
    }


    // ------------------------------------------------------------------
    // La mesure des usages (le SUR-comptage est l'erreur de bon aloi).
    // ------------------------------------------------------------------

    /**
     * Le nombre de RÉFÉRENCES du nom dans le sous-arbre : chaque
     * `REFERENCE_EXPRESSION` homonyme compte — les sélecteurs qualifiés
     * (`obj.x`), les gabarits de chaîne (`"$x"`), les arguments nommés
     * (`f(x = 1)`) et les types écrits (`Int`) SUR-comptent (un usage
     * homonyme dans une AUTRE intention éteint la preuve — jamais un
     * faux « inutilisé »).
     */
    private fun referenceCount(root: NodeTree, name: String): Int {
        var count = 0
        fun walk(node: NodeTree) {
            if (node.kind == KtNodeTypes.REFERENCE_EXPRESSION && node.textCanonique == name) count++
            node.children.forEach { walk(it) }
        }
        walk(root)
        return count
    }

    /**
     * Les noms RÉFÉRENCÉS du fichier (hors préambule package/import) :
     * tout `REFERENCE_EXPRESSION` du corps — un usage d'import ne prouve
     * pas l'usage d'un privé du fichier.
     */
    private fun referencedNames(root: NodeTree): Set<String> {
        val names = mutableSetOf<String>()
        fun walk(node: NodeTree) {
            if (node.kind == KtNodeTypes.PACKAGE_DIRECTIVE || node.kind == KtNodeTypes.IMPORT_LIST) return
            if (node.kind == KtNodeTypes.REFERENCE_EXPRESSION) names.add(node.textCanonique)
            node.children.forEach { walk(it) }
        }
        walk(root)
        return names
    }
}
