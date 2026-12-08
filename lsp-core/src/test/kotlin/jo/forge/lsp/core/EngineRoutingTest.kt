package jo.forge.lsp.core

import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionList
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.Hover
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.MarkupContent
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource

/**
 * Le routage des requêtes vers les engines (ADR 0007, lot L4) : une requête
 * sur un document va à l'engine du LANGAGE du document (languageId capté à
 * didOpen, repli par extension) ; sans engine, la réponse honnête est null ;
 * les capacités des engines fusionnent dans initialize ; le client branché
 * atteint les engines.
 */
class EngineRoutingTest {

    /** Un engine factice qui enregistre tout ce qu'il reçoit. */
    private class EngineFactice(private val langue: String) : LanguageEngine {
        val recus = mutableListOf<String>()
        var clientRecu: LanguageClient? = null
        var capacitesRecues: ClientCapabilities? = null

        override val languageId: String = langue

        override fun textDocumentService(): TextDocumentService = object : TextDocumentService {
            override fun didOpen(params: DidOpenTextDocumentParams) = Unit
            override fun didChange(params: org.eclipse.lsp4j.DidChangeTextDocumentParams) = Unit
            override fun didClose(params: org.eclipse.lsp4j.DidCloseTextDocumentParams) = Unit
            override fun didSave(params: org.eclipse.lsp4j.DidSaveTextDocumentParams) = Unit

            override fun hover(params: HoverParams): CompletableFuture<Hover> {
                recus.add("hover:${params.textDocument.uri}")
                return CompletableFuture.completedFuture(Hover(MarkupContent("markdown", "survol-$langue")))
            }

            override fun completion(params: CompletionParams): CompletableFuture<Either<List<CompletionItem>, CompletionList>> {
                recus.add("completion:${params.textDocument.uri}")
                return CompletableFuture.completedFuture(Either.forLeft(emptyList()))
            }
        }

        override fun workspaceService(): WorkspaceService? = null

        override fun contributeCapabilities(): ServerCapabilities = ServerCapabilities().apply {
            hoverProvider = Either.forLeft(true)
        }

        override fun onClientCapabilities(capabilities: ClientCapabilities) {
            capacitesRecues = capabilities
        }

        override fun connect(client: LanguageClient) {
            clientRecu = client
        }
    }

    /** La source de modèle vide des tests (aucun modèle, aucune surveillance). */
    private object SourceVide : ModelSource {
        override val description: String = "test"
        override fun initialLoad(): LoadedModel = LoadedModel(null, emptyList(), "test", degraded = true)
        override fun startWatching(onChange: () -> Unit) = Unit
        override fun stop() = Unit
    }

    private fun serveur(engines: List<LanguageEngine>): ForgeLspServer =
        LspServerFactory.build(SourceVide, engines = engines).server

    private fun hoverParams(uri: String): HoverParams =
        HoverParams(TextDocumentIdentifier(uri), Position(0, 0))

    @Test
    fun `une requête va à l engine du langage du document ouvert`() {
        val java = EngineFactice("java")
        val xml = EngineFactice("xml")
        val serveur = serveur(listOf(java, xml))
        serveur.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem("file:///a/Main.java", "java", 1, "class A {}"))
        )
        val survol = serveur.hover(hoverParams("file:///a/Main.java")).get()
        assertEquals("survol-java", survol.contents.right.value)
        assertTrue("hover:file:///a/Main.java" in java.recus)
        assertTrue(xml.recus.isEmpty(), "l'engine XML ne reçoit rien")
    }

    @Test
    fun `le repli par extension sert les documents non ouverts`() {
        val java = EngineFactice("java")
        val serveur = serveur(listOf(java))
        // Document JAMAIS ouvert : l'extension .java route quand même.
        serveur.hover(hoverParams("file:///x/NonOuvert.java")).get()
        assertTrue("hover:file:///x/NonOuvert.java" in java.recus)
    }

    @Test
    fun `sans engine la réponse honnête est null`() {
        val serveur = serveur(emptyList())
        serveur.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem("file:///a/Main.java", "java", 1, "class A {}"))
        )
        assertNull(serveur.hover(hoverParams("file:///a/Main.java")).get())
    }

    @Test
    fun `les capacités des engines fusionnent dans initialize`() {
        val java = EngineFactice("java")
        val serveur = serveur(listOf(java))
        val params = InitializeParams()
        params.capabilities = ClientCapabilities()
        val resultat = serveur.initialize(params).get()
        assertTrue(resultat.capabilities.hoverProvider.isLeft && resultat.capabilities.hoverProvider.left)
        // Le serveur reste maître de la synchronisation des documents.
        assertTrue(resultat.capabilities.textDocumentSync.isLeft)
    }

    @Test
    fun `les capacités du client traversent vers les engines`() {
        val java = EngineFactice("java")
        val serveur = serveur(listOf(java))
        val params = InitializeParams()
        params.capabilities = ClientCapabilities()
        serveur.initialize(params).get()
        assertEquals(params.capabilities, java.capacitesRecues)
    }

    @Test
    fun `le client branché atteint les engines`() {
        val java = EngineFactice("java")
        val serveur = serveur(listOf(java))
        val client = object : ForgeLspClient {
            override fun telemetryEvent(obj: Any?) = Unit
            override fun publishDiagnostics(diagnostics: org.eclipse.lsp4j.PublishDiagnosticsParams) = Unit
            override fun showMessage(message: org.eclipse.lsp4j.MessageParams) = Unit
            override fun showMessageRequest(
                request: org.eclipse.lsp4j.ShowMessageRequestParams
            ): CompletableFuture<org.eclipse.lsp4j.MessageActionItem> =
                CompletableFuture.completedFuture(org.eclipse.lsp4j.MessageActionItem())
            override fun logMessage(message: org.eclipse.lsp4j.MessageParams) = Unit
            override fun workspaceChanged(params: WorkspaceChangedParams) = Unit
        }
        serveur.client = client
        assertEquals(client, java.clientRecu)
    }

    @Test
    fun `le magasin du serveur capture le languageId des documents ouverts`() {
        val serveur = serveur(emptyList())
        serveur.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem("file:///a/Main.java", "java", 1, "class A {}"))
        )
        assertEquals("java", serveur.documents.languageOf("file:///a/Main.java"))
        assertEquals(null, serveur.documents.languageOf("file:///a/Autre.kt"))
        assertEquals("java", serveur.langueParExtension("file:///a/Encore.java"))
        assertEquals("kotlin", serveur.langueParExtension("file:///a/S.kt"))
        assertEquals("xml", serveur.langueParExtension("file:///a/layout.xml"))
        assertEquals(null, serveur.langueParExtension("file:///a/README.md"))
    }
}
