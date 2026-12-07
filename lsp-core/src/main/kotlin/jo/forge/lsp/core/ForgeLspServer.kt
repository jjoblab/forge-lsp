package jo.forge.lsp.core

import java.util.UUID
import java.util.concurrent.CompletableFuture
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializeResult
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.MessageType
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentSyncKind
import org.eclipse.lsp4j.WorkspaceFoldersOptions
import org.eclipse.lsp4j.WorkspaceServerCapabilities
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest
import org.eclipse.lsp4j.jsonrpc.services.JsonSegment
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import jo.forge.lsp.core.documents.DocumentStore
import jo.forge.lsp.core.model.ModelManager
import jo.forge.lsp.core.scheduler.Scheduler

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
 * `initialize` ne fait AUCUN travail lourd : les capacités sont déclarées,
 * le modèle se charge en tâche de fond (jamais d'attente d'index sur le
 * chemin d'initialisation — cible < 300 ms). Les fonctionnalités riches
 * (complétion, diagnostics…) viennent avec les moteurs (L4–L6) : les
 * méthodes par défaut de lsp4j répondent null honnêtement.
 */
public open class ForgeLspServer(
    private val modelManager: ModelManager,
    private val scheduler: Scheduler,
    private val engines: EngineRegistry,
    public val options: ServerOptions,
) : LanguageServer, TextDocumentService, WorkspaceService, ForgeLspRequests {

    /** Le client branché par le lanceur (ForgeLspClient : notification changed). */
    public var client: ForgeLspClient? = null

    /** Le magasin des documents ouverts (incrémental UTF-16, repli disque). */
    public val documents: DocumentStore = DocumentStore()

    private val startedAt = System.currentTimeMillis()

    // ------------------------------------------------------------------
    // Cycle de vie (LanguageServer)
    // ------------------------------------------------------------------

    override fun getTextDocumentService(): TextDocumentService = this

    override fun getWorkspaceService(): WorkspaceService = this

    override fun initialize(params: InitializeParams): CompletableFuture<InitializeResult> {
        val capacites = ServerCapabilities()
        capacites.textDocumentSync = Either.forLeft(TextDocumentSyncKind.Incremental)
        capacites.workspace = WorkspaceServerCapabilities(
            WorkspaceFoldersOptions().apply { supported = false }
        )
        return CompletableFuture.completedFuture(InitializeResult(capacites))
    }

    override fun initialized(params: InitializedParams) {
        // Les écouteurs d'abord : le chargement de fond (ci-dessous) ne doit
        // jamais devancer l'installation de la notification changed.
        modelManager.onChanged { snapshot ->
            val previous = modelManager.snapshotOfGeneration(snapshot.generation - 1)
            val touches = (snapshot.moduleIds.toSet() - (previous?.moduleIds?.toSet() ?: emptySet())).sorted()
            client?.workspaceChanged(
                WorkspaceChangedParams(snapshot.origin, touches, snapshot.generation)
            )
            if (snapshot.degraded) {
                client?.showMessage(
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

    override fun didOpen(params: org.eclipse.lsp4j.DidOpenTextDocumentParams) {
        documents.didOpen(params)
        engines.all.forEach { it.textDocumentService()?.didOpen(params) }
    }

    override fun didChange(params: org.eclipse.lsp4j.DidChangeTextDocumentParams) {
        documents.didChange(params)
        engines.all.forEach { it.textDocumentService()?.didChange(params) }
    }

    override fun didClose(params: org.eclipse.lsp4j.DidCloseTextDocumentParams) {
        documents.didClose(params)
        engines.all.forEach { it.textDocumentService()?.didClose(params) }
    }

    override fun didSave(params: org.eclipse.lsp4j.DidSaveTextDocumentParams) {
        documents.didSave(params)
        engines.all.forEach { it.textDocumentService()?.didSave(params) }
    }

    // ------------------------------------------------------------------
    // Espace de travail (WorkspaceService)
    // ------------------------------------------------------------------

    override fun didChangeConfiguration(params: org.eclipse.lsp4j.DidChangeConfigurationParams) {
        // La configuration fine (niveaux de diagnostics, budgets) sera
        // consommée par les moteurs (L4+) ; lot L2 : acceptée, ignorée.
    }

    override fun didChangeWatchedFiles(params: org.eclipse.lsp4j.DidChangeWatchedFilesParams) {
        // Le serveur surveille LUI-MÊME le fichier de modèle (ModelSource,
        // ADR 0005) : indépendant des capacités du client.
    }
}
