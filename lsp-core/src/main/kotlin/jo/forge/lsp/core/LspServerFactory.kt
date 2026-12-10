package jo.forge.lsp.core

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.StandardProtocolFamily
import java.nio.channels.ServerSocketChannel
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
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

    /** La propriété système du répertoire de cache que lisent les moteurs. */
    public const val PROP_CACHE_DIR: String = "forge.lsp.cache.dir"

    /** Construit le serveur vide autour d'une source de modèle (ADR 0005).
     * [serverFactory] : crochet d'assemblage (server-*, L8, et le harnais de
     * test) pour fournir une SOUS-CLASSE de ForgeLspServer — jamais un
     * wrapper à délégation (lsp4j détecterait des méthodes dupliquées). */
    public fun build(
        source: ModelSource,
        options: ServerOptions = ServerOptions(),
        engines: List<LanguageEngine> = emptyList(),
        engineFactories: Map<String, () -> LanguageEngine> = emptyMap(),
        serverFactory: ((ModelManager, Scheduler, EngineRegistry, ServerOptions) -> ForgeLspServer)? = null,
    ): BuiltServer {
        // --cache-dir (ADR 0012) : la fabrique pose ELLE-MÊME la propriété
        // système que lisent les moteurs (forge.lsp.cache.dir) — le CLI et
        // l'hôte ART n'ont plus qu'à remplir l'option. Sans option : le
        // défaut des moteurs (XDG sur JVM, la propriété posée par l'hôte
        // sur ART si le serveur est assemblé autrement).
        options.cacheDir?.let {
            System.setProperty(PROP_CACHE_DIR, it.toAbsolutePath().toString())
        }
        val scheduler = Scheduler("forge-lsp", if (options.lowMemory) 1 else 2)
        val budget = MemoryBudget(options.maxHeapMb, options.lowMemory)
        val journal = Logger("serveur")
        val manager = ModelManager(source, budget, scheduler, journal)
        // LA GARDE DU REGISTRE VIDE (rapport du terrain du 2026-12-11 :
        // « l'éditeur n'affiche aucun signe qu'il reçoit les émissions des
        // serveurs ») : EngineRegistry ne crée ses slots QUE depuis la
        // liste `engines` — `engineFactories` n'y sert qu'à la REPRISE
        // après crash. Un hôte qui ne passait QUE les fabriques (le
        // miroir involontaire de `LanceurServeur`) montait un serveur
        // VIVANT mais VIDE : la poignée de main répondait, didOpen
        // n'allait nulle part, toute requête rendait null. La fabrique
        // instancie donc ELLE-MÊME les moteurs quand la liste est vide
        // — le silence d'un serveur sans moteur ne se reproduit plus.
        val moteurs = engines.ifEmpty { engineFactories.values.map { fabrique -> fabrique() } }
        val registre = EngineRegistry(moteurs, engineFactories)
        val serveur = serverFactory?.invoke(manager, scheduler, registre, options)
            ?: ForgeLspServer(manager, scheduler, registre, options)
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
        private val tuyau: Path? = null,
    ) : AutoCloseable {

        /** Le client distant typé (notifications forgeLsp/ incluses). */
        public val client: ForgeLspClient
            get() = launcher.remoteProxy

        /** Attends la fin de la session (EOF du client ou exit). */
        public fun awaitSession(): Void? = try { listening.get() } catch (e: Exception) { null }

        /** Arrêt propre : ferme le lanceur, le socket, le tuyau, l'ordonnanceur. */
        override fun close() {
            runCatching { listening.cancel(true) }
            runCatching { socket?.close() }
            // Le tuyau nommé est une ENTRÉE du système de fichiers : la
            // fermer ne la retire pas — la supprimer sinon le prochain
            // démarrage échouerait sur « address already in use ».
            tuyau?.let { chemin -> runCatching { Files.deleteIfExists(chemin) } }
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

    /**
     * Branche le serveur sur un TUYAU NOMMÉ — socket de domaine Unix (lot
     * L8) : le chemin est créé par [bind], un seul client est accepté, le
     * fichier disparaît à la fermeture du handle.
     *
     * La JVM ne sait pas ouvrir de socket de domaine sous Windows (les
     * tuyaux nommés Windows sont un autre mécanisme) : l'appel échoue avec
     * un message honnête plutôt qu'une panne obscure — dégradation
     * documentée (docs/limites.md).
     */
    public fun connectPipe(built: BuiltServer, path: Path): ServerHandle {
        val canal: ServerSocketChannel = try {
            ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        } catch (e: UnsupportedOperationException) {
            throw UnsupportedOperationException(
                "le tuyau nommé (socket de domaine Unix) n'est pas disponible sur cette plateforme — " +
                    "utilisez --stdio ou --socket <port>",
                e,
            )
        }
        Files.deleteIfExists(path)
        path.toAbsolutePath().parent?.let { runCatching { Files.createDirectories(it) } }
        canal.bind(UnixDomainSocketAddress.of(path.toAbsolutePath()))
        val connexion = canal.accept()
        val handle = connectStreams(
            built,
            FluxEntrantCanal(connexion),
            FluxSortantCanal(connexion),
            null,
            path.toAbsolutePath(),
        )
        runCatching { canal.close() }
        return handle
    }

    /**
     * L'entrée d'un canal de domaine Unix : l'adaptateur `socket()` de la
     * JVM ne fournit PAS de flux pour AF_UNIX (`getInputStream` lève
     * « Not supported ») — le canal bloquant se lit directement.
     */
    private class FluxEntrantCanal(private val canal: java.nio.channels.SocketChannel) : InputStream() {
        override fun read(): Int {
            val octet = ByteBuffer.allocate(1)
            while (true) {
                when (canal.read(octet)) {
                    -1 -> return -1
                    0 -> continue // mode bloquant : boucle prudente
                    else -> return octet.get(0).toInt() and 0xFF
                }
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            return canal.read(ByteBuffer.wrap(b, off, len))
        }
    }

    /** La sortie d'un canal de domaine Unix (écriture directe, en boucle). */
    private class FluxSortantCanal(private val canal: java.nio.channels.SocketChannel) : OutputStream() {
        override fun write(b: Int) {
            val tampon = ByteBuffer.wrap(byteArrayOf(b.toByte()))
            while (tampon.hasRemaining()) canal.write(tampon)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            val tampon = ByteBuffer.wrap(b, off, len)
            while (tampon.hasRemaining()) canal.write(tampon)
        }
    }

    private fun connectStreams(
        built: BuiltServer,
        input: InputStream,
        output: OutputStream,
        socket: ServerSocket?,
        tuyau: Path? = null,
    ): ServerHandle {
        val launcher = Launcher.Builder<ForgeLspClient>()
            .setLocalService(built.server)
            .setRemoteInterface(ForgeLspClient::class.java)
            .setInput(input)
            .setOutput(output)
            .create()
        // Le client passe par LE CHEMIN STANDARD (`LanguageClientAware.connect`,
        // le même que le pont in-process des éditeurs embarqués — Pigma) :
        // le proxy distant EST un ForgeLspClient, l'enveloppe n'y joue pas.
        built.server.connect(launcher.remoteProxy)
        val listening = launcher.startListening()
        return ServerHandle(built.server, launcher, listening, socket, built.scheduler, tuyau)
    }
}
