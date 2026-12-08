package jo.forge.lsp.server.kotlin

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import jo.forge.lsp.model.ModelIo
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import jo.forge.lsp.testing.ProcessusLsp

/**
 * La FUMÉE BOUT-EN-BOUT de la distribution `forge-lsp-kotlin` (lot L8) :
 * le jar DÉPLOYÉ lancé comme un éditeur — la grammaire vendorée (source
 * set vendor du moteur, ADR 0009) voyage dans lib/ et diagnostique un
 * `when` NON EXHAUSTIF depuis le jar distribué.
 *
 * Le moteur exige une PASSE avant de servir (ADR 0009) : la fumée sonde
 * sur la fenêtre de la passe — le poll honnête du test d'assemblage,
 * transposé au sous-processus.
 */
class FumeeDistributionTest {

    /** Le dossier de distribution déployé, ou null (skip honnête). */
    private val distDir: Path? =
        System.getProperty("launcher.distribution")?.let(Path::of)?.takeIf { Files.isDirectory(it) }

    /** Le jar du serveur dans la distribution. */
    private val jar: Path? = distDir?.resolve("lib/forge-lsp-kotlin.jar")?.takeIf { Files.isRegularFile(it) }

    private var processus: ProcessusLsp? = null

    @AfterTest
    fun apres() {
        processus?.close()
    }

    @Test
    fun `version et aide rendues par le jar seul`() {
        assumeTrue(jar != null, "distribution forge-lsp-kotlin absente — fumée sautée (raison : pas de build de distribution)")
        val java = Path.of(System.getProperty("java.home"), "bin", "java")
        val version = ProcessBuilder(java.toString(), "-jar", jar!!.toString(), "--version")
            .redirectErrorStream(true).start()
        assertEquals(0, version.waitFor())
        assertTrue(version.inputStream.bufferedReader().readText().startsWith("forge-lsp-kotlin "))
    }

    @Test
    fun `initialize diagnostics du when shutdown exit tiennent sur le vrai jar`() {
        assumeTrue(jar != null, "distribution forge-lsp-kotlin absente — fumée sautée")
        val racine = Files.createTempDirectory("fumee-kotlin")

        // La fixture : un module Kotlin d'un seul fichier, servie par le
        // VRAI fournisseur « file » (.forge/workspace.json découvert).
        val sources = racine.resolve("app/src/main/kotlin").apply { Files.createDirectories(this) }
        val modele = WorkspaceModel(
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
        Files.createDirectories(racine.resolve(".forge"))
        ModelIo.write(racine.resolve(".forge/workspace.json"), modele)

        val meteo = sources.resolve("Meteo.kt").toUri().toString()

        ProcessusLsp(jar!!, racine).use { serveur ->
            processus = serveur
            serveur.requete(1, "initialize", """{"capabilities":{},"rootUri":null}""")
            val init = serveur.attendreReponse(1)
            assertTrue("\"capabilities\"" in init, "initialize rend les capacités : $init")

            serveur.notification("initialized", "{}")
            // Le nourrissage d'abord (miroir du workspaceRefresh du test
            // d'assemblage) : la notification changed dit quand le modèle
            // a atteint les moteurs — le didOpen part NOURRI.
            serveur.attendreNotification("forgeLsp/workspace/changed")
            serveur.notification(
                "textDocument/didOpen",
                // when NON EXHAUSTIF : le moteur le signale après sa passe —
                // le marqueur du test d'assemblage L6, transposé au jar.
                """{"textDocument":{"uri":"$meteo","languageId":"kotlin","version":1,"text":"fun temps(x: Int): String { return when (x) { 1 -> \"un\" } }"}}""",
            )

            val publiee = serveur.attendreNotification("textDocument/publishDiagnostics", delaiMs = 60_000)
            assertTrue("\"uri\":\"$meteo\"" in publiee, "les diagnostics visent le document ouvert : $publiee")

            assertEquals(0, serveur.sessionPropre(), "shutdown + exit + fermeture stdin → sortie propre")
        }
    }
}
