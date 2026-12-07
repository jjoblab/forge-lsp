package jo.forge.lsp.core

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future
import org.eclipse.lsp4j.jsonrpc.Launcher
import jo.forge.lsp.core.journal.Logger
import jo.forge.lsp.core.memory.MemoryBudget
import jo.forge.lsp.core.model.ModelManager
import jo.forge.lsp.core.model.ModelSource
import jo.forge.lsp.core.scheduler.Scheduler

/**
 * L'assemblage d'un serveur forge-lsp (§4.1 : « les server-* assemblent ;
 * aucune logique métier ») — ici le SERVEUR VIDE du lot L2 : zéro moteur,
 * cycle de vie complet, modèle injecté. Les modules `server-*` (L8)
 * réutiliseront cette fabrique avec leurs moteurs.
 */
public object LspServerFactory {

    /** Construit le serveur vide autour d'une source de modèle (ADR 0005).
     * [serverFactory] : crochet d'assemblage (server-*, L8, et le harnais de
     * test) pour fournir une SOUS-CLASSE de ForgeLspServer — jamais un
     * wrapper à délégation (lsp4j détecterait des méthodes dupliquées). */
    public fun build(
        source: ModelSource,
        options: ServerOptions = ServerOptions(),
        engines: List<LanguageEngine> = emptyList(),
        serverFactory: ((ModelManager, Scheduler, EngineRegistry, ServerOptions) -> ForgeLspServer)? = null,
    ): BuiltServer {
        val scheduler = Scheduler("forge-lsp", if (options.lowMemory) 1 else 2)
        val budget = MemoryBudget(options.maxHeapMb, options.lowMemory)
        val journal = Logger("serveur")
        val manager = ModelManager(source, budget, scheduler, journal)
        val serveur = serverFactory?.invoke(manager, scheduler, EngineRegistry(engines), options)
            ?: ForgeLspServer(manager, scheduler, EngineRegistry(engines), options)
        return BuiltServer(serveur, manager, scheduler, budget)
    }

    /** Le serveur construit, avant branchement d'un transport. */
    public class BuiltServer(
        public val server: ForgeLspServer,
        public val modelManager: ModelManager,
        public val scheduler: Scheduler,
        public val budget: MemoryBudget,
    )

    /** Un serveur branché sur un transport, arrêtable proprement. */
    public class ServerHandle(
        public val server: ForgeLspServer,
        private val launcher: Launcher<ForgeLspClient>,
        private val listening: Future<Void>,
        private val socket: ServerSocket?,
        private val scheduler: Scheduler,
    ) : AutoCloseable {

        /** Le client distant typé (notifications forgeLsp/ incluses). */
        public val client: ForgeLspClient
            get() = launcher.remoteProxy

        /** Attends la fin de la session (EOF du client ou exit). */
        public fun awaitSession(): Void? = try { listening.get() } catch (e: Exception) { null }

        /** Arrêt propre : ferme le lanceur, le socket, l'ordonnanceur. */
        override fun close() {
            runCatching { listening.cancel(true) }
            runCatching { socket?.close() }
            scheduler.shutdown()
        }
    }

    /** Branche le serveur sur stdio (transport par défaut). */
    public fun connectStdio(built: BuiltServer, input: InputStream, output: OutputStream): ServerHandle =
        connectStreams(built, input, output, null)

    /** Branche le serveur sur un socket TCP local (un seul client accepté). */
    public fun connectSocket(built: BuiltServer, port: Int): Pair<ServerHandle, Int> {
        val socket = ServerSocket(port, 1, InetAddress.getLoopbackAddress())
        val connexion = socket.accept()
        val handle = connectStreams(built, connexion.getInputStream(), connexion.getOutputStream(), socket)
        return Pair(handle, socket.localPort)
    }

    private fun connectStreams(
        built: BuiltServer,
        input: InputStream,
        output: OutputStream,
        socket: ServerSocket?,
    ): ServerHandle {
        val launcher = Launcher.Builder<ForgeLspClient>()
            .setLocalService(built.server)
            .setRemoteInterface(ForgeLspClient::class.java)
            .setInput(input)
            .setOutput(output)
            .create()
        built.server.client = launcher.remoteProxy
        val listening = launcher.startListening()
        return ServerHandle(built.server, launcher, listening, socket, built.scheduler)
    }
}
