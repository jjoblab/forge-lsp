package jo.forge.lsp.core.journal

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant

/**
 * Le journal structuré (§8) : niveaux, puits multiples (client LSP via
 * `window/logMessage`, fichier optionnel avec rotation), JAMAIS de
 * contenu de fichier en dessous du niveau TRACE.
 *
 * Le puits client n'est pas branché ici : le serveur y délègue — le
 * journal reste utilisable hors protocole (tests, CLI).
 */
public class Logger public constructor(
    /** Le nom du sous-système qui journalise (« modele », « ordonnanceur »…). */
    public val subsystem: String,
    level: Level = Level.INFO,
) {

    /** Les niveaux, du plus bavard au plus silencieux. */
    public enum class Level(public val label: String) {
        TRACE("trace"),
        DEBUG("debug"),
        INFO("info"),
        WARNING("warning"),
        ERROR("error"),
    }

    /** Un puits de sortie. */
    public fun interface Sink {
        public fun write(level: Level, subsystem: String, message: String)
    }

    public companion object {
        }

    @Volatile
    public var level: Level = level

    private val sinks = mutableListOf<Sink>()
    private val lock = Any()

    /** Ajoute un puits (avant le premier message, de préférence). */
    public fun addSink(sink: Sink) {
        synchronized(lock) { sinks.add(sink) }
    }

    public fun trace(message: String): Unit = log(Level.TRACE, message)
    public fun debug(message: String): Unit = log(Level.DEBUG, message)
    public fun info(message: String): Unit = log(Level.INFO, message)
    public fun warning(message: String): Unit = log(Level.WARNING, message)
    public fun error(message: String): Unit = log(Level.ERROR, message)

    private fun log(level: Level, message: String) {
        if (level.ordinal < this.level.ordinal) return
        synchronized(lock) {
            sinks.forEach { it.write(level, subsystem, message) }
        }
    }

    /** Un puits fichier avec rotation simple (tronque au-delà de [maxSize] octets). */
    public class FileSink private constructor(
        private val file: Path,
        private val maxSize: Long,
    ) : Sink {
        public companion object {
            /** Ouvre (crée les répertoires parents) ; jette en cas d'échec d'accès. */
            public fun open(file: Path, maxSize: Long = 1_048_576): FileSink {
                file.toAbsolutePath().parent?.let { Files.createDirectories(it) }
                return FileSink(file.toAbsolutePath(), maxSize)
            }
        }

        private val lock = Any()

        override fun write(level: Level, subsystem: String, message: String) {
            synchronized(lock) {
                try {
                    if (Files.exists(file) && Files.size(file) > maxSize) {
                        Files.delete(file) // rotation : le journal n'est pas une donnée
                    }
                    Files.writeString(
                        file,
                        "${Instant.now()} ${level.label} [$subsystem] $message\n",
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND,
                    )
                } catch (ignored: Exception) {
                    // Un journal ne fait jamais échouer le serveur.
                }
            }
        }
    }
}
