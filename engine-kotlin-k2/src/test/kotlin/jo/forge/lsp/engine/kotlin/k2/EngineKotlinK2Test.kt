// engine-kotlin-k2 — forge-lsp (lot L9, ADR 0011). Tests du DÉCORATEUR :
// délégation du SPI, fusion des publications (étage 1 d'abord, l'oracle
// ensuite — dédupliquée), coalescence des sauvegardes, didClose,
// indisponibilité annoncée UNE FOIS, arrêt propre.
package jo.forge.lsp.engine.kotlin.k2

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.engine.kotlin.k2.adapter.EngineKotlinK2
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.MessageType
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService

class EngineKotlinK2Test {

    @org.junit.jupiter.api.io.TempDir
    lateinit var root: Path

    // ── Les factices ──────────────────────────────────────────────────

    /** Le moteur étage 1 factice : enregistre tout, ne fait rien. */
    private class MoteurFactice : LanguageEngine {
        override val languageId: String = "kotlin"
        val didSaveRecus = ConcurrentLinkedQueue<DidSaveTextDocumentParams>()
        val didCloseRecus = ConcurrentLinkedQueue<DidCloseTextDocumentParams>()
        @Volatile var clientRecu: LanguageClient? = null
        @Volatile var arrete = false
        @Volatile var instantanes = 0

        private val service = java.lang.reflect.Proxy.newProxyInstance(
            MoteurFactice::class.java.classLoader,
            arrayOf(TextDocumentService::class.java),
        ) { _, methode, args ->
            when (methode.name) {
                "didSave" -> didSaveRecus.add(args!![0] as DidSaveTextDocumentParams)
                "didClose" -> didCloseRecus.add(args!![0] as DidCloseTextDocumentParams)
            }
            null
        } as TextDocumentService

        override fun textDocumentService(): TextDocumentService = service
        override fun workspaceService(): WorkspaceService? = null
        override fun onSnapshot(snapshot: WorkspaceSnapshot) { instantanes++ }
        override fun contributeCapabilities(): ServerCapabilities =
            ServerCapabilities().apply { hoverProvider = org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(true) }
        override fun connect(client: LanguageClient) { clientRecu = client }
        override fun shutdown() { arrete = true }
    }

    /** L'oracle factice : la réponse est POSÉE par le test. */
    private class OracleFactice(@Volatile var reponse: ResultatK2) : OracleK2() {
        val consultations = ConcurrentLinkedQueue<Pair<Path, List<Path>>>()
        override fun diagnostiquer(
            fichier: Path,
            racinesSources: List<Path>,
            classpath: List<Path>,
            languageVersion: String?,
            jvmTarget: String?,
            pluginsJars: List<Path>,
            options: K2Options,
        ): ResultatK2 {
            consultations.add(fichier to racinesSources)
            return reponse
        }
    }

    /** Le client factice : enregistre publications et messages. */
    private class ClientFactice : LanguageClient {
        val publications = ConcurrentLinkedQueue<PublishDiagnosticsParams>()
        val messages = ConcurrentLinkedQueue<MessageParams>()
        override fun telemetryEvent(`object`: Any?) = Unit
        override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams) {
            publications.add(diagnostics)
        }
        override fun showMessage(messageParams: MessageParams) { messages.add(messageParams) }
        override fun showMessageRequest(
            requestParams: org.eclipse.lsp4j.ShowMessageRequestParams,
        ): CompletableFuture<org.eclipse.lsp4j.MessageActionItem> =
            CompletableFuture.completedFuture(org.eclipse.lsp4j.MessageActionItem())
        override fun logMessage(messageParams: MessageParams) = Unit
    }

    // ── Les montages ──────────────────────────────────────────────────

    /** La fixture : un module dont la racine déclarée porte A.kt. */
    private fun monter(
        reponseOracle: ResultatK2 = ResultatK2.Succes(emptyList()),
        delaiActivationMs: Long = 10,
    ): Triple<EngineKotlinK2, MoteurFactice, ClientFactice> {
        val src = root.resolve("src")
        Files.createDirectories(src)
        Files.writeString(src.resolve("A.kt"), "package demo\n\nval a: Int = 1\n")
        val moteur = MoteurFactice()
        val oracle = OracleFactice(reponseOracle)
        val decorateur = EngineKotlinK2(
            moteur,
            K2Options(delaiActivationMs = delaiActivationMs, delaiExpirationSecondes = 10),
            oracle,
        )
        val client = ClientFactice()
        decorateur.connect(client)
        decorateur.onSnapshot(
            WorkspaceSnapshot(
                model = modele(src),
                problems = emptyList(),
                origin = "test",
                degraded = false,
                generation = 1,
            ),
        )
        return Triple(decorateur, moteur, client)
    }

    private fun modele(src: Path): WorkspaceModel = WorkspaceModel(
        schemaVersion = "1.0.0",
        workspaceRoot = root.toString(),
        modules = listOf(
            WorkspaceModule(
                id = ":app",
                dir = root.toString(),
                kind = ModuleKind.KOTLIN_JVM,
                sourceSets = listOf(SourceSetEntry(name = "main", kotlinRoots = listOf(src.toString()))),
            ),
        ),
    )

    private fun uri(): String = root.resolve("src/A.kt").toUri().toString()

    /** Attend qu'un prédicat passe (poll honnête, jamais de sleep aveugle). */
    private fun attendre(delaiMs: Long = 5_000, predicat: () -> Boolean) {
        val echeance = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < echeance) {
            if (predicat()) return
            Thread.sleep(25)
        }
    }

    private fun diagnosticEtage1(uri: String): PublishDiagnosticsParams {
        val plage = Range(Position(2, 14), Position(2, 21))
        return PublishDiagnosticsParams(
            uri,
            listOf(
                Diagnostic().apply {
                    range = plage
                    severity = DiagnosticSeverity.Error
                    message = "unresolved reference: inconnu"
                    source = "etage1"
                },
            ),
        )
    }

    // ── Les tests ─────────────────────────────────────────────────────

    @Test
    fun `le SPI est délégué à l'étage 1`() {
        val (decorateur, moteur, _) = monter()
        assertEquals("kotlin", decorateur.languageId)
        assertTrue(decorateur.contributeCapabilities().hoverProvider.left)
        assertEquals(1, moteur.instantanes, "onSnapshot traverse")
        assertNull(decorateur.workspaceService(), "l'étage 1 factice n'en a pas")
        decorateur.shutdown()
        assertTrue(moteur.arrete, "shutdown traverse")
    }

    @Test
    fun `la publication de l'étage 1 traverse PUIS l'oracle enrichit à la sauvegarde`() {
        // Même PLACE (ligne 3 1-based → 2 0-based, colonne 15 → 14), même
        // texte : l'étage 1 l'a déjà dit — l'oracle ne le RÉPÈTE pas.
        val k2 = DiagnosticK2(3, 15, DiagnosticK2.GraviteK2.ERROR, "unresolved reference: inconnu")
        val (decorateur, moteur, client) = monter(ResultatK2.Succes(listOf(k2)))
        val uri = uri()

        // L'étage 1 publie (via le client qu'il a REÇU — le fusionneur).
        moteur.clientRecu!!.publishDiagnostics(diagnosticEtage1(uri))
        assertEquals(1, client.publications.size, "une publication, sans fusion")
        assertEquals(1, client.publications.first().diagnostics.size)

        // La sauvegarde déclenche l'oracle : union dédupliquée — le K2
        // DÉJÀ DIT par l'étage 1 n'est pas répété, le NOUVEAU s'ajoute.
        decorateur.textDocumentService().didSave(
            DidSaveTextDocumentParams(TextDocumentIdentifier(uri)),
        )
        attendre { client.publications.size >= 2 }
        assertEquals(1, moteur.didSaveRecus.size, "didSave traverse à l'étage 1")
        val fusionnee = client.publications.last()
        assertEquals(uri, fusionnee.uri)
        assertEquals(1, fusionnee.diagnostics.size, "le doublon est dédupliqué : $fusionnee")
    }

    @Test
    fun `l'oracle dit ce que l'étage 1 ne sait pas — la provenance voyage`() {
        val k2 = listOf(
            DiagnosticK2(4, 5, DiagnosticK2.GraviteK2.ERROR, "type mismatch: expected Int"),
        )
        val (decorateur, moteur, client) = monter(ResultatK2.Succes(k2))
        val uri = uri()
        moteur.clientRecu!!.publishDiagnostics(diagnosticEtage1(uri))
        decorateur.textDocumentService().didSave(
            DidSaveTextDocumentParams(TextDocumentIdentifier(uri)),
        )
        attendre { client.publications.size >= 2 }
        val fusionnee = client.publications.last()
        assertEquals(2, fusionnee.diagnostics.size, "l'étage 1 + l'oracle")
        val oracle = fusionnee.diagnostics.last()
        assertEquals("forge-lsp-k2", oracle.source, "la provenance étage 2 est étiquetée")
        assertEquals(3, oracle.range.start.line, "ligne 0-based (4 1-based)")
    }

    @Test
    fun `les sauvegardes rapprochées se coalescent en UNE consultation`() {
        val (decorateur, moteur, _) = monter(delaiActivationMs = 300)
        val uri = uri()
        repeat(3) {
            decorateur.textDocumentService().didSave(
                DidSaveTextDocumentParams(TextDocumentIdentifier(uri)),
            )
            Thread.sleep(50)
        }
        // Chaque sauvegarde ANNULE la consultation en attente et la
        // reprogramme : la salve entière ne consulte qu'à sa fin.
        Thread.sleep(700)
        assertEquals(3, moteur.didSaveRecus.size, "les didSave traversent tous")
        assertEquals(1, consultationsDu(decorateur), "une consultation par salve")
    }

    /** La sonde des consultations (réflexion : l'oracle factice est interne). */
    private fun consultationsDu(decorateur: EngineKotlinK2): Int {
        val champ = EngineKotlinK2::class.java.getDeclaredField("oracle")
        champ.isAccessible = true
        return (champ.get(decorateur) as OracleFactice).consultations.size
    }

    @Test
    fun `l'oracle indisponible laisse l'étage 1 tranquille et se dit UNE fois`() {
        val (decorateur, moteur, client) = monter(ResultatK2.Indisponible("compilateur absent"))
        val uri = uri()
        moteur.clientRecu!!.publishDiagnostics(diagnosticEtage1(uri))
        repeat(2) {
            decorateur.textDocumentService().didSave(
                DidSaveTextDocumentParams(TextDocumentIdentifier(uri)),
            )
        }
        attendre { client.messages.size == 1 }
        Thread.sleep(200)
        // AUCUNE republication fusionnée : les publications = celle de
        // l'étage 1 (1) — l'indisponibilité ne republic rien.
        assertEquals(1, client.publications.size, "l'étage 1 seul, tranquille")
        assertEquals(1, client.messages.size, "le message d'info arrive UNE fois")
        assertEquals(MessageType.Info, client.messages.first().type)
        assertTrue("compilateur absent" in client.messages.first().message)
    }

    @Test
    fun `didClose vide l'autorité du dernier passage`() {
        val k2 = listOf(DiagnosticK2(4, 5, DiagnosticK2.GraviteK2.ERROR, "type mismatch"))
        val (decorateur, moteur, client) = monter(ResultatK2.Succes(k2))
        val uri = uri()
        moteur.clientRecu!!.publishDiagnostics(diagnosticEtage1(uri))
        decorateur.textDocumentService().didSave(
            DidSaveTextDocumentParams(TextDocumentIdentifier(uri)),
        )
        attendre { client.publications.size >= 2 && client.publications.last().diagnostics.size == 2 }

        // didClose : l'étage 1 publie son vidage, le fusionneur NE RAJOUTE
        // PAS l'autorité périmée du document fermé.
        decorateur.textDocumentService().didClose(
            DidCloseTextDocumentParams(TextDocumentIdentifier(uri)),
        )
        assertEquals(1, moteur.didCloseRecus.size, "didClose traverse")
        moteur.clientRecu!!.publishDiagnostics(PublishDiagnosticsParams(uri, emptyList()))
        assertEquals(0, client.publications.last().diagnostics.size, "le vidage reste vide")
    }

    @Test
    fun `un fichier hors des racines déclarées ne consulte pas`() {
        val (decorateur, _, _) = monter()
        val horsModele = root.resolve("ailleurs.kt")
        Files.writeString(horsModele, "package autre\n")
        decorateur.textDocumentService().didSave(
            DidSaveTextDocumentParams(TextDocumentIdentifier(horsModele.toUri().toString())),
        )
        Thread.sleep(300)
        assertEquals(0, consultationsDu(decorateur), "hors modèle : silence de l'étage 2")
    }

    @Test
    fun `sans modèle l'étage 2 se tait (le serveur l'annonce déjà)`() {
        val src = root.resolve("src")
        Files.createDirectories(src)
        Files.writeString(src.resolve("A.kt"), "package demo\n")
        val moteur = MoteurFactice()
        val oracle = OracleFactice(ResultatK2.Succes(emptyList()))
        val decorateur = EngineKotlinK2(moteur, K2Options(delaiActivationMs = 10), oracle)
        val client = ClientFactice()
        decorateur.connect(client)
        decorateur.onSnapshot(
            WorkspaceSnapshot(null, emptyList(), "sans modèle", degraded = true, generation = 1),
        )
        decorateur.textDocumentService().didSave(
            DidSaveTextDocumentParams(TextDocumentIdentifier(uri(src))),
        )
        Thread.sleep(300)
        assertEquals(0, oracle.consultations.size, "sans modèle : pas de consultation")
        assertEquals(0, client.messages.size, "pas de message en double (le serveur l'a dit)")
    }

    private fun uri(src: Path): String = src.resolve("A.kt").toUri().toString()
}
