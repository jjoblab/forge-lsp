package jo.forge.lsp.provider

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchKey
import java.util.concurrent.TimeUnit

/**
 * La surveillance de fichiers (utilitaire du SPI, §4.1) : un répertoire
 * observé par le `WatchService`, un fil démon, un amortissement — une
 * écriture atomique (temp + renommage) produit une RAFALE d'événements
 * système, le consommateur ne doit en voir qu'UN.
 *
 * Tolérant par construction : répertoire absent (créé plus tard = non
 * surveillé, la découverte relancera), événements perdus (re-scan à
 * l'expiration), close() idempotent.
 */
public class FileWatching private constructor(
    private val watchedFile: Path,
    private val debounceMs: Long,
    private val onChange: () -> Unit,
) : AutoCloseable, Runnable {

    public companion object {
        /** Surveille [file] (son répertoire parent) ; rend la ressource démarrée. */
        public fun watch(file: Path, debounceMs: Long = 100, onChange: () -> Unit): FileWatching {
            val watching = FileWatching(file.toAbsolutePath(), debounceMs, onChange)
            watching.start()
            return watching
        }
    }

    private val service = FileSystems.getDefault().newWatchService()
    @Volatile
    private var closed = false
    @Volatile
    private var key: WatchKey? = null
    private var thread: Thread? = null

    private fun start() {
        val parent = watchedFile.parent ?: return
        if (!Files.isDirectory(parent)) return // sera redécouvert plus tard
        runCatching {
            key = parent.register(
                service,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY,
                StandardWatchEventKinds.ENTRY_DELETE,
            )
        }
        thread = Thread(this, "forge-lsp-observation-${watchedFile.fileName}").apply {
            isDaemon = true
            start()
        }
    }

    override fun run() {
        while (!closed) {
            // Poll court : close() est honoré vite (le WatchService bloque indéfiniment).
            val signal = runCatching { service.poll(200, TimeUnit.MILLISECONDS) }.getOrNull() ?: continue
            var touched = false
            for (event in signal.pollEvents()) {
                val context = event.context()
                if (context is Path && context.fileName.toString() == watchedFile.fileName.toString()) {
                    touched = true
                }
            }
            signal.reset()
            if (touched && !closed) {
                // Amortissement : absorbe la rafale (créer+écrire+renommer).
                try {
                    Thread.sleep(debounceMs)
                } catch (interrupted: InterruptedException) {
                    return
                }
                if (!closed) {
                    runCatching { onChange() }
                        .onFailure { /* la surveillance ne meurt jamais d'un rappel */ }
                }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { key?.cancel() }
        runCatching { service.close() }
        thread?.interrupt()
    }
}
