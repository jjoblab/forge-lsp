package jo.forge.lsp.core.scheduler

import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * L'ordonnanceur priorisé et l'annulation coopérative (ADR 0005) :
 * les priorités s'appliquent à égalité de file, l'annulation achève en
 * `-32800`, le jeton interrompt le travail à son prochain point de coupure.
 */
class SchedulerTest {

    @Test
    fun `les priorites passent devant a egalite d ordre d arrivee`() {
        val scheduler = Scheduler("test-priorites", 1)
        try {
            val journal = mutableListOf<String>()
            val barriere = java.util.concurrent.CountDownLatch(1)
            // Un travail INDEX occupe le fil ; pendant ce temps on enfile.
            scheduler.submit(Scheduler.Priority.INDEX) { barriere.await() }
            Thread.sleep(50) // laisse le travail INDEX démarrer
            scheduler.submit(Scheduler.Priority.INDEX) { journal.add("index-1") }
            scheduler.submit(Scheduler.Priority.TYPING) { journal.add("saisie") }
            scheduler.submit(Scheduler.Priority.DIAGNOSTICS) { journal.add("diagnostics") }
            scheduler.submit(Scheduler.Priority.INDEX) { journal.add("index-2") }
            barriere.countDown()
            scheduler.awaitTermination(5000)
            // La saisie passe devant les INDEX déjà en file ; à priorité
            // égale, l'ordre d'arrivée est conservé.
            assertEquals(listOf("saisie", "diagnostics", "index-1", "index-2"), journal)
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun `l annulation achève la requête en moins 32800`() {
        val scheduler = Scheduler("test-annulation", 1)
        try {
            val occupe = java.util.concurrent.CountDownLatch(1)
            val futur = scheduler.submitRequest("req-1", Scheduler.Priority.TYPING) { jeton ->
                occupe.countDown()
                while (!jeton.isCancelled) Thread.sleep(10)
                jeton.throwIfCancelled()
                "jamais atteint"
            }
            assertTrue(occupe.await(5, TimeUnit.SECONDS), "le travail devrait démarrer")
            // La fenêtre de course (machine chargée) : l'annulation peut
            // arriver APRÈS l'achèvement de la requête — le registre ne
            // la porte plus, cancelRequest répond FAUX légitimement. On
            // retorne brièvement : la requête doit être annulable OU déjà
            // achevée ; l'intention du test (réponse -32800, jamais un
            // résultat normal) reste vérifiée intégralement ci-dessous.
            val annulableOuAchevee = run {
                val echeance = System.currentTimeMillis() + 2000
                while (System.currentTimeMillis() < echeance) {
                    if (scheduler.cancelRequest("req-1")) return@run true
                    if (futur.isDone) return@run true
                    Thread.sleep(10)
                }
                false
            }
            assertTrue(annulableOuAchevee, "la requête devrait être annulable ou achevée")
            try {
                futur.get(5, TimeUnit.SECONDS)
                throw AssertionError("la requête annulée ne devrait pas répondre")
            } catch (attendu: java.util.concurrent.ExecutionException) {
                val erreur = attendu.cause
                assertTrue(erreur is org.eclipse.lsp4j.jsonrpc.ResponseErrorException, "cause : $erreur")
                val code = (erreur as org.eclipse.lsp4j.jsonrpc.ResponseErrorException).responseError.code
                assertEquals(
                    org.eclipse.lsp4j.jsonrpc.messages.ResponseErrorCode.RequestCancelled.value,
                    code,
                )
            }
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun `annuler une requête inconnue est un non-événement`() {
        val scheduler = Scheduler("test-inconnue", 1)
        try {
            assertEquals(false, scheduler.cancelRequest("inexistante"))
            assertEquals(false, scheduler.cancelRequest(null))
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun `une requête non annulée répond normalement`() {
        val scheduler = Scheduler("test-normal", 1)
        try {
            val futur = scheduler.submitRequest<String>("req-2", Scheduler.Priority.TYPING) { "résultat" }
            assertEquals("résultat", futur.get(5, TimeUnit.SECONDS))
        } finally {
            scheduler.shutdown()
        }
    }
}
