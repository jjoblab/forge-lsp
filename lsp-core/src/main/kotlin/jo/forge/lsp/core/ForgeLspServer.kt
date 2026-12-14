package jo.forge.lsp.core

import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CompletableFuture
import org.eclipse.lsp4j.ApplyWorkspaceEditParams
import org.eclipse.lsp4j.ApplyWorkspaceEditResponse
import org.eclipse.lsp4j.CallHierarchyIncomingCallsParams
import org.eclipse.lsp4j.CallHierarchyItem
import org.eclipse.lsp4j.CallHierarchyOutgoingCallsParams
import org.eclipse.lsp4j.CallHierarchyPrepareParams
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.CodeAction
import org.eclipse.lsp4j.CodeActionParams
import org.eclipse.lsp4j.CodeLens
import org.eclipse.lsp4j.CodeLensParams
import org.eclipse.lsp4j.Command
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionList
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.ConfigurationParams
import org.eclipse.lsp4j.DeclarationParams
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.DidChangeConfigurationParams
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidChangeWatchedFilesParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.DocumentDiagnosticParams
import org.eclipse.lsp4j.DocumentDiagnosticReport
import org.eclipse.lsp4j.DocumentFormattingParams
import org.eclipse.lsp4j.DocumentHighlight
import org.eclipse.lsp4j.DocumentHighlightParams
import org.eclipse.lsp4j.DocumentLink
import org.eclipse.lsp4j.DocumentLinkParams
import org.eclipse.lsp4j.DocumentOnTypeFormattingParams
import org.eclipse.lsp4j.DocumentRangeFormattingParams
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.DocumentSymbolParams
import org.eclipse.lsp4j.ExecuteCommandParams
import org.eclipse.lsp4j.FoldingRange
import org.eclipse.lsp4j.FoldingRangeRequestParams
import org.eclipse.lsp4j.Hover
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.ImplementationParams
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializeResult
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.InlayHint
import org.eclipse.lsp4j.InlayHintParams
import org.eclipse.lsp4j.LinkedEditingRangeParams
import org.eclipse.lsp4j.LinkedEditingRanges
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.LocationLink
import org.eclipse.lsp4j.LogTraceParams
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.MessageType
import org.eclipse.lsp4j.Moniker
import org.eclipse.lsp4j.MonikerParams
import org.eclipse.lsp4j.ParameterInformation
import org.eclipse.lsp4j.PrepareRenameDefaultBehavior
import org.eclipse.lsp4j.PrepareRenameParams
import org.eclipse.lsp4j.PrepareRenameResult
import org.eclipse.lsp4j.ProgressParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.ReferenceParams
import org.eclipse.lsp4j.RegistrationParams
import org.eclipse.lsp4j.RenameFilesParams
import org.eclipse.lsp4j.RenameParams
import org.eclipse.lsp4j.SelectionRange
import org.eclipse.lsp4j.SelectionRangeParams
import org.eclipse.lsp4j.SemanticTokens
import org.eclipse.lsp4j.SemanticTokensParams
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.ShowDocumentParams
import org.eclipse.lsp4j.ShowDocumentResult
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.SignatureHelp
import org.eclipse.lsp4j.SignatureHelpParams
import org.eclipse.lsp4j.SymbolInformation
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.TextDocumentPositionParams
import org.eclipse.lsp4j.TextDocumentSyncKind
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.TypeHierarchyItem
import org.eclipse.lsp4j.TypeHierarchyPrepareParams
import org.eclipse.lsp4j.TypeHierarchySubtypesParams
import org.eclipse.lsp4j.TypeHierarchySupertypesParams
import org.eclipse.lsp4j.UnregistrationParams
import org.eclipse.lsp4j.WillSaveTextDocumentParams
import org.eclipse.lsp4j.WorkDoneProgressCreateParams
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.WorkspaceFolder
import org.eclipse.lsp4j.WorkspaceFoldersOptions
import org.eclipse.lsp4j.WorkspaceServerCapabilities
import org.eclipse.lsp4j.WorkspaceSymbol
import org.eclipse.lsp4j.WorkspaceSymbolParams
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.jsonrpc.messages.Either3
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest
import org.eclipse.lsp4j.jsonrpc.services.JsonSegment
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageClientAware
import org.eclipse.lsp4j.services.LanguageServer
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import jo.forge.lsp.core.documents.DocumentStore
import jo.forge.lsp.core.model.ModelManager
import jo.forge.lsp.core.scheduler.Scheduler
import kotlin.jvm.optionals.getOrNull

/**
 * Le client forge-lsp : le client LSP standard PLUS la notification
 * `forgeLsp/workspace/changed` (serveur → client : modèle remplacé,
 * modules touchés). L'interface distante du lanceur EST ce type.
 */
public interface ForgeLspClient : LanguageClient {
    @JsonNotification("forgeLsp/workspace/changed")
    public fun workspaceChanged(params: WorkspaceChangedParams)
}

/** Paramètres de forgeLsp/workspace/changed. */
public data class WorkspaceChangedParams(
    public val origin: String,
    public val changedModules: List<String>,
    public val generation: Int,
)

/** La réponse de forgeLsp/workspace/status et forgeLsp/workspace/refresh. */
public data class WorkspaceStatus(
    public val schemaVersion: String?,
    public val modelOrigin: String?,
    public val degraded: Boolean,
    public val moduleIds: List<String>,
    public val warnings: List<String>,
    public val freshnessUpToDate: Boolean?,
    public val generation: Int,
    public val requestsInFlight: Int,
    public val usedHeapMb: Long,
    public val heapLimitMb: Long,
    public val lowMemory: Boolean,
    public val evictions: Long,
    public val uptimeMs: Long,
)

/**
 * Les requêtes personnalisées forgeLsp/ (prompt §5.3) — portées par le
 * serveur lui-même (lsp4j n'accepte qu'un service local : le serveur
 * implémente cette interface à côté de LanguageServer).
 */
@JsonSegment("forgeLsp")
public interface ForgeLspRequests {
    @JsonRequest("workspace/status")
    public fun workspaceStatus(): CompletableFuture<WorkspaceStatus>

    /** Rechargement forcé du modèle (annulable comme toute requête). */
    @JsonRequest("workspace/refresh")
    public fun workspaceRefresh(): CompletableFuture<WorkspaceStatus>
}

/**
 * Le serveur forge-lsp (§8) : cycle de vie, documents, annulation, modèle.
 *
 * `initialize` ne fait AUCUN travail lourd : les capacités sont déclarées
 * (celles du serveur PLUS la fusion des contributions des engines —
 * ADR 0007), le modèle se charge en tâche de fond (jamais d'attente
 * d'index sur le chemin d'initialisation — cible < 300 ms).
 *
 * ROUTAGE (ADR 0007) : chaque requête riche est déléguée à l'engine du
 * LANGAGE du document (languageId capté à didOpen, repli par extension
 * de fichier) ; sans engine pour le langage, la réponse par défaut de
 * lsp4j (null) est la réponse honnête du protocole.
 */
public open class ForgeLspServer(
    private val modelManager: ModelManager,
    private val scheduler: Scheduler,
    private val engines: EngineRegistry,
    public val options: ServerOptions,
) : LanguageServer, TextDocumentService, WorkspaceService, ForgeLspRequests,
    ExperimentalRequests, LanguageClientAware {

    /** Le client branché par le lanceur (ForgeLspClient : notification changed). */
    public var client: ForgeLspClient?
        get() = clientInterne
        set(valeur) {
            clientInterne = valeur
            // ADR 0007 : le client atteint aussi les engines (publications
            // de diagnostics, messages) — un engine qui échoue ici est
            // isolé (l'assembleur ne meurt pas d'un moteur absent).
            if (valeur != null) engines.connectAll(valeur)
        }

    private var clientInterne: ForgeLspClient? = null

    /**
     * LE CHEMIN STANDARD du client (lsp4j, `LanguageClientAware`) — le
     * pont in-process des éditeurs embarqués l'appelle APRÈS le lancement
     * du serveur (le `beside()` de Pigma ne branche le client QUE si le
     * serveur expose cette interface ; lsp4j lui-même ne le câble JAMAIS
     * à la place du lanceur). Sans lui, un hôte in-process ne recevrait
     * NI diagnostics publiés, NI messages, NI `workspace/applyEdit` : les
     * popups d'import nourries par les diagnostics du serveur seraient
     * vides, la gouttière muette.
     *
     * Un client `ForgeLspClient` passe DIRECT (le canal forgeLsp/changed
     * vit) ; un client standard est ENVELOPPÉ : tout le protocole y va,
     * seule la notification `forgeLsp/workspace/changed` ne peut pas —
     * l'interface standard ne la connaît pas (dégradation honnête,
     * documentée dans `docs/editeurs/pigma.md`).
     */
    override fun connect(client: LanguageClient) {
        this.client = client as? ForgeLspClient ?: ClientSansChanged(client)
    }

    /**
     * L'enveloppe d'un client STANDARD en `ForgeLspClient` : chaque
     * requête et notification du protocole part au client enveloppé —
     * sauf `forgeLsp/workspace/changed`, propre au canal forge, qui ne
     * peut pas voyager sur une interface qui ne la déclare pas.
     */
    private class ClientSansChanged(private val delegate: LanguageClient) : ForgeLspClient {

        override fun telemetryEvent(object_: Any?): Unit = delegate.telemetryEvent(object_)

        override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams): Unit =
            delegate.publishDiagnostics(diagnostics)

        override fun showMessage(messageParams: MessageParams): Unit =
            delegate.showMessage(messageParams)

        override fun showMessageRequest(requestParams: ShowMessageRequestParams):
            CompletableFuture<MessageActionItem> = delegate.showMessageRequest(requestParams)

        override fun logMessage(messageParams: MessageParams): Unit =
            delegate.logMessage(messageParams)

        override fun applyEdit(params: ApplyWorkspaceEditParams):
            CompletableFuture<ApplyWorkspaceEditResponse> = delegate.applyEdit(params)

        override fun registerCapability(params: RegistrationParams): CompletableFuture<Void> =
            delegate.registerCapability(params)

        override fun unregisterCapability(params: UnregistrationParams): CompletableFuture<Void> =
            delegate.unregisterCapability(params)

        override fun showDocument(params: ShowDocumentParams):
            CompletableFuture<ShowDocumentResult> = delegate.showDocument(params)

        override fun workspaceFolders(): CompletableFuture<List<WorkspaceFolder>> =
            delegate.workspaceFolders()

        override fun configuration(configurationParams: ConfigurationParams) =
            delegate.configuration(configurationParams)

        override fun createProgress(params: WorkDoneProgressCreateParams): CompletableFuture<Void> =
            delegate.createProgress(params)

        override fun notifyProgress(params: ProgressParams): Unit =
            delegate.notifyProgress(params)

        override fun logTrace(params: LogTraceParams): Unit = delegate.logTrace(params)

        override fun refreshSemanticTokens(): CompletableFuture<Void> =
            delegate.refreshSemanticTokens()

        override fun refreshCodeLenses(): CompletableFuture<Void> =
            delegate.refreshCodeLenses()

        override fun refreshInlayHints(): CompletableFuture<Void> =
            delegate.refreshInlayHints()

        override fun refreshInlineValues(): CompletableFuture<Void> =
            delegate.refreshInlineValues()

        override fun refreshDiagnostics(): CompletableFuture<Void> =
            delegate.refreshDiagnostics()

        /** Le canal forge ne vit pas sur une interface standard : silence. */
        override fun workspaceChanged(params: WorkspaceChangedParams): Unit = Unit
    }

    /** Le magasin des documents ouverts (incrémental UTF-16, repli disque). */
    public val documents: DocumentStore = DocumentStore()

    /**
     * La racine de l'espace de travail annoncée par le client (rootUri de
     * initialize, lot L8) — le lanceur y découvre les fournisseurs quand
     * --workspace est absent ; null si le client n'a rien annoncé.
     */
    @Volatile public var racineAnnoncee: Path? = null
        private set

    init {
        // La REPRISE après crash d'un moteur (lot L8) : le nouveau moteur
        // est renourri par le registre (client + instantané courant) ; le
        // serveur y REJOUE les documents ouverts de son langage — sans ce
        // rejeu, l'engine neuf servirait des diagnostics sur un vide.
        engines.onEngineRestarted = { nouveau -> rejouerDocumentsOuverts(nouveau) }
    }

    /** Rejoue les didOpen des documents OUVERTS du langage du moteur repris. */
    private fun rejouerDocumentsOuverts(engine: LanguageEngine) {
        val service = engine.textDocumentService() ?: return
        for (document in documents.openDocuments()) {
            if (document.languageId != engine.languageId) continue
            runCatching {
                service.didOpen(
                    DidOpenTextDocumentParams(
                        TextDocumentItem(document.uri, document.languageId, document.version, document.content),
                    ),
                )
            }
        }
    }

    private val startedAt = System.currentTimeMillis()

    // ------------------------------------------------------------------
    // Cycle de vie (LanguageServer)
    // ------------------------------------------------------------------

    override fun getTextDocumentService(): TextDocumentService = this

    override fun getWorkspaceService(): WorkspaceService = this

    override fun initialize(params: InitializeParams): CompletableFuture<InitializeResult> {
        // La racine annoncée par le client (lot L8) : le lanceur y découvre
        // les fournisseurs quand --workspace est absent — captée ICI (avant
        // le chargement du modèle, qui suit initialized).
        params.rootUri?.let { uri ->
            runCatching { racineAnnoncee = Path.of(java.net.URI(uri)).toAbsolutePath() }
        }
        // Le modèle annoncé par le client (initializationOptions.workspaceModel
        // — chemin ou contenu) : LA volonté explicite du client, rendue à la
        // source AVANT le premier chargement (elle prime sur la découverte,
        // comme --workspace prime sur rootUri — ADR 0012).
        ModeleInitialClient.parse(params.initializationOptions)?.let { (chemin, contenu) ->
            modelManager.announceClientModel(chemin, contenu)
        }
        val capacites = ServerCapabilities()
        capacites.textDocumentSync = Either.forLeft(TextDocumentSyncKind.Incremental)
        capacites.workspace = WorkspaceServerCapabilities(
            WorkspaceFoldersOptions().apply { supported = false }
        )
        // ADR 0007 : la fusion des contributions des engines (le serveur
        // reste maître de textDocumentSync et du bloc workspace).
        CapabilitiesMerger.merge(engines.aggregatedCapabilities(), capacites)
        // ADR 0007 : les capacités du CLIENT traversent le serveur vers
        // les engines (négociation de forme du renommage, progression…).
        val capsClient: ClientCapabilities = params.capabilities ?: ClientCapabilities()
        engines.all.forEach { engine -> runCatching { engine.onClientCapabilities(capsClient) } }
        return CompletableFuture.completedFuture(InitializeResult(capacites))
    }

    override fun initialized(params: InitializedParams) {
        // Les écouteurs d'abord : le chargement de fond (ci-dessous) ne doit
        // jamais devancer l'installation de la notification changed.
        modelManager.onChanged { snapshot ->
            val previous = modelManager.snapshotOfGeneration(snapshot.generation - 1)
            val touches = (snapshot.moduleIds.toSet() - (previous?.moduleIds?.toSet() ?: emptySet())).sorted()
            clientInterne?.workspaceChanged(
                WorkspaceChangedParams(snapshot.origin, touches, snapshot.generation)
            )
            if (snapshot.degraded) {
                clientInterne?.showMessage(
                    MessageParams(MessageType.Info, "forge-lsp fonctionne en mode limité : ${snapshot.origin}")
                )
            }
            engines.broadcast(snapshot)
        }
        modelManager.startWatching()
        // Puis le chargement du modèle en tâche de fond : initialized est une
        // NOTIFICATION — le client n'attend pas derrière nous.
        scheduler.submit(Scheduler.Priority.INDEX) {
            modelManager.loadInitial()
        }
    }

    override fun shutdown(): CompletableFuture<Any> {
        modelManager.stop()
        engines.shutdownAll()
        scheduler.shutdown()
        return CompletableFuture.completedFuture(null)
    }

    override fun exit() {
        // Le lanceur ferme ses flux ; le processus sortira (LspServerFactory).
    }

    // ------------------------------------------------------------------
    // Annulation ($/cancelRequest)
    // ------------------------------------------------------------------

    // NOTE : lsp4j intercepte NATIVEMENT `$/cancelRequest` (RemoteEndpoint
    // annule le future de la requête en attente) — pas de gestionnaire ici.
    // Le Scheduler réagit à l'annulation du future en posant le jeton
    // coopératif (voir Scheduler.submitRequest) : le travail s'arrête à son
    // prochain point de coupure, et lsp4j répond -32800.

    // ------------------------------------------------------------------
    // Requêtes personnalisées forgeLsp/
    // ------------------------------------------------------------------

    override fun workspaceStatus(): CompletableFuture<WorkspaceStatus> =
        scheduler.submitRequest(UUID.randomUUID().toString(), Scheduler.Priority.TYPING) {
            statusNow()
        }

    override fun workspaceRefresh(): CompletableFuture<WorkspaceStatus> =
        scheduler.submitRequest(UUID.randomUUID().toString(), Scheduler.Priority.DIAGNOSTICS) { jeton ->
            modelManager.reload(jeton)
            statusNow()
        }

    internal fun statusNow(): WorkspaceStatus {
        val snapshot = modelManager.current
        val budget = modelManager.budget
        val fraicheur = modelManager.freshness()
        return WorkspaceStatus(
            schemaVersion = snapshot.model?.schemaVersion,
            modelOrigin = snapshot.origin,
            degraded = snapshot.degraded,
            moduleIds = snapshot.moduleIds,
            warnings = snapshot.problems.map { "${it.severity} ${it.pointer} : ${it.message}" },
            freshnessUpToDate = fraicheur?.upToDate,
            generation = snapshot.generation,
            requestsInFlight = scheduler.requestsInFlight,
            usedHeapMb = budget.usedHeapMb,
            heapLimitMb = budget.limitMb,
            lowMemory = budget.lowMemory,
            evictions = budget.evictionCount,
            uptimeMs = System.currentTimeMillis() - startedAt,
        )
    }

    // ------------------------------------------------------------------
    // Documents : magasin + délégation aux moteurs
    // ------------------------------------------------------------------

    override fun didOpen(params: DidOpenTextDocumentParams) {
        documents.didOpen(params)
        // ADR 0007 : la notification va à l'engine du LANGAGE du document,
        // pas à TOUS — la fumée multi-langages du lot L8 l'a prise de face
        // (dans server-all, le moteur Kotlin publiait du kt.syntax sur les
        // .java ouverts). Sans engine pour le langage : silence honnête.
        serviceFor(params.textDocument.uri)?.didOpen(params)
    }

    override fun didChange(params: DidChangeTextDocumentParams) {
        documents.didChange(params)
        serviceFor(params.textDocument.uri)?.didChange(params)
    }

    override fun didClose(params: DidCloseTextDocumentParams) {
        documents.didClose(params)
        serviceFor(params.textDocument.uri)?.didClose(params)
    }

    override fun didSave(params: DidSaveTextDocumentParams) {
        documents.didSave(params)
        serviceFor(params.textDocument.uri)?.didSave(params)
    }

    // ------------------------------------------------------------------
    // Routage des requêtes (ADR 0007) : l'engine du langage du document
    // ------------------------------------------------------------------

    /**
     * Le service de documents de l'engine chargé d'un URI : languageId du
     * document ouvert d'abord, extension du fichier en repli (document
     * fermé — requête sur l'état du disque). Null = réponse honnête null.
     */
    private fun serviceFor(uri: String?): TextDocumentService? {
        if (uri == null) return null
        val langue = documents.languageOf(uri) ?: langueParExtension(uri) ?: return null
        return engines.byLanguage(langue)?.textDocumentService()
    }

    /** Le languageId déduit de l'extension du fichier (repli honnête). */
    internal fun langueParExtension(uri: String): String? = when {
        uri.endsWith(".java", ignoreCase = true) -> "java"
        uri.endsWith(".kt", ignoreCase = true) || uri.endsWith(".kts", ignoreCase = true) -> "kotlin"
        uri.endsWith(".xml", ignoreCase = true) -> "xml"
        else -> null
    }

    /**
     * Le premier service de documents disponible (les requêtes SANS
     * document porteur — resolve*, symbol — vont au premier engine ;
     * l'assemblage multi-langages les affinera, L8).
     */
    private fun premierService(): TextDocumentService? =
        engines.all.firstNotNullOfOrNull { it.textDocumentService() }

    /** Le premier service d'espace de travail disponible (symbol/resolve). */
    private fun premierWorkspaceService(): WorkspaceService? =
        engines.all.firstNotNullOfOrNull { it.workspaceService() }

    // ------------------------------------------------------------------
    // Les requêtes EXPÉRIMENTALES (chantier B de l'éditeur) : le contrat
    // commun [ExperimentalRequests], délégué au moteur du document —
    // un moteur qui ne l'implémente pas répond la liste vide / la
    // source nulle (la réponse honnête, jamais l'exception).
    // ------------------------------------------------------------------

    override fun superDefinition(params: TextDocumentPositionParams):
        CompletableFuture<List<SuperTargetWire>> =
        ExperimentalRoutes.superDefinition(serviceFor(params.textDocument.uri), params)

    override fun decompiledSource(params: ParamsFqcnWire):
        CompletableFuture<SourceDecompiledWire> =
        ExperimentalRoutes.decompiledSource(
            engines.all.mapNotNull { it.textDocumentService() },
            params,
        )

    override fun completion(params: CompletionParams): CompletableFuture<Either<List<CompletionItem>, CompletionList>> =
        serviceFor(params.textDocument.uri)?.completion(params) ?: CompletableFuture.completedFuture(null)

    override fun resolveCompletionItem(unresolved: CompletionItem): CompletableFuture<CompletionItem> =
        premierService()?.resolveCompletionItem(unresolved) ?: CompletableFuture.completedFuture(null)

    override fun hover(params: HoverParams): CompletableFuture<Hover> =
        serviceFor(params.textDocument.uri)?.hover(params) ?: CompletableFuture.completedFuture(null)

    override fun signatureHelp(params: SignatureHelpParams): CompletableFuture<SignatureHelp> =
        serviceFor(params.textDocument.uri)?.signatureHelp(params) ?: CompletableFuture.completedFuture(null)

    override fun definition(params: DefinitionParams): CompletableFuture<Either<List<Location>, List<LocationLink>>> =
        serviceFor(params.textDocument.uri)?.definition(params) ?: CompletableFuture.completedFuture(null)

    override fun declaration(params: DeclarationParams): CompletableFuture<Either<List<Location>, List<LocationLink>>> =
        serviceFor(params.textDocument.uri)?.declaration(params) ?: CompletableFuture.completedFuture(null)

    override fun typeDefinition(params: org.eclipse.lsp4j.TypeDefinitionParams): CompletableFuture<Either<List<Location>, List<LocationLink>>> =
        serviceFor(params.textDocument.uri)?.typeDefinition(params) ?: CompletableFuture.completedFuture(null)

    override fun implementation(params: ImplementationParams): CompletableFuture<Either<List<Location>, List<LocationLink>>> =
        serviceFor(params.textDocument.uri)?.implementation(params) ?: CompletableFuture.completedFuture(null)

    override fun references(params: ReferenceParams): CompletableFuture<List<Location>> =
        serviceFor(params.textDocument.uri)?.references(params) ?: CompletableFuture.completedFuture(null)

    override fun documentHighlight(params: DocumentHighlightParams): CompletableFuture<List<DocumentHighlight>> =
        serviceFor(params.textDocument.uri)?.documentHighlight(params) ?: CompletableFuture.completedFuture(null)

    override fun documentSymbol(params: DocumentSymbolParams): CompletableFuture<List<Either<SymbolInformation, DocumentSymbol>>> =
        serviceFor(params.textDocument.uri)?.documentSymbol(params) ?: CompletableFuture.completedFuture(null)

    override fun symbol(params: WorkspaceSymbolParams): CompletableFuture<Either<List<SymbolInformation>, List<WorkspaceSymbol>>> =
        premierWorkspaceService()?.symbol(params) ?: CompletableFuture.completedFuture(null)

    override fun resolveWorkspaceSymbol(unresolved: WorkspaceSymbol): CompletableFuture<WorkspaceSymbol> =
        premierWorkspaceService()?.resolveWorkspaceSymbol(unresolved) ?: CompletableFuture.completedFuture(null)

    override fun codeAction(params: CodeActionParams): CompletableFuture<List<Either<Command, CodeAction>>> =
        serviceFor(params.textDocument.uri)?.codeAction(params) ?: CompletableFuture.completedFuture(null)

    override fun resolveCodeAction(unresolved: CodeAction): CompletableFuture<CodeAction> =
        premierService()?.resolveCodeAction(unresolved) ?: CompletableFuture.completedFuture(null)

    override fun codeLens(params: CodeLensParams): CompletableFuture<List<CodeLens>> =
        serviceFor(params.textDocument.uri)?.codeLens(params) ?: CompletableFuture.completedFuture(null)

    override fun resolveCodeLens(unresolved: CodeLens): CompletableFuture<CodeLens> =
        premierService()?.resolveCodeLens(unresolved) ?: CompletableFuture.completedFuture(null)

    override fun documentLink(params: DocumentLinkParams): CompletableFuture<List<DocumentLink>> =
        serviceFor(params.textDocument.uri)?.documentLink(params) ?: CompletableFuture.completedFuture(null)

    override fun documentLinkResolve(params: DocumentLink): CompletableFuture<DocumentLink> =
        premierService()?.documentLinkResolve(params) ?: CompletableFuture.completedFuture(null)

    override fun documentColor(params: org.eclipse.lsp4j.DocumentColorParams): CompletableFuture<List<org.eclipse.lsp4j.ColorInformation>> =
        serviceFor(params.textDocument.uri)?.documentColor(params) ?: CompletableFuture.completedFuture(null)

    override fun colorPresentation(params: org.eclipse.lsp4j.ColorPresentationParams): CompletableFuture<List<org.eclipse.lsp4j.ColorPresentation>> =
        serviceFor(params.textDocument.uri)?.colorPresentation(params) ?: CompletableFuture.completedFuture(null)

    override fun formatting(params: DocumentFormattingParams): CompletableFuture<List<TextEdit>> =
        serviceFor(params.textDocument.uri)?.formatting(params) ?: CompletableFuture.completedFuture(null)

    override fun rangeFormatting(params: DocumentRangeFormattingParams): CompletableFuture<List<TextEdit>> =
        serviceFor(params.textDocument.uri)?.rangeFormatting(params) ?: CompletableFuture.completedFuture(null)

    override fun onTypeFormatting(params: DocumentOnTypeFormattingParams): CompletableFuture<List<TextEdit>> =
        serviceFor(params.textDocument.uri)?.onTypeFormatting(params) ?: CompletableFuture.completedFuture(null)

    override fun prepareRename(params: PrepareRenameParams): CompletableFuture<Either3<Range, PrepareRenameResult, PrepareRenameDefaultBehavior>> =
        serviceFor(params.textDocument.uri)?.prepareRename(params) ?: CompletableFuture.completedFuture(null)

    override fun rename(params: RenameParams): CompletableFuture<WorkspaceEdit> =
        serviceFor(params.textDocument.uri)?.rename(params) ?: CompletableFuture.completedFuture(null)

    override fun foldingRange(params: FoldingRangeRequestParams): CompletableFuture<List<FoldingRange>> =
        serviceFor(params.textDocument.uri)?.foldingRange(params) ?: CompletableFuture.completedFuture(null)

    override fun selectionRange(params: SelectionRangeParams): CompletableFuture<List<SelectionRange>> =
        serviceFor(params.textDocument.uri)?.selectionRange(params) ?: CompletableFuture.completedFuture(null)

    override fun semanticTokensFull(params: SemanticTokensParams): CompletableFuture<SemanticTokens> =
        serviceFor(params.textDocument.uri)?.semanticTokensFull(params) ?: CompletableFuture.completedFuture(null)

    override fun semanticTokensRange(params: org.eclipse.lsp4j.SemanticTokensRangeParams): CompletableFuture<SemanticTokens> =
        serviceFor(params.textDocument.uri)?.semanticTokensRange(params) ?: CompletableFuture.completedFuture(null)

    override fun linkedEditingRange(params: LinkedEditingRangeParams): CompletableFuture<LinkedEditingRanges> =
        serviceFor(params.textDocument.uri)?.linkedEditingRange(params) ?: CompletableFuture.completedFuture(null)

    override fun moniker(params: MonikerParams): CompletableFuture<List<Moniker>> =
        serviceFor(params.textDocument.uri)?.moniker(params) ?: CompletableFuture.completedFuture(null)

    override fun inlayHint(params: InlayHintParams): CompletableFuture<List<InlayHint>> =
        serviceFor(params.textDocument.uri)?.inlayHint(params) ?: CompletableFuture.completedFuture(null)

    override fun resolveInlayHint(unresolved: InlayHint): CompletableFuture<InlayHint> =
        premierService()?.resolveInlayHint(unresolved) ?: CompletableFuture.completedFuture(null)

    override fun diagnostic(params: DocumentDiagnosticParams): CompletableFuture<DocumentDiagnosticReport> =
        serviceFor(params.textDocument.uri)?.diagnostic(params) ?: CompletableFuture.completedFuture(null)

    override fun prepareCallHierarchy(params: CallHierarchyPrepareParams): CompletableFuture<List<CallHierarchyItem>> =
        serviceFor(params.textDocument.uri)?.prepareCallHierarchy(params) ?: CompletableFuture.completedFuture(null)

    override fun callHierarchyIncomingCalls(params: CallHierarchyIncomingCallsParams): CompletableFuture<List<org.eclipse.lsp4j.CallHierarchyIncomingCall>> =
        serviceFor(params.item.uri)?.callHierarchyIncomingCalls(params) ?: CompletableFuture.completedFuture(null)

    override fun callHierarchyOutgoingCalls(params: CallHierarchyOutgoingCallsParams): CompletableFuture<List<org.eclipse.lsp4j.CallHierarchyOutgoingCall>> =
        serviceFor(params.item.uri)?.callHierarchyOutgoingCalls(params) ?: CompletableFuture.completedFuture(null)

    override fun prepareTypeHierarchy(params: TypeHierarchyPrepareParams): CompletableFuture<List<TypeHierarchyItem>> =
        serviceFor(params.textDocument.uri)?.prepareTypeHierarchy(params) ?: CompletableFuture.completedFuture(null)

    override fun typeHierarchySupertypes(params: TypeHierarchySupertypesParams): CompletableFuture<List<TypeHierarchyItem>> =
        serviceFor(params.item.uri)?.typeHierarchySupertypes(params) ?: CompletableFuture.completedFuture(null)

    override fun typeHierarchySubtypes(params: TypeHierarchySubtypesParams): CompletableFuture<List<TypeHierarchyItem>> =
        serviceFor(params.item.uri)?.typeHierarchySubtypes(params) ?: CompletableFuture.completedFuture(null)

    override fun willSaveWaitUntil(params: WillSaveTextDocumentParams): CompletableFuture<List<TextEdit>> =
        serviceFor(params.textDocument.uri)?.willSaveWaitUntil(params) ?: CompletableFuture.completedFuture(null)

    // ------------------------------------------------------------------
    // Espace de travail (WorkspaceService) — traversée vers les engines
    // ------------------------------------------------------------------

    override fun didChangeConfiguration(params: DidChangeConfigurationParams) {
        engines.all.forEach { it.workspaceService()?.didChangeConfiguration(params) }
    }

    override fun didChangeWatchedFiles(params: DidChangeWatchedFilesParams) {
        // Le serveur surveille LUI-MÊME le fichier de modèle (ModelSource,
        // ADR 0005) ; les événements de fichiers traversent vers les
        // engines (invalidation de leurs index — ADR 0007).
        engines.all.forEach { it.workspaceService()?.didChangeWatchedFiles(params) }
    }

    override fun didRenameFiles(params: RenameFilesParams) {
        engines.all.forEach { it.workspaceService()?.didRenameFiles(params) }
    }

    override fun willRenameFiles(params: RenameFilesParams): CompletableFuture<WorkspaceEdit> {
        // Le premier engine qui répond des éditions gagne (un renommage de
        // fichier concerne le langage du fichier ; les engines des autres
        // langages rendent un edit vide).
        for (engine in engines.all) {
            val service = engine.workspaceService() ?: continue
            val edition = runCatching { service.willRenameFiles(params).get() }.getOrNull()
            if (edition != null && (edition.changes?.isNotEmpty() == true || edition.documentChanges?.isNotEmpty() == true)) {
                return CompletableFuture.completedFuture(edition)
            }
        }
        return CompletableFuture.completedFuture(WorkspaceEdit())
    }

    override fun executeCommand(params: ExecuteCommandParams): CompletableFuture<Any> {
        // La première réponse NON NULLE d'un engine gagne (les commandes
        // inconnues d'un langage sont refusées par lui, pas par les autres).
        for (engine in engines.all) {
            val service = engine.workspaceService() ?: continue
            val reponse = runCatching { service.executeCommand(params).get() }.getOrNull()
            if (reponse != null) return CompletableFuture.completedFuture(reponse)
        }
        return CompletableFuture.completedFuture(null)
    }
}
