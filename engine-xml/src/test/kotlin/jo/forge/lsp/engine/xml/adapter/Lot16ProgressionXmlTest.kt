package jo.forge.lsp.engine.xml.adapter

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import jo.forge.lsp.engine.xml.api.EventIndexationXml
import jo.forge.lsp.engine.xml.api.PhaseIndexationXml
import jo.forge.lsp.engine.xml.api.PhaseDetailleeIndexationXml
import jo.forge.lsp.engine.xml.session.XmlEngineInHouse
import org.eclipse.lsp4j.ApplyWorkspaceEditParams
import org.eclipse.lsp4j.ApplyWorkspaceEditResponse
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.ProgressParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.WorkDoneProgressBegin
import org.eclipse.lsp4j.WorkDoneProgressCreateParams
import org.eclipse.lsp4j.WorkDoneProgressEnd
import org.eclipse.lsp4j.WorkDoneProgressReport
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.services.LanguageClient

/**
 * Lot L16 — LA PROGRESSION de la passe d'indexation XML (`$/progress`) :
 * la naissance à la première CONSTRUCTION, un compte rendu par
 * CHANGEMENT de pourcentage, la fin à PRET — et le SILENCE sans capacité
 * annoncée (miroir exact de la passe Kotlin).
 */
class Lot16ProgressionXmlTest {

    /** Le client qui enregistre les créations de jeton et les notifications. */
    private class ClientEnregistreur : LanguageClient {
        val jetons = ConcurrentLinkedQueue<String>()
        val naissances = ConcurrentLinkedQueue<WorkDoneProgressBegin>()
        val comptesRendus = ConcurrentLinkedQueue<WorkDoneProgressReport>()
        val fins = ConcurrentLinkedQueue<WorkDoneProgressEnd>()

        override fun createProgress(params: WorkDoneProgressCreateParams): CompletableFuture<Void> {
            jetons.add(params.token.left)
            return CompletableFuture.completedFuture(null)
        }

        override fun notifyProgress(params: ProgressParams) {
            when (val valeur = params.value.left) {
                is WorkDoneProgressBegin -> naissances.add(valeur)
                is WorkDoneProgressReport -> comptesRendus.add(valeur)
                is WorkDoneProgressEnd -> fins.add(valeur)
            }
        }

        override fun telemetryEvent(object_: Any?) = Unit

        override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams) = Unit

        override fun showMessage(messageParams: MessageParams) = Unit

        override fun showMessageRequest(requestParams: ShowMessageRequestParams): CompletableFuture<MessageActionItem> =
            CompletableFuture.completedFuture(MessageActionItem(""))

        override fun logMessage(messageParams: MessageParams) = Unit

        override fun applyEdit(params: ApplyWorkspaceEditParams): CompletableFuture<ApplyWorkspaceEditResponse> =
            CompletableFuture.completedFuture(ApplyWorkspaceEditResponse(true))
    }

    /** Un événement synthétique du passage (la forme publiée au moteur). */
    private fun evenement(
        phase: PhaseIndexationXml,
        faits: Int,
        total: Int,
    ): EventIndexationXml = EventIndexationXml(
        phase = phase,
        faits = faits,
        total = total,
        entryCurrent = null,
        warnings = emptyList(),
        errors = emptyList(),
        phaseDetaillee = PhaseDetailleeIndexationXml.NONE,
        listWork = emptyList(),
        breakdownIndexeurs = emptyList(),
        durationsPhases = null,
        bilanLastPassage = null,
        settled = false,
        reprises = 0,
    )

    // ---- 1. la naissance, les comptes rendus, la fin -------------------- //

    @Test
    fun `la passe d indexation xml se signale au client qui la veut`() {
        val adaptateur = ServiceDocumentsXml(XmlEngineInHouse())
        val client = ClientEnregistreur()
        adaptateur.connect(client)
        adaptateur.capaciteProgression = true
        try {
            // la naissance seule d'abord (total inconnu : aucun compte rendu)
            adaptateur.signalerProgressionIndexation(evenement(PhaseIndexationXml.CONSTRUCTION, 0, 0))
            assertEquals(1, client.jetons.size, "un jeton se crée à la naissance")
            assertEquals(1, client.naissances.size, "une naissance se signale")
            assertEquals("Indexation XML", client.naissances.single().title, "le titre dit le travail")
            assertEquals(0, client.comptesRendus.size, "aucun compte rendu sans total connu")

            adaptateur.signalerProgressionIndexation(evenement(PhaseIndexationXml.CONSTRUCTION, 5, 10))
            val compteRendu = client.comptesRendus.single()
            assertEquals(50, compteRendu.percentage, "le pourcentage se calcule des faits")
            assertEquals("Ressources 5/10", compteRendu.message, "le message dit l'avancée")

            // même pourcentage : le compte rendu ne se répète PAS (throttle)
            adaptateur.signalerProgressionIndexation(evenement(PhaseIndexationXml.CONSTRUCTION, 5, 10))
            assertEquals(1, client.comptesRendus.size, "le compte rendu ne se répète pas")

            adaptateur.signalerProgressionIndexation(evenement(PhaseIndexationXml.PRET, 10, 10))
            assertEquals(1, client.fins.size, "la fin se signale à PRET")
        } finally {
            adaptateur.fermer()
        }
    }

    // ---- 2. sans capacité : silence -------------------------------------- //

    @Test
    fun `sans capacité annoncée la passe xml reste silencieuse`() {
        val adaptateur = ServiceDocumentsXml(XmlEngineInHouse())
        val client = ClientEnregistreur()
        adaptateur.connect(client)
        adaptateur.capaciteProgression = false
        try {
            adaptateur.signalerProgressionIndexation(evenement(PhaseIndexationXml.CONSTRUCTION, 0, 10))
            adaptateur.signalerProgressionIndexation(evenement(PhaseIndexationXml.PRET, 10, 10))
            assertTrue(
                client.jetons.isEmpty() && client.naissances.isEmpty() && client.comptesRendus.isEmpty() && client.fins.isEmpty(),
                "rien ne part sans window.workDoneProgress annoncé",
            )
        } finally {
            adaptateur.fermer()
        }
    }
}
