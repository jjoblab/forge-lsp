package jo.forge.lsp.core

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import jo.forge.lsp.core.memory.MemoryBudget
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource
import jo.forge.lsp.core.scheduler.Scheduler

/**
 * Le BANC DE PANNE EN REQUÊTE (lot L9 — la limite « un moteur qui échoue
 * en REQUÊTE n'est pas redémarré » de docs/limites.md, PRISE DE FACE) :
 * un engine dont une requête (complétion) JETTE une exception reçoit la
 * réponse d'erreur du protocole (-32603, erreur interne — le comportement
 * de lsp4j sur une méthode locale fautive), le serveur SURVIT et la
 * requête SUIVANTE est servie — par le moteur repris par sa FABRIQUE si
 * l'assembleur en fournit une, sinon par le moteur resté en place.
 *
 * Le filage est le VRAI JSON-RPC sur tuyaux en processus
 * ([LspServerFactory.connectStdio]) : le code d'erreur -32603 n'existe
 * qu'au fil — un appel direct de méthode ne le verrait jamais.
 */
class RepriseRequeteTest {

    /** Un engine qui PANNE sur sa complétion, sain partout ailleurs. */
    private class EngineFautif : LanguageEngine {
        var requetes = 0

        override val languageId: String = "kotlin"

        override fun textDocumentService(): TextDocumentService = object : TextDocumentService {
            override fun didOpen(params: DidOpenTextDocumentParams) = Unit
            override fun didChange(params: org.eclipse.lsp4j.DidChangeTextDocumentParams) = Unit
            override fun didClose(params: org.eclipse.lsp4j.DidCloseTextDocumentParams) = Unit
            override fun didSave(params: org.eclipse.lsp4j.DidSaveTextDocumentParams) = Unit

            override fun hover(params: HoverParams): CompletableFuture<Hover> =
                CompletableFuture.completedFuture(Hover(MarkupContent("markdown", "survol")))

            override fun completion(
                params: CompletionParams,
            ): CompletableFuture<Either<List<CompletionItem>, CompletionList>> {
                requetes++
                if (requetes == 1) throw IllegalStateException("panne simulée en requête")
                return CompletableFuture.completedFuture(Either.forLeft(emptyList()))
            }
        }

        override fun workspaceService(): WorkspaceService? = null
    }

    /** La source de modèle vide des tests. */
    private object SourceVide : ModelSource {
        override val description: String = "test"
        override fun initialLoad(): LoadedModel = LoadedModel(null, emptyList(), "test", degraded = true)
        override fun startWatching(onChange: () -> Unit) = Unit
        override fun stop() = Unit
    }

    private val ordonnanceur = Scheduler("test-requete", 1)
    private var branchement: LspServerFactory.ServerHandle? = null

    @AfterTest
    fun apres() {
        branchement?.close()
        ordonnanceur.shutdown()
    }

    /** Monte le serveur au VRAI filage JSON-RPC (tuyaux en processus). */
    private fun monter(): Pair<LspServerFactory.BuiltServer, LspTestProxy> {
        val moteur = EngineFautif()
        val construit = LspServerFactory.build(
            SourceVide,
            ServerOptions(),
            engines = listOf(moteur),
            engineFactories = mapOf("kotlin" to { EngineFautif() }),
        )
        // Les tuyaux : le client écrit sur sortieVersServeur (lue par le
        // serveur), le serveur écrit sur sortieVersClient (lue par le test).
        val entreeServeur = PipedInputStream()
        val sortieVersServeur = PipedOutputStream(entreeServeur)
        val sortieVersClient = PipedInputStream()
        val ecritureServeur = PipedOutputStream(sortieVersClient)
        branchement = LspServerFactory.connectStdio(construit, entreeServeur, ecritureServeur)
        val proxy = LspTestProxy(sortieVersServeur, sortieVersClient)
        proxy.initialize()
        proxy.didOpen()
        return Pair(construit, proxy)
    }

    @Test
    fun `une requête qui jette rend -32603 et le serveur survit`() {
        val (_, proxy) = monter()

        // La première complétion PANNE : le fil répond -32603 (erreur
        // interne du protocole — le comportement de lsp4j sur une méthode
        // locale fautive), jamais un crash ni un client qui pend.
        val reponsePanne = proxy.completion(1)
        assertTrue(
            "\"error\":" in reponsePanne.replace(" ", ""),
            "la panne se voit comme une erreur JSON-RPC : $reponsePanne",
        )
        assertTrue(
            "\"code\":-32603" in reponsePanne.replace(" ", ""),
            "le code est internal error : $reponsePanne",
        )

        // La requête SUIVANTE est servie (hover) : le serveur a survécu.
        val survol = proxy.hover(2)
        assertTrue("survol" in survol, "le moteur répond encore : $survol")

        // Et la requête FAUTIVE elle-même redevient serviable (le moteur
        // n'est pas redémarré — la limite documentée — mais il n'est pas
        // empoisonné : la panne était la première complétion, pas toutes).
        val apres = proxy.completion(3)
        assertTrue("\"result\":" in apres, "la complétion revient (une réponse, pas une erreur) : $apres")
    }

    /** Le client de test : écrit/reçoit les cadres JSON-RPC à la main. */
    private class LspTestProxy(
        private val sortie: PipedOutputStream,
        private val entree: PipedInputStream,
    ) {
        private val cadres = java.util.concurrent.ConcurrentLinkedQueue<String>()

        /** La leçon du lot L8, ré-appliquée : Content-Length compte en
         *  OCTETS — un lecteur en caractères désynchronise sur un « é »
         *  multioctet et perd les cadres suivants. */
        private fun lireLigne(flux: java.io.InputStream): String? {
            val octets = java.io.ByteArrayOutputStream()
            var c = flux.read()
            while (c != -1 && c != '\n'.code) {
                octets.write(c)
                c = flux.read()
            }
            if (c == -1 && octets.size() == 0) return null
            return octets.toString("UTF-8").trimEnd('\r')
        }

        private val fil = Thread {
            runCatching {
                while (true) {
                    val ligne = lireLigne(entree) ?: return@runCatching
                    if (!ligne.startsWith("Content-Length:", ignoreCase = true)) continue
                    val longueur = ligne.substringAfter(':').trim().toInt()
                    // Les en-têtes jusqu'à la ligne vide.
                    while (true) {
                        val enTete = lireLigne(entree) ?: return@runCatching
                        if (enTete.isEmpty()) break
                    }
                    val tampon = ByteArray(longueur)
                    var lus = 0
                    while (lus < longueur) {
                        val n = entree.read(tampon, lus, longueur - lus)
                        if (n < 0) return@runCatching
                        lus += n
                    }
                    cadres.add(String(tampon, 0, lus, Charsets.UTF_8))
                }
            }
        }.apply { isDaemon = true; start() }

        fun initialize() {
            ecrire(
                """{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"capabilities":{},"rootUri":null}}""",
            )
            attendre(0)
            ecrire("""{"jsonrpc":"2.0","method":"initialized","params":{}}""")
        }

        fun didOpen() {
            ecrire(
                """{"jsonrpc":"2.0","method":"textDocument/didOpen","params":{""" +
                    """"textDocument":{"uri":"file:///test.kt","languageId":"kotlin","version":1,"text":""}}}""",
            )
        }

        fun hover(id: Long): String {
            ecrire(
                """{"jsonrpc":"2.0","id":$id,"method":"textDocument/hover","params":{""" +
                    """"textDocument":{"uri":"file:///test.kt"},"position":{"line":0,"character":0}}}""",
            )
            return attendre(id)
        }

        fun completion(id: Long): String {
            ecrire(
                """{"jsonrpc":"2.0","id":$id,"method":"textDocument/completion","params":{""" +
                    """"textDocument":{"uri":"file:///test.kt"},"position":{"line":0,"character":0}}}""",
            )
            return attendre(id)
        }

        private fun attendre(id: Long, delaiMs: Long = 10_000): String {
            val echeance = System.currentTimeMillis() + delaiMs
            val motif = "\"id\":$id[,}]"
            while (System.currentTimeMillis() < echeance) {
                cadres.firstOrNull { it.contains(Regex(motif)) }?.let { return it }
                Thread.sleep(20)
            }
            throw AssertionError("aucune réponse à l'id $id — cadres : ${cadres.toList()}")
        }

        private fun ecrire(corps: String) {
            val octets = corps.toByteArray(Charsets.UTF_8)
            sortie.write("Content-Length: ${octets.size}\r\n\r\n".toByteArray(Charsets.US_ASCII))
            sortie.write(octets)
            sortie.flush()
        }
    }
}
