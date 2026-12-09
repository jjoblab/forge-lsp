package jo.forge.lsp.testing

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.jsonrpc.Launcher
import org.eclipse.lsp4j.jsonrpc.messages.CancelParams
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import jo.forge.lsp.core.ForgeLspClient
import jo.forge.lsp.core.ForgeLspRequests
import jo.forge.lsp.core.EngineRegistry
import jo.forge.lsp.core.ForgeLspServer
import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.core.LspServerFactory
import jo.forge.lsp.core.ServerOptions
import jo.forge.lsp.core.WorkspaceChangedParams
import jo.forge.lsp.core.model.ModelManager
import jo.forge.lsp.core.model.ModelSource
import jo.forge.lsp.core.scheduler.CancellationState
import jo.forge.lsp.core.scheduler.Scheduler

/**
 * Le harnais client LSP de test (§4.1, module `testing`) : un serveur et un
 * client branchés EN PROCESSUS par deux tubes — le vrai filage JSON-RPC
 * (Content-Length, sérialisation, ordre des messages), sans processus fils.
 *
 * C'est l'outil des tests d'intégration : scénarios scriptés, réponses
 * attendues, notifications capturées.
 */
public class LspTestHarness(
    source: ModelSource,
    options: ServerOptions = ServerOptions(),
    engines: List<LanguageEngine> = emptyList(),
) : AutoCloseable {

    /** Le proxy du serveur côté client : standard + forgeLsp/ + méthodes de test. */
    public interface ServerProxy : LanguageServer, ForgeLspRequests {
        /** La méthode de test d'annulation (dort en vérifiant le jeton). */
        @JsonRequest("forgeLsp/test/attente")
        public fun attente(millisecondes: Int): CompletableFuture<Int>

        /** $/cancelRequest : le VRAI canal d'annulation, par le filage JSON-RPC. */
        @JsonNotification("$/cancelRequest")
        public fun cancelRequest(params: CancelParams)
    }

    /** Le client de test : capture tout ce que le serveur envoie. */
    public open class RecordingClient : ForgeLspClient {
        public val showMessages: ConcurrentLinkedQueue<MessageParams> = ConcurrentLinkedQueue()
        public val logMessages: ConcurrentLinkedQueue<MessageParams> = ConcurrentLinkedQueue()
        public val diagnostics: ConcurrentLinkedQueue<PublishDiagnosticsParams> = ConcurrentLinkedQueue()
        public val changedNotifications: ConcurrentLinkedQueue<WorkspaceChangedParams> = ConcurrentLinkedQueue()

        override fun telemetryEvent(object_: Any?): Unit = Unit

        override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams): Unit {
            this.diagnostics.add(diagnostics)
        }

        override fun showMessage(messageParams: MessageParams): Unit {
            showMessages.add(messageParams)
        }

        override fun showMessageRequest(requestParams: ShowMessageRequestParams): CompletableFuture<MessageActionItem> =
            CompletableFuture.completedFuture(MessageActionItem(""))

        override fun logMessage(messageParams: MessageParams): Unit {
            logMessages.add(messageParams)
        }

        override fun workspaceChanged(params: WorkspaceChangedParams): Unit {
            changedNotifications.add(params)
        }
    }

    /**
     * Le serveur du harnais : une SOUS-CLASSE de ForgeLspServer portant la
     * méthode de test `forgeLsp/test/attente` — jamais un wrapper à
     * délégation : lsp4j découvre les méthodes JSON-RPC par les interfaces
     * implémentées, et la délégation multiple duplique les noms RPC
     * (« Duplicate RPC method exit », constaté par bissection).
     */
    public class HarnessServer(
        manager: ModelManager,
        private val testScheduler: Scheduler,
        engines: EngineRegistry,
        options: ServerOptions,
    ) : ForgeLspServer(manager, testScheduler, engines, options) {

        /** forgeLsp/test/attente : dort en vérifiant le jeton d'annulation. */
        @JsonRequest("forgeLsp/test/attente")
        public fun attente(millisecondes: Int): CompletableFuture<Int> =
            testScheduler.submitRequest("test/attente", Scheduler.Priority.TYPING) { jeton: CancellationState ->
                val debut = System.currentTimeMillis()
                while (System.currentTimeMillis() - debut < millisecondes) {
                    jeton.throwIfCancelled()
                    Thread.sleep(10)
                }
                millisecondes
            }
    }

    public val client: RecordingClient = RecordingClient()
    public val source: ModelSource = source
    public val built: LspServerFactory.BuiltServer = LspServerFactory.build(
        source,
        options,
        engines,
    ) { manager, scheduler, enginesAssembles, opts ->
        HarnessServer(manager, scheduler, enginesAssembles, opts)
    }
    public val server: HarnessServer = built.server as HarnessServer

    /** Les requêtes envoyées par ce harnais — les ids lsp4j partent de 1. */
    private val requestsSent = AtomicInteger()

    // Deux tubes croisés : client → serveur, serveur → client.
    private val versServeur = PipedOutputStream()
    private val entreeServeur = PipedInputStream(versServeur, 1 shl 16)
    private val versClient = PipedOutputStream()
    private val entreeClient = PipedInputStream(versClient, 1 shl 16)

    private val lanceurServeur: Launcher<ForgeLspClient> = Launcher.Builder<ForgeLspClient>()
        .setLocalService(built.server)
        .setRemoteInterface(ForgeLspClient::class.java)
        .setInput(entreeServeur)
        .setOutput(versClient)
        .create()

    private val lanceurClient: Launcher<ServerProxy> = Launcher.Builder<ServerProxy>()
        .setLocalService(client)
        .setRemoteInterface(ServerProxy::class.java)
        .setInput(entreeClient)
        .setOutput(versServeur)
        .create()

    /** Le proxy typé du serveur (requêtes standard + forgeLsp/ + tests). */
    public val proxy: ServerProxy = lanceurClient.remoteProxy

    init {
        // Le client passe par LE CHEMIN STANDARD (`LanguageClientAware.connect`,
        // le même que le pont in-process des éditeurs embarqués — Pigma) :
        // tout test d'assemblage prouve AUSSI ce câblage-là.
        server.connect(lanceurServeur.remoteProxy)
        lanceurServeur.startListening()
        lanceurClient.startListening()
    }

    /** Envoie initialize + initialized ; rend la durée d'initialize en ms (cible < 300). */
    public fun initialize(): Long {
        val debut = System.nanoTime()
        val initialized = proxy.initialize(InitializeParams()).get(10, TimeUnit.SECONDS)
        requestsSent.incrementAndGet()
        val dureeMs = (System.nanoTime() - debut) / 1_000_000
        requireNotNull(initialized.capabilities) { "capabilities attendues" }
        proxy.initialized(org.eclipse.lsp4j.InitializedParams())
        return dureeMs
    }

    /**
     * Lance la requête longue de test ; rend son future ET l'id JSON-RPC à
     * viser par `$/cancelRequest` (les ids lsp4j partent de 1 —
     * `incrementAndGet` côté lsp4j — et ce harnais envoie ses requêtes en ordre connu).
     */
    public fun attenteAnnulable(millisecondes: Int): Pair<CompletableFuture<Int>, Int> {
        val idRequete = requestsSent.incrementAndGet()
        return Pair(proxy.attente(millisecondes), idRequete)
    }

    /** Envoie le VRAI $/cancelRequest par le filage JSON-RPC. */
    public fun annuler(idRequete: Int): Unit {
        proxy.cancelRequest(CancelParams().apply { setId(idRequete) })
    }

    /** Attends qu'une condition devienne vraie (poll 25 ms) ; jette avec [message] sinon. */
    public fun attendre(
        delaiMs: Long = 5000,
        message: String = "condition jamais devenue vraie",
        condition: () -> Boolean,
    ): Unit {
        val fin = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < fin) {
            if (condition()) return
            Thread.sleep(25)
        }
        throw TimeoutException(message)
    }

    /** Arrêt propre du point de vue client : shutdown puis exit. */
    public fun shutdownCleanly(): Unit {
        proxy.shutdown().get(10, TimeUnit.SECONDS)
        proxy.exit()
    }

    override fun close(): Unit {
        runCatching { versServeur.close() }
        runCatching { versClient.close() }
        runCatching { entreeServeur.close() }
        runCatching { entreeClient.close() }
    }
}
