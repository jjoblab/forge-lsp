package jo.forge.lsp.core

import java.nio.file.Path

/**
 * Les options communes des points d'entrée (§9) : `--workspace`,
 * `--stdio|--socket <port>`, `--max-heap`, `--low-memory`, `--cache-dir`,
 * `--log-level`, `--no-k2` — et le tuyau nommé `--pipe <chemin>` (lot L8 :
 * socket de domaine Unix, Linux/macOS). Analyse tolérante : une option
 * inconnue est une erreur d'usage (code 2), jamais une interprétation
 * hasardeuse.
 */
public data class ServerOptions(
    /** La racine de l'espace de travail (option --workspace). */
    public val workspace: Path? = null,
    /** Le transport stdio (défaut), socket ou tuyau nommé. */
    public val transport: Transport = Transport.STDIO,
    /** Le port socket (transport TCP). */
    public val socketPort: Int = 0,
    /** Le chemin du tuyau nommé (transport PIPE, socket de domaine Unix). */
    public val pipePath: Path? = null,
    /** Le plafond de tas visé en Mo (-1 : défaut de la JVM). */
    public val maxHeapMb: Int = -1,
    /** Le mode basse mémoire (appareil). */
    public val lowMemory: Boolean = false,
    /** Le répertoire de cache (index, journaux). */
    public val cacheDir: Path? = null,
    /** Le niveau de journalisation. */
    public val logLevel: String = "info",
    /** Désactive l'étage 2 Kotlin (réservé L9 — l'option est mémorisée). */
    public val noK2: Boolean = false,
    /**
     * Le home JDK explicite du sous-processus K2 (v0.1.5 — l'oracle y
     * cherche `bin/java` AVANT le `java.home` du runtime courant : un
     * hôte embarqué sur ART n'a PAS d'exécutable java, un terminal
     * embarqué en a UN) ; posé en propriété système `forge.lsp.java.home`
     * au démarrage du serveur.
     */
    public val javaHome: Path? = null,
) {
    /** Le transport choisi. */
    public enum class Transport { STDIO, SOCKET, PIPE }

    public companion object {
        /**
         * La propriété système du home JDK explicite (v0.1.5 — la voie de
         * l'oracle K2 et du moteur Java embarqué : le `java.home` du
         * runtime courant peut être un apex ART sans `bin/java`). Posée
         * par l'hôte in-process ou par `--java-home` du lanceur.
         */
        public const val PROP_JAVA_HOME: String = "forge.lsp.java.home"

        /** Analyse la ligne de commande ; rend les options OU l'erreur d'usage. */
        public fun parse(args: List<String>): Pair<ServerOptions?, String?> {
            var workspace: Path? = null
            var transport = Transport.STDIO
            var port = 0
            var pipePath: Path? = null
            var maxHeap = -1
            var lowMemory = false
            var cacheDir: Path? = null
            var logLevel = "info"
            var noK2 = false
            var javaHome: Path? = null
            var index = 0
            while (index < args.size) {
                when (val arg = args[index]) {
                    "--workspace" -> {
                        val value = args.getOrNull(index + 1)
                            ?: return Pair(null, "--workspace exige un répertoire")
                        workspace = Path.of(value)
                        index += 2
                    }
                    "--stdio" -> {
                        transport = Transport.STDIO
                        index++
                    }
                    "--socket" -> {
                        val value = args.getOrNull(index + 1)
                            ?: return Pair(null, "--socket exige un numéro de port")
                        port = value.toIntOrNull()
                            ?: return Pair(null, "--socket : « $value » n'est pas un numéro")
                        if (port < 0 || port > 65535) return Pair(null, "--socket : port $port hors bornes")
                        transport = Transport.SOCKET
                        index += 2
                    }
                    "--max-heap" -> {
                        val value = args.getOrNull(index + 1)
                            ?: return Pair(null, "--max-heap exige une taille en Mo")
                        maxHeap = value.toIntOrNull()
                            ?: return Pair(null, "--max-heap : « $value » n'est pas une taille")
                        index += 2
                    }
                    "--pipe" -> {
                        val value = args.getOrNull(index + 1)
                            ?: return Pair(null, "--pipe exige un chemin de tuyau (ex. --pipe /tmp/forge-lsp.sock)")
                        pipePath = Path.of(value)
                        transport = Transport.PIPE
                        index += 2
                    }
                    "--low-memory" -> {
                        lowMemory = true
                        index++
                    }
                    "--cache-dir" -> {
                        val value = args.getOrNull(index + 1)
                            ?: return Pair(null, "--cache-dir exige un répertoire")
                        cacheDir = Path.of(value)
                        index += 2
                    }
                    "--log-level" -> {
                        val value = args.getOrNull(index + 1)
                            ?: return Pair(null, "--log-level exige trace|debug|info|warning|error")
                        if (value !in listOf("trace", "debug", "info", "warning", "error")) {
                            return Pair(null, "--log-level : niveau inconnu « $value »")
                        }
                        logLevel = value
                        index += 2
                    }
                    "--no-k2" -> {
                        noK2 = true
                        index++
                    }
                    "--java-home" -> {
                        val value = args.getOrNull(index + 1)
                            ?: return Pair(null, "--java-home exige un répertoire JDK")
                        javaHome = Path.of(value)
                        index += 2
                    }
                    else -> return Pair(null, "option inconnue « $arg »")
                }
            }
            if (transport == Transport.PIPE && pipePath == null) {
                return Pair(null, "--pipe exige un chemin de tuyau")
            }
            if (pipePath != null && transport != Transport.PIPE) {
                return Pair(null, "transports contradictoires : --pipe et ${if (transport == Transport.SOCKET) "--socket" else "--stdio"} — un seul transport par processus")
            }
            return Pair(
                ServerOptions(workspace, transport, port, pipePath, maxHeap, lowMemory, cacheDir, logLevel, noK2, javaHome),
                null,
            )
        }
    }
}
