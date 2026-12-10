package jo.forge.lsp.engine.kotlin.adapter

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import jo.forge.lsp.engine.kotlin.api.EventIndexationKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.api.PhaseDetailleeIndexationKotlin
import jo.forge.lsp.engine.kotlin.api.PhaseIndexationKotlin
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
 * Lot L16 — LA PROGRESSION de la passe d'indexation Kotlin (`$/progress`)
 * : la naissance à la première CONSTRUCTION, un compte rendu par
 * CHANGEMENT de pourcentage, la fin à PRET — et le SILENCE sans capacité
 * annoncée (le client n'a rien demandé : rien ne part).
 */
class Lot16ProgressionKotlinTest {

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
        phase: PhaseIndexationKotlin,
        faits: Int,
        total: Int,
        detail: PhaseDetailleeIndexationKotlin,
    ): EventIndexationKotlin = EventIndexationKotlin(
        phase = phase,
        faits = faits,
        total = total,
        entryCurrent = null,
        warnings = emptyList(),
        errors = emptyList(),
        phaseDetaillee = detail,
        listWork = emptyList(),
        breakdownIndexeurs = emptyList(),
        durationsPhases = null,
        bilanLastPassage = null,
        settled = false,
        reprises = 0,
    )

    // ---- 1. la naissance, les comptes rendus, la fin -------------------- //

    @Test
    fun `la passe d indexation se signale au client qui la veut`() {
        val adaptateur = ServiceDocumentsKotlin(KotlinLanguageEngineService.unique)
        val client = ClientEnregistreur()
        adaptateur.connect(client)
        adaptateur.capaciteProgression = true
        try {
            // la naissance seule d'abord (total inconnu : aucun compte rendu)
            adaptateur.signalerProgressionIndexation(
                evenement(PhaseIndexationKotlin.CONSTRUCTION, 0, 0, PhaseDetailleeIndexationKotlin.LIBRARIES),
            )
            assertEquals(1, client.jetons.size, "un jeton se crée à la naissance")
            assertEquals(1, client.naissances.size, "une naissance se signale")
            assertEquals("Indexation Kotlin", client.naissances.single().title, "le titre dit le travail")
            assertEquals(0, client.comptesRendus.size, "aucun compte rendu sans total connu")

            adaptateur.signalerProgressionIndexation(
                evenement(PhaseIndexationKotlin.CONSTRUCTION, 2, 4, PhaseDetailleeIndexationKotlin.LIBRARIES),
            )
            val compteRendu = client.comptesRendus.single()
            assertEquals(50, compteRendu.percentage, "le pourcentage se calcule des faits")
            assertEquals("Bibliothèques 2/4", compteRendu.message, "le message dit l'avancée")

            // même pourcentage : le compte rendu ne se répète PAS (throttle)
            adaptateur.signalerProgressionIndexation(
                evenement(PhaseIndexationKotlin.CONSTRUCTION, 2, 4, PhaseDetailleeIndexationKotlin.LIBRARIES),
            )
            assertEquals(1, client.comptesRendus.size, "le compte rendu ne se répète pas")

            // la phase SOURCES se dit dans le message du compte rendu
            adaptateur.signalerProgressionIndexation(
                evenement(PhaseIndexationKotlin.CONSTRUCTION, 3, 4, PhaseDetailleeIndexationKotlin.SOURCES),
            )
            assertEquals("Sources 3/4", client.comptesRendus.last().message, "la phase détaillée se dit")

            adaptateur.signalerProgressionIndexation(evenement(PhaseIndexationKotlin.PRET, 4, 4, PhaseDetailleeIndexationKotlin.NONE))
            assertEquals(1, client.fins.size, "la fin se signale à PRET")
        } finally {
            adaptateur.fermer()
        }
    }

    // ---- 2. sans capacité : silence -------------------------------------- //

    @Test
    fun `sans capacité annoncée la passe reste silencieuse`() {
        val adaptateur = ServiceDocumentsKotlin(KotlinLanguageEngineService.unique)
        val client = ClientEnregistreur()
        adaptateur.connect(client)
        adaptateur.capaciteProgression = false
        try {
            adaptateur.signalerProgressionIndexation(
                evenement(PhaseIndexationKotlin.CONSTRUCTION, 0, 4, PhaseDetailleeIndexationKotlin.LIBRARIES),
            )
            adaptateur.signalerProgressionIndexation(evenement(PhaseIndexationKotlin.PRET, 4, 4, PhaseDetailleeIndexationKotlin.NONE))
            assertTrue(
                client.jetons.isEmpty() && client.naissances.isEmpty() && client.comptesRendus.isEmpty() && client.fins.isEmpty(),
                "rien ne part sans window.workDoneProgress annoncé",
            )
        } finally {
            adaptateur.fermer()
        }
    }
}
