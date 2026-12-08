package jo.forge.lsp.core.memory

import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Le budget mémoire (§8) : configurable (`--max-heap`, `--low-memory`),
 * registre LRU des éléments évinceables (ASTs, résolutions — les moteurs
 * s'y inscriront en L4+), compteurs exposés par `forgeLsp/workspace/status`.
 * Le mode basse mémoire (appareil) est un citoyen de première classe :
 * il abaisse les plafonds d'éviction dès la construction.
 */
public class MemoryBudget public constructor(
    /** Le plafond de tas visé en Mo (option --max-heap ; -1 = défaut de la JVM). */
    public val maxHeapMb: Int,
    /** Le mode basse mémoire (option --low-memory) : plafonds divisés par deux. */
    public val lowMemory: Boolean,
) {

    /** Un élément évinceable : le registre peut le jeter sous pression. */
    public interface Evictable {
        /** Libère l'élément (appelé une fois au plus). */
        public fun evict()
    }

    /** Le plafond d'entrées du registre LRU (moitié en basse mémoire). */
    public val lruCapacity: Int = (if (lowMemory) 128 else 256)

    private val limiteOctets: Long =
        (if (maxHeapMb > 0) maxHeapMb.toLong() * 1024 * 1024 else Runtime.getRuntime().maxMemory()) /
            (if (lowMemory) 2 else 1)

    private val evictions = AtomicLong(0)
    private val lock = Any()
    private val lru = object : LinkedHashMap<String, Evictable>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Evictable>): Boolean {
            val evincer = size > lruCapacity
            if (evincer) {
                eldest.value.evict()
                evictions.incrementAndGet()
            }
            return evincer
        }
    }

    /** Enregistre un élément évinceable (une clé par document/résolution). */
    public fun register(key: String, element: Evictable) {
        synchronized(lock) {
            lru.remove(key)?.let { ancien -> ancien.evict(); evictions.incrementAndGet() }
            lru[key] = element
        }
    }

    /** Retire un élément sans l'évincer (fermeture propre d'un document). */
    public fun unregister(key: String) {
        synchronized(lock) { lru.remove(key) }
    }

    /** Évince tout (pression mémoire, arrêt). */
    public fun evictAll() {
        synchronized(lock) {
            lru.values.forEach { it.evict() }
            evictions.addAndGet(lru.size.toLong())
            lru.clear()
        }
    }

    /** L'usage courant de la JVM (Mo), pour le statut. */
    public val usedHeapMb: Long
        get() = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)

    /** Le plafond visé (Mo), pour le statut. */
    public val limitMb: Long
        get() = limiteOctets / (1024 * 1024)

    /** Le nombre d'évictions depuis le démarrage. */
    public val evictionCount: Long
        get() = evictions.get()

    /** Le nombre d'entrées actuellement enregistrées. */
    public val registeredCount: Int
        get() = synchronized(lock) { lru.size }

    /** Vrai quand l'usage dépasse 80 % du plafond — signal d'éviction agressive. */
    public val underPressure: Boolean
        get() = limiteOctets > 0 &&
            (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) > limiteOctets * 4 / 5
}
