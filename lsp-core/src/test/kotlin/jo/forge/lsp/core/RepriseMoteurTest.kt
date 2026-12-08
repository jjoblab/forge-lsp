package jo.forge.lsp.core

import java.util.concurrent.CompletableFuture
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import jo.forge.lsp.core.memory.MemoryBudget
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.core.scheduler.Scheduler

/**
 * La REPRISE après crash d'un moteur (lot L8) : un engine dont onSnapshot
 * échoue est RECÉ par sa fabrique, rebranché au client, renourri par
 * l'instantané fautif — et le serveur y REJOUE les documents ouverts du
 * langage. Les autres moteurs ne voient rien ; sans fabrique, l'isolement
 * des lots précédents tient (le serveur survit, l'engine reste muet).
 */
class RepriseMoteurTest {

    /** Un engine qui CRASHE sur son N-ième onSnapshot (compteur partagé par instance). */
    private class EngineFragile(
        private val langue: String,
        private val panes: Int, // nombre d'onSnapshot qui échouent pour CETTE instance
    ) : LanguageEngine {
        var arrete = false
        val evenements = mutableListOf<String>()

        override val languageId: String = langue

        override fun textDocumentService(): TextDocumentService = object : TextDocumentService {
            override fun didOpen(params: DidOpenTextDocumentParams) {
                evenements.add("didOpen:${params.textDocument.uri}")
            }

            override fun didChange(params: org.eclipse.lsp4j.DidChangeTextDocumentParams) = Unit
            override fun didClose(params: org.eclipse.lsp4j.DidCloseTextDocumentParams) = Unit
            override fun didSave(params: org.eclipse.lsp4j.DidSaveTextDocumentParams) = Unit
        }

        override fun workspaceService(): WorkspaceService? = null

        override fun onSnapshot(snapshot: WorkspaceSnapshot) {
            evenements.add("onSnapshot:${snapshot.generation}")
            if (panes > 0) throw IllegalStateException("panne simulée ($langue)")
        }

        override fun connect(client: LanguageClient) {
            evenements.add("connect")
        }

        override fun shutdown() {
            arrete = true
        }
    }

    /** Un engine sain qui enregistre ce qu'il reçoit (l'autre langue du serveur). */
    private class EngineSain(private val langue: String) : LanguageEngine {
        val snapshots = mutableListOf<Int>()
        override val languageId: String = langue
        override fun textDocumentService(): TextDocumentService? = null
        override fun onSnapshot(snapshot: WorkspaceSnapshot) {
            snapshots.add(snapshot.generation)
        }
    }

    /** La source de modèle vide des tests (aucun modèle, aucune surveillance). */
    private object SourceVide : ModelSource {
        override val description: String = "test"
        override fun initialLoad(): LoadedModel = LoadedModel(null, emptyList(), "test", degraded = true)
        override fun startWatching(onChange: () -> Unit) = Unit
        override fun stop() = Unit
    }

    private val ordonnanceur = Scheduler("test-reprise", 1)

    @AfterTest
    fun apres() {
        ordonnanceur.shutdown()
    }

    /** Un serveur monté à la main (le registre est conservé pour diffuser). */
    private fun monter(
        engines: List<LanguageEngine>,
        factories: Map<String, () -> LanguageEngine>,
    ): Pair<ForgeLspServer, EngineRegistry> {
        val registre = EngineRegistry(engines, factories)
        val manager = jo.forge.lsp.core.model.ModelManager(SourceVide, MemoryBudget(-1, false), ordonnanceur)
        val serveur = ForgeLspServer(manager, ordonnanceur, registre, ServerOptions())
        return Pair(serveur, registre)
    }

    private fun instantane(generation: Int): WorkspaceSnapshot =
        WorkspaceSnapshot(null, emptyList(), "test", degraded = true, generation = generation)

    @Test
    fun `un engine qui crashe sur le snapshot est recréé, reconnecté et renourri`() {
        val instances = mutableListOf<EngineFragile>()
        val premier = EngineFragile("java", panes = 1)
        instances.add(premier)
        val (_, registre) = monter(listOf(premier, EngineSain("xml")), mapOf("java" to { EngineFragile("java", 0).also(instances::add) }))

        registre.connectAll(clientFactice())

        val crible = instantane(1)
        registre.broadcast(crible)

        // L'engine fautif est ARRÊTÉ, REMPLACÉ, et le remplaçant a tout reçu.
        assertTrue(premier.arrete, "l'engine fautif est arrêté proprement")
        assertEquals(2, instances.size, "la fabrique a recréé l'engine")
        val remplacement = instances[1]
        assertTrue("onSnapshot:1" in remplacement.evenements, "le remplaçant est renourri par l'instantané fautif")
        assertTrue("connect" in remplacement.evenements, "le remplaçant est rebranché au client")
    }

    @Test
    fun `les autres moteurs ne voient rien du crash`() {
        val fautif = EngineFragile("java", panes = 1)
        val sain = EngineSain("xml")
        val (_, registre) = monter(
            listOf(fautif, sain),
            mapOf("java" to { EngineFragile("java", 0) }),
        )

        registre.broadcast(instantane(1))
        registre.broadcast(instantane(2))

        // L'engine SAIN a servi les DEUX instantanés : le crash du voisin
        // ne lui a rien retiré.
        assertEquals(listOf(1, 2), sain.snapshots)
    }

    @Test
    fun `le serveur rejoue les documents ouverts au moteur repris`() {
        val instances = mutableListOf<EngineFragile>()
        val premier = EngineFragile("java", panes = 1)
        instances.add(premier)
        val (serveur, registre) = monter(
            listOf(premier),
            mapOf("java" to { EngineFragile("java", 0).also(instances::add) }),
        )
        registre.connectAll(clientFactice())

        // Un document Java et un document XML OUVERTS au moment du crash.
        serveur.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem("file:///src/Main.java", "java", 3, "class Main {}"))
        )
        serveur.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem("file:///res/layout.xml", "xml", 1, "<a/>"))
        )

        registre.broadcast(instantane(1))

        val remplacement = instances[1]
        assertTrue(
            "didOpen:file:///src/Main.java" in remplacement.evenements,
            "le document OUVERT du langage est REJOUE au remplaçant : ${remplacement.evenements}",
        )
        assertTrue(
            "didOpen:file:///res/layout.xml" !in remplacement.evenements,
            "le document de l'AUTRE langage n'est pas rejoué au moteur Java",
        )
    }

    @Test
    fun `sans fabrique l'isolement des lots précédents tient`() {
        val fautif = EngineFragile("java", panes = 99) // il plantera TOUJOURS
        val (_, registre) = monter(listOf(fautif), emptyMap())

        registre.broadcast(instantane(1))
        registre.broadcast(instantane(2))

        // Pas de fabrique : l'engine fautif n'est PAS remplacé (le serveur
        // survit — broadcast n'a pas levé), il a vu les deux instantanés
        // sans jamais en sortir vivant.
        assertTrue(!fautif.arrete, "sans fabrique, shutdown n'est pas tenté")
        assertEquals(2, fautif.evenements.count { it.startsWith("onSnapshot") })
    }

    /** Un client factice (les publications ne servent pas le test). */
    private fun clientFactice(): LanguageClient = object : LanguageClient {
        override fun telemetryEvent(obj: Any?) = Unit
        override fun publishDiagnostics(diagnostics: org.eclipse.lsp4j.PublishDiagnosticsParams) = Unit
        override fun showMessage(message: org.eclipse.lsp4j.MessageParams) = Unit
        override fun showMessageRequest(
            requestParams: org.eclipse.lsp4j.ShowMessageRequestParams,
        ): CompletableFuture<org.eclipse.lsp4j.MessageActionItem> = CompletableFuture.completedFuture(null)
        override fun logMessage(message: org.eclipse.lsp4j.MessageParams) = Unit
    }
}
