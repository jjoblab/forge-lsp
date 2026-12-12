// forge-lsp — le CONTEXTE COMPOSE (chantier H2 du plan de parité Kotlin —
// docs/plan-parite-kotlin.md §5-H2). Code NEUF jjoblab (clean-room) :
// la preuve partagée du contexte composable — l'annotation `@Composable`
// du RUNTIME résolue par IMPORT EXACT du document (jamais par homonymie
// de nom simple : un `@Composable` d'un autre paquet n'est pas le plugin
// Compose). Deux consommateurs : le diagnostic `kt.composableInvocation`
// ([DiagnosticsElargis]) et le BOOST DE RANGEMENT du pipeline
// ([CompletionPipeline] — les candidates composites montent dans un
// contexte composable, miroir du peseur de contexte de la référence).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.kt.KtDirectiveImport
import jo.forge.lsp.engine.kotlin.parse.kt.KtFile
import jo.forge.lsp.engine.kotlin.resolve.CallableProject
import jo.forge.lsp.engine.kotlin.resolve.ModelProject
import jo.forge.lsp.engine.kotlin.resolve.UniversPreuves
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * La preuve du contexte COMPOSE (chantier H2) : les helpers partagés du
 * diagnostic et du boost — tous conservateurs D3 (une annotation non
 * résolue par import exact du document courant N'EST PAS le Compose du
 * runtime ; une callable d'un AUTRE document porte des noms d'annotation
 * écrits dont les imports sont inconnus — silence).
 */
internal object ComposeContext {

    /** FQCN de l'annotation `@Composable` (le runtime Compose). */
    internal const val FQCN_COMPOSABLE: String = "androidx.compose.runtime.Composable"

    /**
     * Le nom EFFECTIF d'une directive d'import (alias, sinon dernier
     * segment) — `import androidx.compose.runtime.Composable as C` y
     * répond `C`.
     */
    private fun nameEffectif(directive: KtDirectiveImport): String? {
        directive.alias()?.let { return it }
        val path = directive.nameQualifie() ?: return null
        return path.substringAfterLast('.').ifEmpty { null }
    }

    /**
     * L'usage d'annotation écrit résout-il au `@Composable` DU RUNTIME :
     * un nom PLEIN s'y compare directement ; un nom COURT s'y résout par
     * IMPORT EXACT du document (l'alias compris).
     *
     * @param usage le nom ÉCRIT de l'annotation (`Composable`,
     * `androidx.compose.runtime.Composable`) ;
     * @param tree l'arbre du document (ses directives d'import) ;
     * @return `true` si l'usage dénote le `@Composable` du runtime.
     */
    private fun usageEstCompose(usage: String, tree: KtFile): Boolean {
        if ('.' in usage) return usage == FQCN_COMPOSABLE
        for (directive in tree.imports()) {
            if (directive.isJoker()) continue
            if (nameEffectif(directive) == usage &&
                directive.nameQualifie() == FQCN_COMPOSABLE
            ) {
                return true
            }
        }
        return false
    }

    /**
     * La déclaration porte-t-elle l'annotation `@Composable` DU RUNTIME
     * (chantier H2) : un usage de SA MODIFIER_LIST résolu par import
     * exact du document.
     *
     * @param declaration la déclaration candidate (une fonction) ;
     * @param tree l'arbre du document (ses directives d'import) ;
     * @return `true` si `@Composable` du runtime y est écrit.
     */
    internal fun holderComposable(declaration: NodeTree, tree: KtFile): Boolean {
        val usages = declaration.children
            .filter { it.kind == KtNodeTypes.MODIFIER_LIST }
            .flatMap { list -> list.children }
            .filter { it.kind == KtNodeTypes.ANNOTATION_ENTRY }
            .mapNotNull { entry ->
                entry.textCanonique.removePrefix("@").substringBefore('(').trim().ifEmpty { null }
            }
        return usages.any { usageEstCompose(it, tree) }
    }

    /**
     * La CALLABLE est-elle PROUVÉE composable : une FONCTION du
     * DOCUMENT COURANT (`uri` vide — les annotations d'un autre document
     * se résolvent par SES imports, inconnus ici : silence D3) dont
     * l'annotation résout au `@Composable` du runtime par les imports du
     * document courant.
     *
     * @param callable la candidate du modèle ;
     * @param univers l'univers (l'arbre du document courant) ;
     * @return `true` si la preuve tient.
     */
    internal fun estComposable(callable: CallableProject, univers: UniversPreuves): Boolean {
        if (!callable.isFunction) return false
        if (callable.uri.isNotEmpty()) return false
        return callable.annotationsFqcn.any { usageEstCompose(it, univers.tree) }
    }

    /**
     * Le caret vit-il dans un contexte COMPOSABLE : la plus profonde
     * fonction englobante porte `@Composable` du runtime (le rangement
     * s'y booste ; la LAMBDA frontière ne coupe PAS ici — sur-boost est
     * un ordre, jamais un mensonge de preuve).
     *
     * @param tree l'arbre du document ;
     * @param deplacement l'offset du caret ;
     * @return `true` en contexte composable.
     */
    internal fun contextComposable(tree: KtFile, move: Int): Boolean {
        var porteuse: NodeTree? = null
        fun walk(node: NodeTree) {
            if (move < node.start || move > node.end) return
            if (node.kind == KtNodeTypes.FUN) porteuse = node
            node.children.forEach(::walk)
        }
        walk(tree.node)
        return porteuse?.let { holderComposable(it, tree) } ?: false
    }

    /**
     * Les NOMS composites boostés au préfixe (le boost de rangement du
     * chantier H2) : les fonctions composables PROUVÉES du document
     * courant dont le nom répond au préfixe frappé.
     *
     * @param model le modèle du projet (les appelables) ;
     * @param univers l'univers (l'arbre du document) ;
     * @param prefixe le préfixe frappé (éventuellement vide) ;
     * @return les noms à booster ; vide sans preuve.
     */
    internal fun nomsBoostes(model: ModelProject, univers: UniversPreuves, prefix: String): Set<String> {
        val boostes = HashSet<String>()
        for (name in model.namesCallables()) {
            if (prefix.isNotEmpty() && !name.startsWith(prefix, ignoreCase = true)) continue
            if (model.callables(name, univers.pkg).any { estComposable(it, univers) }) {
                boostes.add(name)
            }
        }
        return boostes
    }
}
