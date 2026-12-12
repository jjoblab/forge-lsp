package jo.forge.lsp.core

import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentSyncOptions
import org.eclipse.lsp4j.jsonrpc.messages.Either

/**
 * La fusion des capacités déclarées par les engines (ADR 0007) : champ par
 * champ, la PREMIÈRE contribution posée gagne (le serveur reste maître de
 * `textDocumentSync` et du bloc `workspace`, jamais écrasés ici) ; les
 * fournisseurs de LISTES (executeCommand, codeActions…) se cumulent en
 * dédupliquant.
 *
 * Lot L4 : un engine par langage dans `server-java`/`server-kotlin`/
 * `server-xml` — les collisions ne surviennent que dans `server-all`, où
 * les capacités par document sont de toute façon indiscernables côté
 * client (le serveur unique sert les trois langages).
 */
internal object CapabilitiesMerger {

    /** Fusionne [contribution] dans [cible] (premier posant gagnant). */
    public fun merge(contribution: ServerCapabilities, cible: ServerCapabilities) {
        // textDocumentSync : le GENRE (Incremental) reste au SERVEUR, mais
        // les OPTIONS d'un moteur (save includeText, willSaveWaitUntil —
        // « optimize imports on save » du moteur Kotlin, ADR 0009) traversent :
        // sans elles, la participation à la sauvegarde serait perdue.
        if (cible.textDocumentSync == null) {
            cible.textDocumentSync = contribution.textDocumentSync
        } else {
            val options = (contribution.textDocumentSync?.right) ?: null
            if (options != null) {
                val genre =
                    cible.textDocumentSync?.left
                        ?: (cible.textDocumentSync?.right as? TextDocumentSyncOptions)?.change
                val fusionnees = TextDocumentSyncOptions()
                fusionnees.openClose = true
                fusionnees.change = genre
                fusionnees.save = options.save
                fusionnees.willSave = options.willSave
                fusionnees.willSaveWaitUntil = options.willSaveWaitUntil
                cible.textDocumentSync = Either.forRight(fusionnees)
            }
        }
        // workspace : propriété du SERVEUR, jamais écrasé.
        // Les DÉCLENCHEURS se CUMULENT (le terrain de JoIDE : le « ( » du
        // moteur Kotlin se perdait à la fusion — Java premier posant gagnait,
        // la parenthèse ouvrante n'ouvrait JAMAIS la complétion des membres) :
        // chaque moteur dit CE qu'il sait compléter, l'union ordonnée y vit.
        if (cible.completionProvider == null) {
            cible.completionProvider = contribution.completionProvider
        } else if (contribution.completionProvider != null) {
            val existants = cible.completionProvider!!.triggerCharacters?.toMutableList() ?: mutableListOf()
            contribution.completionProvider?.triggerCharacters?.forEach { declencheur ->
                if (declencheur != null && declencheur !in existants) existants.add(declencheur)
            }
            cible.completionProvider!!.triggerCharacters = existants
        }
        if (cible.hoverProvider == null) cible.hoverProvider = contribution.hoverProvider
        if (cible.signatureHelpProvider == null) {
            cible.signatureHelpProvider = contribution.signatureHelpProvider
        } else if (contribution.signatureHelpProvider != null) {
            val existants = cible.signatureHelpProvider!!.triggerCharacters?.toMutableList() ?: mutableListOf()
            contribution.signatureHelpProvider?.triggerCharacters?.forEach { declencheur ->
                if (declencheur != null && declencheur !in existants) existants.add(declencheur)
            }
            cible.signatureHelpProvider!!.triggerCharacters = existants
        }
        if (cible.definitionProvider == null) cible.definitionProvider = contribution.definitionProvider
        if (cible.declarationProvider == null) cible.declarationProvider = contribution.declarationProvider
        if (cible.typeDefinitionProvider == null) cible.typeDefinitionProvider = contribution.typeDefinitionProvider
        if (cible.implementationProvider == null) cible.implementationProvider = contribution.implementationProvider
        if (cible.referencesProvider == null) cible.referencesProvider = contribution.referencesProvider
        if (cible.documentHighlightProvider == null) cible.documentHighlightProvider = contribution.documentHighlightProvider
        if (cible.documentSymbolProvider == null) cible.documentSymbolProvider = contribution.documentSymbolProvider
        if (cible.workspaceSymbolProvider == null) cible.workspaceSymbolProvider = contribution.workspaceSymbolProvider
        if (cible.codeActionProvider == null) cible.codeActionProvider = contribution.codeActionProvider
        if (cible.codeLensProvider == null) cible.codeLensProvider = contribution.codeLensProvider
        if (cible.documentFormattingProvider == null) cible.documentFormattingProvider = contribution.documentFormattingProvider
        if (cible.documentRangeFormattingProvider == null) cible.documentRangeFormattingProvider = contribution.documentRangeFormattingProvider
        if (cible.documentOnTypeFormattingProvider == null) cible.documentOnTypeFormattingProvider = contribution.documentOnTypeFormattingProvider
        if (cible.renameProvider == null) cible.renameProvider = contribution.renameProvider
        if (cible.foldingRangeProvider == null) cible.foldingRangeProvider = contribution.foldingRangeProvider
        if (cible.executeCommandProvider == null) {
            cible.executeCommandProvider = contribution.executeCommandProvider
        } else {
            // Cumul honnête : les commandes des engines se dédupliquent.
            val existantes = cible.executeCommandProvider!!.commands.toMutableList()
            contribution.executeCommandProvider?.commands?.forEach { commande ->
                if (commande !in existantes) existantes.add(commande)
            }
            cible.executeCommandProvider!!.commands = existantes
        }
        if (cible.selectionRangeProvider == null) cible.selectionRangeProvider = contribution.selectionRangeProvider
        // colorProvider : ajouté au lot L5 — le moteur XML est le premier à
        // contribuer les couleurs de document (documentColor/colorPresentation).
        if (cible.colorProvider == null) cible.colorProvider = contribution.colorProvider
        if (cible.callHierarchyProvider == null) cible.callHierarchyProvider = contribution.callHierarchyProvider
        if (cible.linkedEditingRangeProvider == null) cible.linkedEditingRangeProvider = contribution.linkedEditingRangeProvider
        if (cible.semanticTokensProvider == null) cible.semanticTokensProvider = contribution.semanticTokensProvider
        if (cible.monikerProvider == null) cible.monikerProvider = contribution.monikerProvider
        if (cible.typeHierarchyProvider == null) cible.typeHierarchyProvider = contribution.typeHierarchyProvider
        if (cible.inlineValueProvider == null) cible.inlineValueProvider = contribution.inlineValueProvider
        if (cible.inlayHintProvider == null) cible.inlayHintProvider = contribution.inlayHintProvider
        if (cible.diagnosticProvider == null) cible.diagnosticProvider = contribution.diagnosticProvider
    }

    /** L'utilitaire Either de lsp4j pour les fournisseurs booléens. */
    public fun booleen(valeur: Boolean): Either<Boolean, Unit> = Either.forLeft(valeur)
}
