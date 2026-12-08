package jo.forge.lsp.server.kotlin

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import jo.forge.lsp.core.ServerOptions
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.engine.kotlin.adapter.EngineKotlin
import jo.forge.lsp.engine.kotlin.k2.adapter.EngineKotlinK2
import jo.forge.lsp.engine.kotlin.k2.K2Options
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import jo.forge.lsp.testing.LspTestHarness
import jo.forge.lsp.testing.ScriptedModelSource

/**
 * Les tests d'ASSEMBLAGE de l'ÉTAGE 2 (lot L9, ADR 0011) : le serveur
 * Kotlin réel — EngineKotlin ENVELOPPÉ par EngineKotlinK2 — au vrai
 * filage JSON-RPC du harnais. La sauvegarde consulte le compilateur
 * VÉRITABLE en sous-processus (le jar runtimeOnly du classpath de test)
 * et l'union dédupliquée est REPUBLIÉE : la preuve de bout en bout que
 * « l'étage 2 fait autorité » traverse le protocole.
 *
 * `--no-k2` est éprouvé au niveau de l'assemblage (composerMoteurs) :
 * l'étage 1 nu, jamais le décorateur.
 */
class AssemblageKotlinK2Test {

    private lateinit var harnais: LspTestHarness

    @AfterTest
    fun apres() {
        if (::harnais.isInitialized) harnais.close()
    }

    /** La fixture : un module Kotlin d'un fichier, FAUX pour le compilateur. */
    private class FixtureEtage2 {
        val racine: Path = Files.createTempDirectory("assemblage-k2")
        val sources: Path = racine.resolve("app/src/main/kotlin")
        val texte = "package demo\n\nval taille: Int = \"grand\"\n"

        init {
            Files.createDirectories(sources)
            // Le fichier est AU DISK (la sauvegarde compile le fichier
            // écrit — le contrat de l'oracle, miroir du germe ModeProfondK2).
            Files.writeString(sources.resolve("Mesure.kt"), texte)
        }

        val uri: String = sources.resolve("Mesure.kt").toUri().toString()

        fun modele(): WorkspaceModel = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = racine.resolve("app").toString(),
                    kind = ModuleKind.KOTLIN_JVM,
                    sourceSets = listOf(
                        SourceSetEntry(name = "main", kotlinRoots = listOf(sources.toString())),
                    ),
                ),
            ),
        )
    }

    /** Attend qu'un prédicat passe (poll honnête, jamais de sleep aveugle). */
    private fun attendre(delaiMs: Long = 60_000, predicat: () -> Boolean) {
        val echeance = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < echeance) {
            if (predicat()) return
            Thread.sleep(50)
        }
    }

    @Test
    fun `la sauvegarde consulte le compilateur et republie l'union au vrai protocole`() {
        val fixture = FixtureEtage2()
        val decorateur = EngineKotlinK2(
            EngineKotlin(),
            K2Options(delaiActivationMs = 10, delaiExpirationSecondes = 120),
        )
        val source = ScriptedModelSource(LoadedModel(fixture.modele(), emptyList(), "test", degraded = false))
        harnais = LspTestHarness(source, engines = listOf(decorateur))
        harnais.initialize()
        harnais.proxy.workspaceRefresh().get(30, TimeUnit.SECONDS)

        // didOpen : l'étage 1 publie ses diagnostics sûrs.
        harnais.proxy.textDocumentService.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem(fixture.uri, "kotlin", 1, fixture.texte)),
        )
        attendre { harnais.client.diagnostics.any { it.uri == fixture.uri } }

        // didSave : l'oracle part en SOUS-PROCESSUS (le compilateur
        // VÉRITABLE du classpath de test — démarrage ~5 s).
        harnais.proxy.textDocumentService.didSave(
            DidSaveTextDocumentParams(TextDocumentIdentifier(fixture.uri)),
        )
        attendre { decorateur.diagnosticsOracleDe(fixture.uri).isNotEmpty() }

        // L'union republiée PORTE le verdict du compilateur (la faute de
        // type que l'étage 1 ne prétend pas savoir voir).
        attendre {
            harnais.client.diagnostics.any { publication ->
                publication.uri == fixture.uri &&
                    publication.diagnostics.orEmpty().any {
                        it.message.contains("type mismatch", ignoreCase = true) ||
                            it.message.contains("inferred type is String", ignoreCase = true)
                    }
            }
        }
        // La PROVENANCE étage 2 est étiquetée dans l'union (ADR 0011).
        attendre {
            harnais.client.diagnostics.any { publication ->
                publication.uri == fixture.uri &&
                    publication.diagnostics.orEmpty().any { it.source == EngineKotlinK2.PROVENANCE }
            }
        }
    }

    @Test
    fun `composerMoteurs assemble l'étage 2 par défaut, l'étage 1 nu sur --no-k2`() {
        val sansDrapeau = composerMoteurs(ServerOptions())
        val instance = sansDrapeau.values.single().invoke()
        assertTrue(
            instance is EngineKotlinK2,
            "défaut : l'étage 2 enveloppe l'étage 1 (${instance.javaClass.simpleName})",
        )

        val avecDrapeau = composerMoteurs(ServerOptions(noK2 = true))
        val instanceNue = avecDrapeau.values.single().invoke()
        assertTrue(
            instanceNue is EngineKotlin,
            "--no-k2 : l'étage 1 NU (${instanceNue.javaClass.simpleName})",
        )
        assertEquals("kotlin", instanceNue.languageId)
    }

    @Test
    fun `le budget de l'étage 2 dérive des options du serveur`() {
        val defaut = K2Options.depuisServeur(maxHeapMb = -1, lowMemory = false)
        assertEquals(512, defaut.budgetMemoireMo, "défaut : la moitié du tas par défaut")
        val borne = K2Options.depuisServeur(maxHeapMb = 1024, lowMemory = false)
        assertEquals(512, borne.budgetMemoireMo, "1024 demandés → 512 pour le fils")
        val petit = K2Options.depuisServeur(maxHeapMb = 400, lowMemory = false)
        assertEquals(256, petit.budgetMemoireMo, "plancher 256 Mo (le compilateur ne tient pas sous)")
        val basse = K2Options.depuisServeur(maxHeapMb = -1, lowMemory = true)
        assertEquals(256, basse.budgetMemoireMo, "basse mémoire : 256 Mo")
    }
}
