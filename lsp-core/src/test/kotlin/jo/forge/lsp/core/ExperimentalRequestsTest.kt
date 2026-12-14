package jo.forge.lsp.core

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.TextDocumentPositionParams
import org.eclipse.lsp4j.launch.LSPLauncher
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageClientAware
import org.eclipse.lsp4j.services.LanguageServer
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource

/**
 * LE CONTRAT EXPÉRIMENTAL DU SERVEUR ASSEMBLÉ (chantier B de l'éditeur) :
 * `textDocument/superDefinition` et `textDocument/decompiledSource`
 * vivent sur l'interface [ExperimentalRequests] IMPLÉMENTÉE par
 * [ForgeLspServer] — le montage beside() de Pigma (deux lanceurs sur
 * tubes croisés, le miroir exact de [BranchementClientPigmaTest]) doit
 * les porter AU CLIENT :
 *
 *  * le client découvre les méthodes par
 *    `ServiceEndpoints.toServiceObject(proxy, ExperimentalRequests)`
 *    (le proxy distant du lanceur est un `Endpoint` — le geste exact
 *    que fera la session de Pigma) ;
 *  * la requête super est ROUTÉE au moteur du LANGAGE du document
 *    (languageId capté à didOpen, miroir du routage standard) ;
 *  * un moteur SANS le contrat répond la liste VIDE (jamais
 *    l'exception, jamais le null — la réponse honnête) ;
 *  * la décompilation passe les moteurs TOURN À TOUR (le premier
 *    qui rend une source non vide gagne).
 */
class ExperimentalRequestsTest {

    /** Un moteur qui sert le contrat expérimental (le miroir Kotlin). */
    private class MoteurSuper(private val langue: String) : LanguageEngine {
        val supersRendus = mutableListOf<String>()
        var sourceRendue: String? = null

        override val languageId: String = langue

        override fun textDocumentService(): TextDocumentService = object : TextDocumentService, ExperimentalRequests {
            override fun didOpen(params: DidOpenTextDocumentParams) = Unit
            override fun didChange(params: org.eclipse.lsp4j.DidChangeTextDocumentParams) = Unit
            override fun didClose(params: org.eclipse.lsp4j.DidCloseTextDocumentParams) = Unit
            override fun didSave(params: org.eclipse.lsp4j.DidSaveTextDocumentParams) = Unit

            override fun superDefinition(params: TextDocumentPositionParams): CompletableFuture<List<SuperTargetWire>> {
                supersRendus.add(params.textDocument.uri)
                return CompletableFuture.completedFuture(
                    listOf(
                        SuperTargetWire(
                            path = "/projet/Base.java",
                            start = 42,
                            end = 48,
                            label = "onCreate  ·  Base",
                        ),
                    ),
                )
            }

            override fun decompiledSource(params: ParamsFqcnWire): CompletableFuture<SourceDecompiledWire> =
                CompletableFuture.completedFuture(SourceDecompiledWire(sourceRendue))
        }

        override fun workspaceService(): WorkspaceService? = null

        override fun contributeCapabilities(): ServerCapabilities = ServerCapabilities().apply {
            experimental = mapOf("superDefinitionProvider" to true)
        }

        override fun connect(client: LanguageClient) = Unit
    }

    /** Un moteur muet au contrat (le miroir XML). */
    private class MoteurMuet : LanguageEngine {
        override val languageId: String = "xml"

        override fun textDocumentService(): TextDocumentService = object : TextDocumentService {
            override fun didOpen(params: DidOpenTextDocumentParams) = Unit
            override fun didChange(params: org.eclipse.lsp4j.DidChangeTextDocumentParams) = Unit
            override fun didClose(params: org.eclipse.lsp4j.DidCloseTextDocumentParams) = Unit
            override fun didSave(params: org.eclipse.lsp4j.DidSaveTextDocumentParams) = Unit
        }

        override fun workspaceService(): WorkspaceService? = null

        override fun contributeCapabilities(): ServerCapabilities = ServerCapabilities()

        override fun connect(client: LanguageClient) = Unit
    }

    /** La source de modèle vide des tests. */
    private object SourceVide : ModelSource {
        override val description: String = "test"
        override fun initialLoad(): LoadedModel = LoadedModel(null, emptyList(), "test", degraded = true)
        override fun startWatching(onChange: () -> Unit) = Unit
        override fun stop() = Unit
    }

    /** Le montage beside() : deux lanceurs sur tubes croisés. */
    private class Montage(moteurs: List<LanguageEngine>) {
        val serveur: LspServerFactory.BuiltServer
        val proxy: LanguageServer
        val experimental: ExperimentalRequests
        private val sorties: Array<PipedOutputStream>

        init {
            val entreeServeur = PipedInputStream(1 shl 16)
            val sortieServeur = PipedOutputStream()
            val entreeClient = PipedInputStream(1 shl 16)
            val sortieClient = PipedOutputStream()
            sortieClient.connect(entreeServeur)
            sortieServeur.connect(entreeClient)
            serveur = LspServerFactory.build(SourceVide, engines = moteurs)
            val lanceurServeur = LSPLauncher.createServerLauncher(serveur.server, entreeServeur, sortieServeur)
            lanceurServeur.startListening()
            (serveur.server as LanguageClientAware).connect(lanceurServeur.remoteProxy)
            val client = object : LanguageClient {
                override fun telemetryEvent(object_: Any?) = Unit
                override fun publishDiagnostics(diagnostics: org.eclipse.lsp4j.PublishDiagnosticsParams) = Unit
                override fun showMessage(messageParams: org.eclipse.lsp4j.MessageParams) = Unit
                override fun showMessageRequest(
                    requestParams: org.eclipse.lsp4j.ShowMessageRequestParams,
                ): CompletableFuture<org.eclipse.lsp4j.MessageActionItem> =
                    CompletableFuture.completedFuture(org.eclipse.lsp4j.MessageActionItem(""))
                override fun logMessage(messageParams: org.eclipse.lsp4j.MessageParams) = Unit
                override fun applyEdit(
                    params: org.eclipse.lsp4j.ApplyWorkspaceEditParams,
                ): CompletableFuture<org.eclipse.lsp4j.ApplyWorkspaceEditResponse> =
                    CompletableFuture.completedFuture(org.eclipse.lsp4j.ApplyWorkspaceEditResponse(true))
            }
            // LE GESTE DE LA SESSION PIGMA : le lanceur DU CLIENT porte les
            // DEUX interfaces distantes — le standard ET le contrat
            // expérimental. C'EST LA CLÉ du fil : le typage des RÉPONSES
            // s'y résout (l'interface seule, hors lanceur, laisse la
            // réponse non typée — le null silencieux du diagnostic).
            @Suppress("UNCHECKED_CAST")
            val lanceurClient = org.eclipse.lsp4j.jsonrpc.Launcher
                .Builder<LanguageServer>()
                .setLocalService(client)
                .setRemoteInterfaces(
                    listOf(LanguageServer::class.java, ExperimentalRequests::class.java)
                        as Collection<Class<LanguageServer>>,
                )
                .setClassLoader(LanguageServer::class.java.classLoader)
                .setInput(entreeClient)
                .setOutput(sortieClient)
                .create()
            lanceurClient.startListening()
            proxy = lanceurClient.remoteProxy
            // le proxy porte les DEUX contrats (le standard ET
            // l'expérimental) — le cast est le geste du client.
            experimental = proxy as ExperimentalRequests
            sorties = arrayOf(sortieServeur, sortieClient)
        }

        fun fermer() {
            sorties.forEach { runCatching(it::close) }
        }
    }

    private var montage: Montage? = null

    @AfterTest
    fun apres() {
        montage?.fermer()
        montage?.serveur?.scheduler?.shutdown()
    }

    /** L'ouverture d'un document (le languageId s'y capture). */
    private fun ouvrir(serveur: ForgeLspServer, uri: String, langue: String) {
        val params = DidOpenTextDocumentParams()
        params.textDocument = TextDocumentItem(uri, langue, 1, "class Base {}\n")
        serveur.didOpen(params)
    }

    @Test
    fun `les noms du fil se decouvrent`() {
        val noms = org.eclipse.lsp4j.jsonrpc.services.ServiceEndpoints
            .getSupportedMethods(ForgeLspServer::class.java).keys
        assertTrue(noms.contains("textDocument/superDefinition"), "le nom exact du fil vit")
        assertTrue(noms.contains("textDocument/decompiledSource"), "le nom de la décompilation vit")
    }

    @Test
    fun `super voyage au moteur du langage - le routage du contrat`() {
        val moteur = MoteurSuper("kotlin")
        montage = Montage(listOf(moteur, MoteurMuet()))
        val montage = montage!!
        try {
            assertNotNull(
                montage.proxy.initialize(InitializeParams()).get(10, TimeUnit.SECONDS).capabilities,
                "la négociation passe les tubes",
            )
            ouvrir(montage.serveur.server, "file:///projet/Impl.kt", "kotlin")

            val params = TextDocumentPositionParams()
            params.textDocument = TextDocumentIdentifier("file:///projet/Impl.kt")
            params.position = Position(2, 8)

            val cibles = montage.experimental.superDefinition(params).get(10, TimeUnit.SECONDS)

            assertEquals(1, cibles.size, "la cible du moteur est servie au client")
            assertEquals("/projet/Base.java", cibles.first().path, "le contrat du fil (path/start/end/label) tient")
            assertEquals(42, cibles.first().start)
            assertEquals(48, cibles.first().end)
            assertEquals("onCreate  ·  Base", cibles.first().label)
            assertEquals(
                listOf("file:///projet/Impl.kt"),
                moteur.supersRendus,
                "la requête a bien été ROUTÉE au moteur du langage",
            )
        } finally {
            montage.fermer()
        }
    }

    @Test
    fun `un moteur sans contrat rend la liste vide - jamais l'exception`() {
        montage = Montage(listOf(MoteurMuet()))
        val montage = montage!!
        try {
            assertNotNull(
                montage.proxy.initialize(InitializeParams()).get(10, TimeUnit.SECONDS).capabilities,
            )
            ouvrir(montage.serveur.server, "file:///projet/vue.xml", "xml")

            val params = TextDocumentPositionParams()
            params.textDocument = TextDocumentIdentifier("file:///projet/vue.xml")
            params.position = Position(0, 1)
            val cibles = montage.experimental.superDefinition(params).get(10, TimeUnit.SECONDS)

            assertTrue(cibles.isEmpty(), "le moteur muet répond la liste VIDE honnête")
        } finally {
            montage.fermer()
        }
    }

    @Test
    fun `la decompilation passe les moteurs tour a tour`() {
        val muet = MoteurSuper("java").apply { sourceRendue = null }
        val servant = MoteurSuper("kotlin").apply { sourceRendue = "class Base {}" }
        montage = Montage(listOf(muet, servant))
        val montage = montage!!
        try {
            assertNotNull(
                montage.proxy.initialize(InitializeParams()).get(10, TimeUnit.SECONDS).capabilities,
            )
            val reponse = montage.experimental.decompiledSource(ParamsFqcnWire("demo.Base"))
                .get(10, TimeUnit.SECONDS)
            assertEquals("class Base {}", reponse.source, "le SECOND moteur a servi la source (le muet passe la main)")
        } finally {
            montage.fermer()
        }
    }

    @Test
    fun `la decompilation sans servant rend la source nulle`() {
        montage = Montage(listOf(MoteurMuet()))
        val montage = montage!!
        try {
            assertNotNull(
                montage.proxy.initialize(InitializeParams()).get(10, TimeUnit.SECONDS).capabilities,
            )
            val reponse = montage.experimental.decompiledSource(ParamsFqcnWire("demo.Base"))
                .get(10, TimeUnit.SECONDS)
            assertEquals(null, reponse.source, "la réponse honnête du serveur sans décompilateur")
        } finally {
            montage.fermer()
        }
    }
}
