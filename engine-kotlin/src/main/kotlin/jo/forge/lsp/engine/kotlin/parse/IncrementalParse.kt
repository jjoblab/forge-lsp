// forge-lsp — re-parse incrémentale par fenêtre de déclaration (chantier E
// du plan de parité Kotlin — docs/plan-parite-kotlin.md §5-E). Code NEUF
// jjoblab (clean-room) : l'édition qui tient DANS UN SEUL corps ne
// re-parse QUE ce corps — le membre de classe le plus profond qui porte
// l'édition (E1 : les corps non visités ne se re-parsent jamais), la
// fenêtre se re-parse par la façade PUBLIQUE de la grammaire vendorée
// (E2 — le membre est sondé dans un gabarit de corps de classe, la
// déclaration de premier niveau comme document entier), et l'oscillation
// undo/redo est servie par la mémoire de session (E3 —
// SessionLanguageKotlinDocuments). Aucune citation de la référence de
// l'atelier dans le code (règle du propriétaire).
package jo.forge.lsp.engine.kotlin.parse

import com.intellij.platform.syntax.SyntaxElementType
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * La re-parse incrémentale (chantier E) : une mutation de document qui
 * reste STRICTEMENT À L'INTÉRIEUR d'une seule déclaration ne re-parse
 * que la RÉGION de cette déclaration, puis REPORTE le reste de l'arbre —
 * les nœuds intacts sont les MÊMES OBJETS (partage structurel), seuls
 * leurs offsets glissent du delta de l'édition.
 *
 * ## Les deux étages de fenêtre
 *
 * - **MEMBRE** : l'édition vit dans un membre de corps de classe (une
 *   méthode, une propriété — l'étage qui sert la frappe DANS un corps,
 *   le scénario du plan) : la tranche du membre est sondée dans un
 *   GABARIT `class _W_ { … }` — `parseClassBody`/`parseMembers` de la
 *   grammaire sont CONTEXT-FREE (le corps d'interface, d'objet et de
 *   classe y parcourent le MÊME code), le membre s'y re-parse par le
 *   même chemin que dans sa classe réelle.
 * - **DÉCLARATION DE PREMIER NIVEAU** : la tranche se re-parse comme un
 *   document entier (la façade publique) — l'étage le plus sûr : les
 *   fonctions et classes top-level, le préambule, le SCRIPT des `.kts`.
 *
 * ## Pourquoi c'est sûr (la discipline de rejet)
 *
 * - La fenêtre contient STRICTEMENT l'édition (au moins un caractère du
 *   parent de chaque côté) : ses FRONTIÈRES ne peuvent pas bouger.
 * - La re-parse de la fenêtre est VÉRIFIÉE : le membre/document attendu
 *   est rendu EXACTEMENT — un seul enfant non vide, du même genre, aux
 *   bornes exactes de la tranche, sans erreur à l'extrémité, sans
 *   débris autour. Dans le moindre doute : re-parse COMPLÈTE —
 *   l'honnêteté d'abord, la vitesse ensuite.
 * - Le recollement est exact sur la FORME RENDUE : genres, offsets,
 *   jetons propres, textes canoniques (reconstitués par fusion dans
 *   l'ordre du document) et commentaires de la racine égalent ceux d'une
 *   re-parse complète — la preuve du corpus d'identité du chantier. Les
 *   INDICES DE JETONS reportés sont décalés au plus juste : aucun
 *   service ne les lit (construction-interne — sondé).
 *
 * ## Ce que le chantier ne fait PAS (assumé)
 *
 * La granularité du BLOC d'instructions (re-parser SEUL un bloc local)
 * exigerait de conduire le parseur d'instructions de la grammaire
 * vendorée — son constructeur est `internal` au source set vendor
 * (vendoring octet pour octet, ADR 0121 : interdit d'y toucher). Une
 * édition dans une déclaration LOCALE retombe donc sur la fenêtre du
 * MEMBRE qui la porte ; la granularité fine des diagnostics arrivera par
 * la mémoïsation PAR DÉCLARATION (chantier G) qui s'appuie sur ce même
 * partage structurel.
 */
internal object IncrementalParse {

    /**
     * Re-parse [newText] en réutilisant [oldTree] quand l'édition est
     * locale à une seule déclaration.
     *
     * @param oldText le texte complet AVANT l'édition (celui que rend
     * [oldTree]) ;
     * @param oldTree l'arbre racine de [oldText] (rendu par la façade de
     * la grammaire vendorée — `NodeTree`, jamais nul) ;
     * @param newText le texte complet APRÈS l'édition ;
     * @param script `true` pour le mode script (`.kts`) — la fenêtre
     * re-parse la tranche dans le MÊME mode que le document ;
     * @param parseFull la re-parse COMPLÈTE honnête (texte, mode) →
     * arbre racine : c'est le chemin de repli ET le moteur des fenêtres ;
     * @return l'arbre racine de [newText] — [oldTree] lui-même si le
     * texte n'a pas bougé, l'arbre recollé si une fenêtre tient, une
     * re-parse complète sinon.
     */
    internal fun reparse(
        oldText: CharSequence,
        oldTree: NodeTree,
        newText: CharSequence,
        script: Boolean,
        parseFull: (CharSequence, Boolean) -> NodeTree,
    ): NodeTree {
        val oldLength = oldText.length
        val newLength = newText.length

        // --- Le diff : préfixe puis suffixe communs (la région remplacée). ---
        var prefix = 0
        val maxPrefix = minOf(oldLength, newLength)
        while (prefix < maxPrefix && oldText[prefix] == newText[prefix]) prefix++
        if (prefix == oldLength && prefix == newLength) return oldTree

        var suffix = 0
        val maxSuffix = minOf(oldLength, newLength) - prefix
        while (suffix < maxSuffix && oldText[oldLength - 1 - suffix] == newText[newLength - 1 - suffix]) suffix++
        val editStart = prefix
        val editEndOld = oldLength - suffix

        // --- La fenêtre : le conteneur le plus profond qui porte
        // strictement l'édition, ramené à l'étage membre ou top-level. ---
        val window = window(oldTree, editStart, editEndOld) ?: return parseFull(newText, script)
        val windowNode = window.node
        val winStart = windowNode.start
        val winEndOld = windowNode.end
        val delta = newLength - oldLength
        val winEndNew = winEndOld + delta

        // --- Le sondage de la fenêtre. ---
        val probed =
            when (window.tier) {
                WindowTier.MEMBER -> probeMember(windowNode, newText, winStart, winEndNew, parseFull)
                WindowTier.TOP_LEVEL -> probeTopLevel(windowNode, newText, winStart, winEndNew, script, parseFull)
            } ?: return parseFull(newText, script)

        // --- Le recollement : les nœuds au-delà glissent du delta. ---
        return resplice(
            root = oldTree,
            windowNode = windowNode,
            probedNode = probed.node,
            probeRoot = probed.root,
            winStart = winStart,
            winEndOld = winEndOld,
            delta = delta,
            newLength = newLength,
        ) ?: parseFull(newText, script)
    }

    // ------------------------------------------------------------------
    // La fenêtre.
    // ------------------------------------------------------------------

    /** L'étage d'une fenêtre : membre de corps de classe, ou top-level. */
    private enum class WindowTier { MEMBER, TOP_LEVEL }

    /** Une fenêtre retenue : son nœud et son étage. */
    private class Window(val node: NodeTree, val tier: WindowTier)

    /**
     * Cherche la fenêtre : la DESCENTE va au conteneur le plus profond
     * qui contient strictement l'édition (un seul ne peut — les plages
     * sont imbriquées ou disjointes) ; la REMONTÉE suit la chaîne des
     * ancêtres jusqu'au premier qui est un enfant DIRECT d'un corps de
     * classe (l'étage MEMBRE — la méthode, la propriété) ou de la racine
     * (l'étage TOP_LEVEL). Une édition dans les trivia, à cheval sur une
     * frontière ou sous un conteneur sans gabarit honnête ne trouve pas
     * de fenêtre — la re-parse complète est l'honnêteté.
     *
     * @param root l'arbre racine AVANT l'édition ;
     * @param editStart le début (inclus) de la région remplacée ;
     * @param editEnd la fin (exclue) de la région remplacée ;
     * @return la fenêtre, ou `null` s'il n'y en a pas.
     */
    private fun window(root: NodeTree, editStart: Int, editEnd: Int): Window? {
        // La descente (la chaîne des ancêtres se collecte au passage).
        var container: NodeTree = root
        val chain = ArrayList<NodeTree>()
        descend@ while (true) {
            for (child in container.children) {
                if (editStart > child.start && editEnd < child.end) {
                    chain.add(container)
                    container = child
                    continue@descend
                }
            }
            break
        }
        if (container === root) return null

        // La remontée : le premier ancêtre enfant direct d'un CORPS DE
        // CLASSE ou de la RACINE. Le corps d'un gabarit qui ne se
        // reproduit pas fidèlement (objet anonyme, littéral) fait
        // continuer la remontée.
        var node: NodeTree = container
        var index = chain.size - 1
        while (true) {
            val parent = chain[index]
            if (parent.kind == KtNodeTypes.CLASS_BODY && index >= 1) {
                val grandParent = chain[index - 1]
                if (grandParent.kind == KtNodeTypes.CLASS || grandParent.kind == KtNodeTypes.OBJECT_DECLARATION) {
                    return Window(node, WindowTier.MEMBER)
                }
            }
            if (parent === root) return Window(node, WindowTier.TOP_LEVEL)
            node = parent
            index--
        }
    }

    // ------------------------------------------------------------------
    // Les sondages (la re-parse de la fenêtre, puis sa vérification).
    // ------------------------------------------------------------------

    /** Un sondage vérifié : le nœud re-parse et la racine du sondage. */
    private class Probed(val node: NodeTree, val root: NodeTree)

    /** Le gabarit de corps de classe (les accolades exclues des comptes). */
    private const val TEMPLATE = "class _W_ {\n"

    /**
     * Le sondage MEMBRE : la tranche est enroulée dans le gabarit de corps
     * de classe — `parseMembers` de la grammaire est CONTEXT-FREE, le
     * membre s'y re-parse par le même chemin que dans sa classe réelle.
     * Le membre rendu doit être EXACTEMENT aux bornes de la tranche, sans
     * erreur à l'extrémité, et le gabarit ne doit laisser AUCUN débris
     * (seules ses accolades lui appartiennent).
     */
    private fun probeMember(
        member: NodeTree,
        newText: CharSequence,
        winStart: Int,
        winEndNew: Int,
        parseFull: (CharSequence, Boolean) -> NodeTree,
    ): Probed? {
        val slice = newText.subSequence(winStart, winEndNew).toString()
        val wrapped = TEMPLATE + slice + "\n}"
        val wrappedRoot = parseFull(wrapped, false)
        val wrappedClass = wrappedRoot.children.firstOrNull { it.kind == KtNodeTypes.CLASS } ?: return null
        val wrappedBody = wrappedClass.children.firstOrNull { it.kind == KtNodeTypes.CLASS_BODY } ?: return null
        var candidate: NodeTree? = null
        for (child in wrappedBody.children) {
            if (child.start == child.end) continue
            if (candidate != null) return null
            candidate = child
        }
        val probed = candidate ?: return null
        if (probed.kind != member.kind) return null
        val prefixLength = TEMPLATE.length
        if (probed.start != prefixLength) return null
        val sliceEnd = prefixLength + slice.length
        if (probed.end != sliceEnd) return null
        if (hasErrorAtEnd(probed, sliceEnd)) return null
        // Le corps du gabarit ne garde que SES accolades — tout autre
        // jeton libre est un débris : re-parse complète.
        if (wrappedBody.tokensPropres.any { it.text != "{" && it.text != "}" }) return null
        return Probed(probed, wrappedRoot)
    }

    /**
     * Le sondage TOP-LEVEL : la tranche se re-parse comme un document —
     * exactement UN enfant non vide, du même genre, aux bornes exactes,
     * sans erreur à l'extrémité, sans débris à la racine.
     */
    private fun probeTopLevel(
        declaration: NodeTree,
        newText: CharSequence,
        winStart: Int,
        winEndNew: Int,
        script: Boolean,
        parseFull: (CharSequence, Boolean) -> NodeTree,
    ): Probed? {
        val slice = newText.subSequence(winStart, winEndNew)
        val sliceRoot = parseFull(slice, script)
        var candidate: NodeTree? = null
        for (child in sliceRoot.children) {
            if (child.start == child.end) continue
            if (candidate != null) return null
            candidate = child
        }
        val probed = candidate ?: return null
        if (probed.kind != declaration.kind) return null
        if (probed.start != 0) return null
        if (probed.end != slice.length) return null
        if (sliceRoot.tokensPropres.isNotEmpty()) return null
        if (hasErrorAtEnd(probed, slice.length)) return null
        return Probed(probed, sliceRoot)
    }

    /**
     * Une erreur (marqueur ou élément fermé) qui ATTEINT l'extrémité de la
     * tranche : la re-parse a refermé la fenêtre sur une fin NON terminée —
     * la vraie structure du texte complet déborde la fenêtre.
     */
    private fun hasErrorAtEnd(node: NodeTree, end: Int): Boolean {
        if (node.messageError != null && node.end == end) return true
        return node.children.any { hasErrorAtEnd(it, end) }
    }

    // ------------------------------------------------------------------
    // Le recollement.
    // ------------------------------------------------------------------

    /**
     * Recolle l'arbre : le nœud sondé prend la place de la fenêtre (ses
     * offsets translatés — le sondage l'a rendu dans le repère de son
     * gabarit), les nœuds AU-DELÀ glissent du delta de l'édition, les
     * CONTENANTS sur le chemin sont reconstruits (leurs enfants
     * reclassés, leurs jetons propres tri-partagés, leurs textes
     * canoniques refondus) — la racine regagne ses commentaires.
     *
     * @return l'arbre recollé, ou `null` au moindre imprévu (un nœud à
     * cheval sur la fenêtre — jamais observé) : l'honnêteté commande
     * alors la re-parse complète.
     */
    private fun resplice(
        root: NodeTree,
        windowNode: NodeTree,
        probedNode: NodeTree,
        probeRoot: NodeTree,
        winStart: Int,
        winEndOld: Int,
        delta: Int,
        newLength: Int,
    ): NodeTree? {
        // Le nœud sondé vit dans le repère du sondage (le préfixe du
        // gabarit pour un membre, 0 pour un top-level) : sa translation
        // ramène son premier offset au début de la fenêtre.
        val probePrefix = probedNode.start
        val replacement = shiftTree(probedNode, winStart - probePrefix, windowNode.startTokens)
        val deltaTokens = (probedNode.endTokens - probedNode.startTokens) -
            (windowNode.endTokens - windowNode.startTokens)

        fun rebuild(current: NodeTree): NodeTree? {
            if (current === windowNode) return replacement
            if (current.end <= winStart) return current
            if (current.start >= winEndOld) return shiftTree(current, delta, deltaTokens)
            // Un nœud qui chevauche la fenêtre SANS la contenir :
            // impossible par construction (règle stricte) — re-parse complète.
            if (current.start > winStart || current.end < winEndOld) return null
            val children = ArrayList<NodeTree>(current.children.size)
            for (child in current.children) {
                val rebuilt = rebuild(child) ?: return null
                children.add(rebuilt)
            }
            val own = ArrayList<TokenRaw>(current.tokensPropres.size)
            for (token in current.tokensPropres) {
                when {
                    token.end <= winStart -> own.add(token)
                    token.start >= winEndOld -> own.add(shiftToken(token, delta))
                    // Un jeton libre DANS la fenêtre : la fenêtre n'était
                    // pas étanche — re-parse complète.
                    else -> return null
                }
            }
            return NodeTree(
                kind = current.kind,
                start = current.start,
                end = current.end + delta,
                startTokens = current.startTokens,
                endTokens = current.endTokens + deltaTokens,
                messageError = current.messageError,
                children = children,
                tokensPropres = own,
                textCanonique = mergeCanonical(children, own),
                comments = if (current === root) {
                    mergedComments(current.comments, probeRoot.comments, winStart, winStart - probePrefix, winEndOld, delta)
                } else {
                    emptyList()
                },
            )
        }

        val rebuiltRoot = rebuild(root) ?: return null
        if (rebuiltRoot.end != newLength) return null
        return rebuiltRoot
    }

    /**
     * Le texte canonique d'un conteneur reconstruit : la fusion dans
     * l'ordre du document des textes canoniques de ses enfants et de ses
     * jetons propres (la reconstitution exacte de [TreeSyntaxique] —
     * la preuve d'identité du corpus l'éprouve).
     */
    private fun mergeCanonical(children: List<NodeTree>, own: List<TokenRaw>): String {
        return buildString {
            var indexChild = 0
            var indexToken = 0
            while (indexChild < children.size || indexToken < own.size) {
                val nextChild = children.getOrNull(indexChild)
                val nextToken = own.getOrNull(indexToken)
                val childFirst = nextToken == null || (nextChild != null && nextChild.start <= nextToken.start)
                if (childFirst && nextChild != null) {
                    append(nextChild.textCanonique)
                    indexChild++
                } else if (nextToken != null) {
                    append(nextToken.text)
                    indexToken++
                } else {
                    break
                }
            }
        }
    }

    /**
     * Les commentaires de la racine : intacts avant la fenêtre, repris du
     * sondage pour la fenêtre (translatés du repère du sondage),
     * translatés après.
     */
    private fun mergedComments(
        oldComments: List<TokenRaw>,
        probeComments: List<TokenRaw>,
        winStart: Int,
        probeShift: Int,
        winEndOld: Int,
        delta: Int,
    ): List<TokenRaw> {
        val merged = ArrayList<TokenRaw>(oldComments.size + probeComments.size)
        for (comment in oldComments) {
            when {
                comment.end <= winStart -> merged.add(comment)
                comment.start >= winEndOld -> merged.add(shiftToken(comment, delta))
                // Un commentaire dans la fenêtre : remplacé par ceux du
                // sondage (ci-dessous).
            }
        }
        for (comment in probeComments) {
            merged.add(shiftToken(comment, probeShift))
        }
        merged.sortBy { it.start }
        return merged
    }

    /**
     * Translate TOUS les offsets d'un nœud (et de sa descendance) — le
     * partage structurel s'arrête aux nœuds translatés : leurs enfants
     * sont recopiés avec eux.
     *
     * @param node le nœud à translater ;
     * @param offset le glissement d'offsets (caractères) ;
     * @param tokens le glissement d'indices de jetons ;
     * @return la copie translatée (le nœud d'origine reste intact).
     */
    private fun shiftTree(node: NodeTree, offset: Int, tokens: Int): NodeTree {
        return NodeTree(
            kind = node.kind,
            start = node.start + offset,
            end = node.end + offset,
            startTokens = node.startTokens + tokens,
            endTokens = node.endTokens + tokens,
            messageError = node.messageError,
            children = if (node.children.isEmpty()) {
                node.children
            } else {
                node.children.map { shiftTree(it, offset, tokens) }
            },
            tokensPropres = if (node.tokensPropres.isEmpty()) {
                node.tokensPropres
            } else {
                node.tokensPropres.map { shiftToken(it, offset) }
            },
            textCanonique = node.textCanonique,
            comments = emptyList(),
        )
    }

    /**
     * Translate un jeton isolé (offsets de caractères uniquement).
     */
    private fun shiftToken(token: TokenRaw, offset: Int): TokenRaw {
        return TokenRaw(
            kind = token.kind,
            text = token.text,
            start = token.start + offset,
            end = token.end + offset,
        )
    }
}
