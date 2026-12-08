package jo.forge.lsp.core.model

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import jo.forge.lsp.core.journal.Logger
import jo.forge.lsp.core.memory.MemoryBudget
import jo.forge.lsp.core.scheduler.CancellationState
import jo.forge.lsp.core.scheduler.Scheduler

/**
 * Le gestionnaire du modèle (§4.3, ADR 0005) : un instantané immuable
 * remplacé atomiquement quand la source signale un changement ; les
 * écouteurs (serveur → client + moteurs) sont avertis APRÈS le
 * remplacement ; la surveillance de la source est amortie (un fichier
 * réécrit produit une rafale d'événements système).
 */
public class ModelManager(
    private val source: ModelSource,
    public val budget: MemoryBudget,
    private val scheduler: Scheduler,
    private val journal: Logger = Logger("modele"),
) {

    private val generation = AtomicInteger(0)
    private val snapshotRef = AtomicReference<WorkspaceSnapshot>(initial())
    private val listeners = CopyOnWriteArrayList<(WorkspaceSnapshot) -> Unit>()
    private val history = java.util.concurrent.ConcurrentHashMap<Int, WorkspaceSnapshot>()

    /** L'instantané courant (jamais null : dégradé explicite avant chargement). */
    public val current: WorkspaceSnapshot
        get() = snapshotRef.get()

    private fun initial(): WorkspaceSnapshot = WorkspaceSnapshot(
        model = null,
        problems = emptyList(),
        origin = "en cours de chargement",
        degraded = true,
        generation = 0,
    )

    /** S'abonne aux remplacements d'instantané (appelé sur le fil de l'ordonnanceur). */
    public fun onChanged(listener: (WorkspaceSnapshot) -> Unit) {
        listeners.add(listener)
    }

    /** Le premier chargement (appelé après initialize — jamais sur son chemin). */
    public fun loadInitial() {
        swapIn(source.initialLoad())
    }

    /**
     * La volonté explicite du client (`initializationOptions.workspaceModel`
     * — chemin ou contenu), captée à initialize : rendue à la source AVANT
     * le premier chargement. Tolérante : une source muète n'entend rien.
     */
    public fun announceClientModel(chemin: java.nio.file.Path?, contenu: String?) {
        runCatching { source.onClientModel(chemin, contenu) }
            .onFailure { journal.warning("annonce du modèle client ignorée (${it.message})") }
    }

    /** Rechargement forcé (forgeLsp/workspace/refresh) — annulable. */
    public fun reload(jeton: CancellationState): WorkspaceSnapshot {
        jeton.throwIfCancelled()
        swapIn(source.initialLoad())
        return current
    }

    /** L'instantané d'une génération passée (pour « modules touchés »), ou null. */
    public fun snapshotOfGeneration(n: Int): WorkspaceSnapshot? = history[n]

    /** L'état de fraîcheur de l'instantané courant (null : source sans opinion). */
    public fun freshness(): Freshness? {
        val snapshot = current
        if (snapshot.generation == 0) return null
        return runCatching { source.freshness(snapshot) }.getOrNull()
    }

    /** Démarre la surveillance de la source (appelé à initialized). */
    public fun startWatching() {
        runCatching {
            source.startWatching {
                // Amorti : une rafale d'événements système (écriture
                // atomique = suppression + renommage) ne déclenche QU'UN
                // rechargement, après 150 ms de calme.
                scheduleReload()
            }
        }.onFailure {
            journal.warning("surveillance impossible (${it.message}) : rechargement manuel via forgeLsp/workspace/refresh")
        }
    }

    /** Arrêt propre : surveillance coupée, ressources libérées. */
    public fun stop() {
        runCatching { source.stop() }
    }

    // ------------------------------------------------------------------

    @Volatile
    private var pendingReload: java.util.concurrent.Future<*>? = null

    private fun scheduleReload() {
        synchronized(this) {
            pendingReload?.cancel(false)
            pendingReload = scheduler.submit(Scheduler.Priority.INDEX) {
                Thread.sleep(150) // amortissement
                swapIn(source.initialLoad())
            }
        }
    }

    private fun swapIn(loaded: LoadedModel) {
        val previous = snapshotRef.get()
        val next = WorkspaceSnapshot(
            model = loaded.model,
            problems = loaded.problems,
            origin = loaded.origin,
            degraded = loaded.degraded,
            generation = generation.incrementAndGet(),
        )
        history[next.generation] = next
        // Historique borné : les vieilles générations ne servent plus.
        while (history.size > 8) {
            history.keys.sorted().firstOrNull()?.let { history.remove(it) }
        }
        snapshotRef.set(next)
        journal.info(
            "instantané ${next.generation} : ${next.moduleIds.size} module(s), " +
                "origine « ${next.origin} », dégradé=${next.degraded} " +
                "(précédent : ${previous.origin})"
        )
        listeners.forEach { listener ->
            runCatching { listener(next) }
                .onFailure { journal.error("écouteur du modèle en échec : ${it.message}") }
        }
    }
}
