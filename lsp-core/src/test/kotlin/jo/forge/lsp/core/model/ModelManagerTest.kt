package jo.forge.lsp.core.model

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import jo.forge.lsp.core.memory.MemoryBudget
import jo.forge.lsp.core.scheduler.Scheduler
import jo.forge.lsp.model.WorkspaceModel

/**
 * Le gestionnaire de modèle : remplacement atomique, générations, écouteurs,
 * fraîcheur déléguée à la source (ADR 0005).
 */
class ModelManagerTest {

    private class SourceScriptee(
        var chargeSuivante: LoadedModel,
    ) : ModelSource {
        override val description: String = "source de test"
        var appels: Int = 0
        override fun initialLoad(): LoadedModel {
            appels++
            return chargeSuivante
        }

        val changements = CopyOnWriteArrayList<() -> Unit>()
        override fun startWatching(onChange: () -> Unit) {
            changements.add(onChange)
        }

        override fun stop() = Unit
    }

    private fun modele(vararg ids: String): WorkspaceModel = WorkspaceModel(
        schemaVersion = "1.0.0",
        workspaceRoot = "/x",
        modules = ids.map { id ->
            jo.forge.lsp.model.WorkspaceModule(id = id, dir = "/x/${id.removePrefix(":")}", kind = jo.forge.lsp.model.ModuleKind.JAVA_LIBRARY)
        },
    )

    private fun managerAvec(source: SourceScriptee): Pair<ModelManager, Scheduler> {
        val scheduler = Scheduler("test-modele", 1)
        val manager = ModelManager(source, MemoryBudget(-1, false), scheduler)
        return Pair(manager, scheduler)
    }

    @Test
    fun `le premier chargement remplace l instantané initial et avertit`() {
        val source = SourceScriptee(LoadedModel(modele(":a"), emptyList(), ".forge/workspace.json", degraded = false))
        val (manager, scheduler) = managerAvec(source)
        try {
            val recues = CopyOnWriteArrayList<WorkspaceSnapshot>()
            manager.onChanged { recues.add(it) }
            manager.loadInitial()
            assertEquals(1, manager.current.generation)
            assertEquals(listOf(":a"), manager.current.moduleIds)
            assertEquals(".forge/workspace.json", manager.current.origin)
            assertEquals(1, recues.size)
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun `le rechargement incrémente la génération et garde l historique`() {
        val source = SourceScriptee(LoadedModel(modele(":a"), emptyList(), "source", degraded = false))
        val (manager, scheduler) = managerAvec(source)
        try {
            manager.loadInitial()
            source.chargeSuivante = LoadedModel(modele(":a", ":b"), emptyList(), "source", degraded = false)
            manager.reload(jo.forge.lsp.core.scheduler.CancellationState())
            assertEquals(2, manager.current.generation)
            assertEquals(listOf(":a", ":b"), manager.current.moduleIds)
            assertEquals(listOf(":a"), manager.snapshotOfGeneration(1)?.moduleIds)
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun `un modele invalide devient un instantané dégradé jamais un crash`() {
        val source = SourceScriptee(LoadedModel(null, listOf(
            jo.forge.lsp.model.ValidationProblem(jo.forge.lsp.model.Severity.ERROR, "/x", "cassé")
        ), "source cassée", degraded = true))
        val (manager, scheduler) = managerAvec(source)
        try {
            manager.loadInitial()
            assertTrue(manager.current.degraded)
            assertEquals(null, manager.current.model)
            assertEquals(1, manager.current.problems.size)
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun `la surveillance amorce un rechargement amorti`() {
        val source = SourceScriptee(LoadedModel(modele(":a"), emptyList(), "source", degraded = false))
        val (manager, scheduler) = managerAvec(source)
        try {
            manager.loadInitial()
            manager.startWatching()
            // La rafale : trois événements système d'un seul remplacement.
            source.changements.forEach { it() }
            source.chargeSuivante = LoadedModel(modele(":a", ":b"), emptyList(), "source", degraded = false)
            // L'amortissement est de 150 ms : on attend calmement.
            val fin = System.currentTimeMillis() + 3000
            while (manager.current.generation < 2 && System.currentTimeMillis() < fin) Thread.sleep(50)
            assertEquals(2, manager.current.generation, "le rechargement amorti aurait dû arriver")
            // Une rafale = UN rechargement (les événements sont fusionnés
            // par l'amortissement — un seul chargement de plus).
            assertEquals(2, source.appels, "appels : ${source.appels}")
        } finally {
            scheduler.shutdown()
        }
    }
}
