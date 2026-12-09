package jo.forge.lsp.core

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.ApplyWorkspaceEditParams
import org.eclipse.lsp4j.ApplyWorkspaceEditResponse
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.MessageType
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.launch.LSPLauncher
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageClientAware
import org.eclipse.lsp4j.services.LanguageServer
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource

/**
 * Lot L15 — le pont in-process des éditeurs embarqués (Pigma) : le contrat
 * `LanguageClientAware` y est LE câblage du client. Le `beside()` de Pigma
 * (`LspWorkspace.inProcess(...)`) monte DEUX lanceurs sur des tubes croisés
 * et ne branche le client au serveur QUE si celui-ci expose l'interface —
 * lsp4j ne le fait JAMAIS à la place du lanceur (vérifié dans ses sources).
 *
 * Ce test rejoue EXACTEMENT ce montage, tubes compris : un serveur sans
 * moteur (le modèle DÉGRADÉ annonce sa limite par `window/showMessage` —
 * un message serveur→client sans engine), puis la publication directe par
 * le chemin du client câblé. Il épingle aussi l'enveloppe : un client
 * STANDARD est servi sur tout le protocole, seule la notification forge
 * `forgeLsp/workspace/changed` ne peut pas y voyager (interface standard,
 * dégradation honnête).
 */
class BranchementClientPigmaTest {

    /** Le client d'enregistrement côté éditeur (ce que Pigma y reçoit). */
    private class ClientEnregistreur : LanguageClient {
        val messages = ConcurrentLinkedQueue<MessageParams>()
        val journal = ConcurrentLinkedQueue<MessageParams>()
        val publications = ConcurrentLinkedQueue<PublishDiagnosticsParams>()
        val demandes = ConcurrentLinkedQueue<String>()

        override fun telemetryEvent(object_: Any?) = Unit

        override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams) {
            publications.add(diagnostics)
        }

        override fun showMessage(messageParams: MessageParams) {
            messages.add(messageParams)
        }

        override fun showMessageRequest(requestParams: ShowMessageRequestParams): CompletableFuture<MessageActionItem> {
            demandes.add("showMessageRequest")
            return CompletableFuture.completedFuture(MessageActionItem(""))
        }

        override fun logMessage(messageParams: MessageParams) {
            journal.add(messageParams)
        }

        override fun applyEdit(params: ApplyWorkspaceEditParams): CompletableFuture<ApplyWorkspaceEditResponse> {
            demandes.add("applyEdit")
            return CompletableFuture.completedFuture(ApplyWorkspaceEditResponse(true))
        }
    }

    /** La source de modèle vide des tests (aucun modèle, dégradation annoncée). */
    private object SourceDegradee : ModelSource {
        override val description: String = "test-l15"
        override fun initialLoad(): LoadedModel =
            LoadedModel(null, emptyList(), "test-l15", degraded = true)
        override fun startWatching(onChange: () -> Unit) = Unit
        override fun stop() = Unit
    }

    private lateinit var construit: LspServerFactory.BuiltServer

    @AfterTest
    fun apres() {
        if (::construit.isInitialized) construit.scheduler.shutdown()
    }

    // ------------------------------------------------------------------ //
    // Le contrat : le serveur expose le chemin STANDARD du client
    // ------------------------------------------------------------------ //

    @Test
    fun `le serveur expose LanguageClientAware - le contrat du pont in-process`() {
        val construit = LspServerFactory.build(SourceDegradee)
        try {
            assertIs<LanguageClientAware>(construit.server, "le pont de Pigma ne câble QUE ce contrat")
        } finally {
            construit.scheduler.shutdown()
        }
    }

    @Test
    fun `un client ForgeLsp passe direct - le canal changed vit`() {
        val construit = LspServerFactory.build(SourceDegradee)
        try {
            val forgeClient = object : ForgeLspClient {
                override fun telemetryEvent(object_: Any?) = Unit
                override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams) = Unit
                override fun showMessage(messageParams: MessageParams) = Unit
                override fun showMessageRequest(requestParams: ShowMessageRequestParams): CompletableFuture<MessageActionItem> =
                    CompletableFuture.completedFuture(MessageActionItem(""))
                override fun logMessage(messageParams: MessageParams) = Unit
                override fun workspaceChanged(params: WorkspaceChangedParams) = Unit
            }
            construit.server.connect(forgeClient)
            assertEquals(forgeClient, construit.server.client, "aucune enveloppe : le client forge passe tel quel")
        } finally {
            construit.scheduler.shutdown()
        }
    }

    // ------------------------------------------------------------------ //
    // Le montage beside() : deux lanceurs sur tubes croisés, client
    // standard branché par LanguageClientAware (le chemin Pigma)
    // ------------------------------------------------------------------ //

    private class MontageBeside {
        val client = ClientEnregistreur()
        val serveur: LspServerFactory.BuiltServer
        val proxy: LanguageServer
        private val sorties: Array<PipedOutputStream>

        init {
            // Deux tubes croisés : client → serveur, serveur → client (le
            // montage exact de LspSession.beside() de Pigma).
            val entreeServeur = PipedInputStream(1 shl 16)
            val sortieServeur = PipedOutputStream()
            val entreeClient = PipedInputStream(1 shl 16)
            val sortieClient = PipedOutputStream()
            // Le client ÉCRIT dans l'entrée du serveur, le serveur ÉCRIT
            // dans l'entrée du client (les tubes croisés de beside()).
            sortieClient.connect(entreeServeur)
            sortieServeur.connect(entreeClient)
            val versServeur = sortieClient // ce que le client ÉCRIT
            val versClient = sortieServeur // ce que le serveur ÉCRIT

            serveur = LspServerFactory.build(SourceDegradee)
            val lanceurServeur = LSPLauncher.createServerLauncher(
                serveur.server, entreeServeur, versClient,
            )
            lanceurServeur.startListening()
            // LE GESTE DU PONT : le client n'est câblé QUE par ce contrat.
            (serveur.server as LanguageClientAware).connect(lanceurServeur.remoteProxy)

            val lanceurClient = LSPLauncher.createClientLauncher(client, entreeClient, versServeur)
            lanceurClient.startListening()
            proxy = lanceurClient.remoteProxy
            sorties = arrayOf(sortieServeur, sortieClient)
        }

        /** Ferme les ÉCRITURES : chaque lecteur voit la fin de flux (le
         * harnais du module testing ferme pareil — aucun fil ne survit). */
        fun fermer() {
            sorties.forEach { runCatching(it::close) }
        }
    }

    @Test
    fun `le montage beside recoit le message de degradation du serveur`() {
        val montage = MontageBeside()
        construit = montage.serveur
        try {
            val initialize = montage.proxy.initialize(InitializeParams())
            assertNotNull(initialize.get(10, TimeUnit.SECONDS).capabilities, "la négociation passe les tubes")
            montage.proxy.initialized(org.eclipse.lsp4j.InitializedParams())

            // initialized déclenche le chargement de fond : la source DÉGRADÉE
            // annonce sa limite par window/showMessage — serveur → client, par
            // le chemin LanguageClientAware SEUL (aucun autre câblage n'existe).
            val echeance = System.currentTimeMillis() + 10_000
            while (montage.client.messages.isEmpty() && System.currentTimeMillis() < echeance) {
                Thread.sleep(50)
            }
            assertTrue(
                montage.client.messages.isNotEmpty(),
                "le message de dégradation est arrivé AU CLIENT par le pont",
            )
            assertEquals(
                MessageType.Info,
                montage.client.messages.first().type,
                "c'est l'annonce de mode limité, pas une erreur",
            )
        } finally {
            montage.fermer()
        }
    }

    @Test
    fun `la publication passe par le chemin câblé - les tubes transportent`() {
        val montage = MontageBeside()
        construit = montage.serveur
        try {
            montage.proxy.initialize(InitializeParams()).get(10, TimeUnit.SECONDS)
            montage.proxy.initialized(org.eclipse.lsp4j.InitializedParams())

            // Le chemin exact des diagnostics d'un engine : le client câblé
            // (l'enveloppe du client standard) → le proxy distant → les tubes →
            // le client de l'éditeur. Sans moteur, la publication se déclenche
            // du côté serveur par son canal — c'est le MÊME fil.
            val publication = PublishDiagnosticsParams()
            publication.uri = "file:///projet/Main.java"
            val serveur = montage.serveur.server
            val cable = serveur.client
            assertNotNull(cable, "le client est câblé par le pont")
            cable.publishDiagnostics(publication)

            val echeance = System.currentTimeMillis() + 10_000
            while (montage.client.publications.isEmpty() && System.currentTimeMillis() < echeance) {
                Thread.sleep(50)
            }
            assertEquals(
                "file:///projet/Main.java",
                montage.client.publications.firstOrNull()?.uri,
                "la publication a voyagé jusqu'à l'éditeur",
            )
        } finally {
            montage.fermer()
        }
    }

    @Test
    fun `un client standard est enveloppe - changed ne voyage pas - le reste oui`() {
        val construit = LspServerFactory.build(SourceDegradee)
        try {
            val brut = ClientEnregistreur()
            construit.server.connect(brut)
            val cable = construit.server.client
            assertNotNull(cable, "l'enveloppe est posée")
            val brutStandard: LanguageClient = brut
            assertTrue(cable !== brutStandard, "le client standard est ENVELOPPÉ (le canal forge exige l'interface forge)")

            // Tout le protocole part au client enveloppé…
            val params = PublishDiagnosticsParams()
            params.uri = "file:///x/A.java"
            cable.publishDiagnostics(params)
            assertEquals(1, brut.publications.size, "la publication est DÉLÉGUÉE")

            cable.showMessage(MessageParams(MessageType.Warning, "mode limité"))
            assertEquals(1, brut.messages.size, "le message est DÉLÉGUÉ")

            // …sauf la notification forge, muette sans erreur.
            cable.workspaceChanged(WorkspaceChangedParams("test", emptyList(), 1))
            assertEquals(emptyList<String>(), brut.demandes.toList(), "aucun appel inattendu sur le client")
        } finally {
            construit.scheduler.shutdown()
        }
    }
}
