package jo.forge.lsp.core.scheduler

import java.util.PriorityQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Future
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.eclipse.lsp4j.jsonrpc.ResponseErrorException
import org.eclipse.lsp4j.jsonrpc.messages.ResponseErrorCode

/**
 * L'ordonnanceur priorisé (§8, ADR 0005) : le fil de lecture JSON-RPC ne
 * fait JAMAIS de travail long — chaque requête soumet ici.
 *
 * - Priorités : SAISIE > DIAGNOSTICS > INDEX (à égalité, ordre d'arrivée).
 * - Annulation coopérative : le registre relie l'id de requête LSP au
 *   travail en cours ; `$/cancelRequest` achève le future en `-32800`
 *   et pose le jeton — le travail s'arrête à son prochain point de coupure.
 * - Un fil d'exécution par défaut (ordre déterministe, pas de tempête de
 *   threads sur appareil) ; configurable pour les moteurs (L4+).
 */
public class Scheduler public constructor(
    nomThreads: String = "forge-lsp",
    nombreThreads: Int = 1,
) {

    /** Les priorités, de la plus haute à la plus basse. */
    public enum class Priority {
        /** Interaction utilisateur : complétion, hover, signature. */
        TYPING,

        /** Publication des diagnostics (amortie en amont). */
        DIAGNOSTICS,

        /** Travaux de fond : index, scans. */
        INDEX,
    }

    internal class Travail(
        val priorite: Priority,
        val sequence: Long,
        val runnable: Runnable,
    ) : Comparable<Travail> {
        override fun compareTo(other: Travail): Int {
            val parPriorite = priorite.ordinal.compareTo(other.priorite.ordinal)
            return if (parPriorite != 0) parPriorite else sequence.compareTo(other.sequence)
        }
    }

    private val lock = ReentrantLock()
    private val condition = lock.newCondition()
    private val queue = PriorityQueue<Travail>()
    private var sequence = 0L
    private var closed = false
    private val requests = ConcurrentHashMap<String, CompletableFuture<Any?>>()
    private val tokens = ConcurrentHashMap<String, CancellationState>()

    private val threads: List<Thread> = (1..nombreThreads.coerceAtLeast(1)).map { index ->
        Thread({ loop() }, "$nomThreads-$index").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Soumet un travail interne (pas une requête LSP) : non annulable,
     * le future se complète quand le travail a tourné.
     */
    public fun submit(priority: Priority, block: () -> Unit): Future<*> {
        val future = CompletableFuture<Unit>()
        enfiler(priority) {
            try {
                block()
                future.complete(Unit)
            } catch (echec: Throwable) {
                future.completeExceptionally(echec)
            }
        }
        return future
    }

    /**
     * Soumet une requête LSP : le future visible côté protocole. L'annulation
     * vient de DEUX chemins — lsp4j (`RemoteEndpoint` annule le future en
     * attente quand `$/cancelRequest` arrive) ou [cancelRequest] (interne) —
     * dans les deux cas le future s'achève, le jeton se pose, et le travail
     * s'arrête à son prochain point de coupure (coopératif).
     */
    public fun <T> submitRequest(
        requestId: Any?,
        priority: Priority,
        block: (jeton: CancellationState) -> T,
    ): CompletableFuture<T> {
        val future = CompletableFuture<Any?>()
        val jeton = CancellationState()
        if (requestId != null) {
            requests[requestId.toString()] = future
            tokens[requestId.toString()] = jeton
        }
        // Toute complétion du future (réponse, annulation lsp4j, erreur)
        // pose le jeton : le travail en cours s'arrêtera à son prochain
        // point de coupure — jamais d'interruption brutale de fil.
        future.whenComplete { _, _ -> jeton.cancel() }
        enfiler(priority) {
            try {
                if (future.isDone) return@enfiler // annulée pendant l'attente
                future.complete(block(jeton))
            } catch (annulation: RequestCancelledException) {
                future.completeExceptionally(reponseAnnulee(annulation.messageClair))
            } catch (echec: Throwable) {
                future.completeExceptionally(echec)
            } finally {
                if (requestId != null) {
                    requests.remove(requestId.toString())
                    tokens.remove(requestId.toString())
                }
            }
        }
        @Suppress("UNCHECKED_CAST")
        return future as CompletableFuture<T>
    }

    /** Annule la requête [requestId] : future en `-32800`, jeton posé, retour immédiat.
     * Le future est retiré du registre AVANT de poser le jeton : le travail
     * ne peut pas s'auto-annuler avant nous (il attend le jeton). */
    public fun cancelRequest(requestId: Any?): Boolean {
        if (requestId == null) return false
        val key = requestId.toString()
        val future = requests.remove(key) ?: return false
        tokens.remove(key)?.cancel()
        return future.completeExceptionally(reponseAnnulee())
    }

    /** Le nombre de requêtes LSP en cours (statut, journaux). */
    public val requestsInFlight: Int
        get() = requests.size

    private fun reponseAnnulee(message: String = "requête annulée par le client"): ResponseErrorException =
        ResponseErrorException(
            org.eclipse.lsp4j.jsonrpc.messages.ResponseError(
                ResponseErrorCode.RequestCancelled, message, null)
        )

    private fun enfiler(priority: Priority, runnable: () -> Unit) {
        lock.withLock {
            if (closed) throw IllegalStateException("the scheduler is shut down")
            queue.add(Travail(priority, sequence++, Runnable { runnable() }))
            condition.signal()
        }
    }

    private fun loop() {
        while (true) {
            val work = lock.withLock {
                while (queue.isEmpty() && !closed) condition.await()
                if (closed) null else queue.poll()
            } ?: return
            work.runnable.run()
        }
    }

    /** Arrêt : plus aucun nouveau travail, les fils se terminent après la file. */
    public fun shutdown() {
        lock.withLock {
            closed = true
            condition.signalAll()
        }
    }

    /** Attends la fin effective des fils (tests) — au plus [delaiMs]. */
    public fun awaitTermination(delaiMs: Long) {
        val fin = System.currentTimeMillis() + delaiMs
        for (thread in threads) {
            val restant = fin - System.currentTimeMillis()
            if (restant <= 0) return
            thread.join(restant)
        }
    }
}
