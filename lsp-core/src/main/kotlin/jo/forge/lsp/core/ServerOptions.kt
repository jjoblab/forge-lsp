package jo.forge.lsp.core

import java.nio.file.Path

/**
 * Les options communes des points d'entrée (§9) : `--workspace`,
 * `--stdio|--socket <port>`, `--max-heap`, `--low-memory`, `--cache-dir`,
 * `--log-level`, `--no-k2`. Analyse tolérante : une option inconnue est
 * une erreur d'usage (code 2), jamais une interprétation hasardeuse.
 */
public data class ServerOptions(
    /** La racine de l'espace de travail (option --workspace). */
    public val workspace: Path? = null,
    /** Le transport stdio (défaut) ou socket. */
    public val transport: Transport = Transport.STDIO,
    /** Le port socket (transport TCP). */
    public val socketPort: Int = 0,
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
) {
    /** Le transport choisi. */
    public enum class Transport { STDIO, SOCKET }

    public companion object {
        /** Analyse la ligne de commande ; rend les options OU l'erreur d'usage. */
        public fun parse(args: List<String>): Pair<ServerOptions?, String?> {
            var workspace: Path? = null
            var transport = Transport.STDIO
            var port = 0
            var maxHeap = -1
            var lowMemory = false
            var cacheDir: Path? = null
            var logLevel = "info"
            var noK2 = false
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
                    else -> return Pair(null, "option inconnue « $arg »")
                }
            }
            return Pair(
                ServerOptions(workspace, transport, port, maxHeap, lowMemory, cacheDir, logLevel, noK2),
                null,
            )
        }
    }
}
