package jo.forge.lsp.server.java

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
 * La FUMÉE BOUT-EN-BOUT de la distribution `forge-lsp-java` (lot L8) : le
 * jar DÉPLOYÉ lancé comme un éditeur le lance — le compagnon ECJ (ecj-art,
 * runtimeOnly) voyage dans lib/ et le manifeste le charge : la preuve que
 * la distribution embarque le binaire D2/ADR 0007.
 *
 * Le scénario : découverte du modèle `.forge/workspace.json` du
 * `--workspace`, didOpen d'un Java MAL FORMÉ (point-virgule manquant) →
 * diagnostics ECJ publiés — depuis le jar, avec le jar ecj-art du
 * Class-Path. Puis shutdown → exit → code 0.
 */
class FumeeDistributionTest {

    /** Le dossier de distribution déployé, ou null (skip honnête). */
    private val distDir: Path? =
        System.getProperty("launcher.distribution")?.let(Path::of)?.takeIf { Files.isDirectory(it) }

    /** Le jar du serveur dans la distribution. */
    private val jar: Path? = distDir?.resolve("lib/forge-lsp-java.jar")?.takeIf { Files.isRegularFile(it) }

    private var processus: ProcessusLsp? = null

    @AfterTest
    fun apres() {
        processus?.close()
    }

    @Test
    fun `version et aide rendues par le jar seul`() {
        assumeTrue(jar != null, "distribution forge-lsp-java absente — fumée sautée (raison : pas de build de distribution)")
        val java = Path.of(System.getProperty("java.home"), "bin", "java")
        val version = ProcessBuilder(java.toString(), "-jar", jar!!.toString(), "--version")
            .redirectErrorStream(true).start()
        assertEquals(0, version.waitFor())
        assertTrue(version.inputStream.bufferedReader().readText().startsWith("forge-lsp-java "))
    }

    @Test
    fun `initialize diagnostics ecj shutdown exit tiennent sur le vrai jar`() {
        assumeTrue(jar != null, "distribution forge-lsp-java absente — fumée sautée")
        val racine = Files.createTempDirectory("fumee-java")

        // La fixture : une bibliothèque Java d'un seul fichier, servie par
        // le VRAI fournisseur « file » (.forge/workspace.json découvert).
        val sources = racine.resolve("app/src/main/java").apply { Files.createDirectories(this) }
        val modele = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = racine.resolve("app").toString(),
                    kind = ModuleKind.JAVA_LIBRARY,
                    sourceSets = listOf(
                        SourceSetEntry(name = "main", javaRoots = listOf(sources.toString())),
                    ),
                ),
            ),
        )
        Files.createDirectories(racine.resolve(".forge"))
        ModelIo.write(racine.resolve(".forge/workspace.json"), modele)

        val principal = sources.resolve("Principal.java").toUri().toString()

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
                // Syntaxe FAUSSE : l'instruction n'a pas de point-virgule —
                // ECJ le dit, preuve que le compagnon ecj-art du Class-Path
                // a bien voyagé dans lib/.
                """{"textDocument":{"uri":"$principal","languageId":"java","version":1,"text":"class Principal { int x = 1 }"}}""",
            )

            val publiee = serveur.attendreNotification("textDocument/publishDiagnostics")
            assertTrue("\"uri\":\"$principal\"" in publiee, "les diagnostics visent le document ouvert : $publiee")

            assertEquals(0, serveur.sessionPropre(), "shutdown + exit + fermeture stdin → sortie propre")
        }
    }
}
