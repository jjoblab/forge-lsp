package jo.forge.lsp.testing

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import jo.forge.lsp.core.model.Freshness
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource
import jo.forge.lsp.core.model.WorkspaceSnapshot

/**
 * Une source de modèle scriptée pour les tests : la charge à servir se
 * programme, les changements se déclenchent à la main, les appels et
 * l'arrêt se comptent.
 */
public class ScriptedModelSource(
    initial: LoadedModel,
    override val description: String = initial.origin,
) : ModelSource {

    @Volatile
    public var nextLoad: LoadedModel = initial

    public val loads: AtomicInteger = AtomicInteger()
    public val stops: AtomicInteger = AtomicInteger()

    private val watchers = CopyOnWriteArrayList<() -> Unit>()

    override fun initialLoad(): LoadedModel {
        loads.incrementAndGet()
        return nextLoad
    }

    override fun freshness(snapshot: WorkspaceSnapshot): Freshness = Freshness.UNKNOWN

    override fun startWatching(onChange: () -> Unit) {
        watchers.add(onChange)
    }

    override fun stop() {
        stops.incrementAndGet()
    }

    /** Simule un changement de la source : nouvelle charge + notification des observateurs. */
    public fun change(newLoad: LoadedModel) {
        nextLoad = newLoad
        watchers.forEach { it() }
    }

    /** Simule un simple événement de surveillance (le contenu ne change pas). */
    public fun touch() {
        watchers.forEach { it() }
    }
}
