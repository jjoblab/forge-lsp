package jo.forge.lsp.server.xml

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import jo.forge.lsp.model.AndroidInfo
import jo.forge.lsp.model.ModelIo
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import jo.forge.lsp.testing.ProcessusLsp

/**
 * La FUMÉE BOUT-EN-BOUT de la distribution `forge-lsp-xml` (lot L8) : le
 * jar DÉPLOYÉ (celui de `build/distribution/forge-lsp-xml/`, manifeste
 * Main-Class + Class-Path) est lancé comme un VRAI SOUS-PROCESSUS —
 * exactement ce que fait un éditeur.
 *
 * Ce que la fumée prouve, que les tests d'assemblage en processus ne
 * prouvent pas : le jar démarre SEUL, le Class-Path du manifeste résout
 * lsp4j/gson/kotlin-stdlib/server-common, la DÉCOUVERTE des fournisseurs
 * lit `.forge/workspace.json` du `--workspace`, le filage protocole tient
 * (initialize → didOpen → diagnostics publiés → shutdown → exit, code 0).
 *
 * Porte de sortie honnête : sans propriété `launcher.distribution` ou sans
 * jar déployé (exécution IDE sans build), la fumée S'AUTO-SKIP avec
 * raison — `./gradlew :server-xml:test` construit la distribution d'abord.
 */
class FumeeDistributionTest {

    /** Le dossier de distribution déployé, ou null (skip honnête). */
    private val distDir: Path? =
        System.getProperty("launcher.distribution")?.let(Path::of)?.takeIf { Files.isDirectory(it) }

    /** Le jar du serveur dans la distribution. */
    private val jar: Path? = distDir?.resolve("lib/forge-lsp-xml.jar")?.takeIf { Files.isRegularFile(it) }

    private var processus: ProcessusLsp? = null

    @AfterTest
    fun apres() {
        processus?.close()
    }

    @Test
    fun `version et aide rendues par le jar seul`() {
        assumeTrue(jar != null, "distribution forge-lsp-xml absente — fumée sautée (raison : pas de build de distribution)")
        val java = Path.of(System.getProperty("java.home"), "bin", "java")
        val version = ProcessBuilder(java.toString(), "-jar", jar!!.toString(), "--version")
            .redirectErrorStream(true).start()
        assertEquals(0, version.waitFor())
        assertTrue(version.inputStream.bufferedReader().readText().startsWith("forge-lsp-xml "))

        val aide = ProcessBuilder(java.toString(), "-jar", jar.toString(), "--aide")
            .redirectErrorStream(true).start()
        assertEquals(0, aide.waitFor())
        assertTrue("--workspace" in aide.inputStream.bufferedReader().readText())
    }

    @Test
    fun `une option inconnue sort avec le code d usage 2`() {
        assumeTrue(jar != null, "distribution forge-lsp-xml absente — fumée sautée")
        val java = Path.of(System.getProperty("java.home"), "bin", "java")
        val usage = ProcessBuilder(java.toString(), "-jar", jar!!.toString(), "--nourrisage", "/x")
            .redirectErrorStream(true).start()
        assertEquals(2, usage.waitFor(), "une option inconnue est une erreur d'usage")
        assertTrue("option inconnue" in usage.inputStream.bufferedReader().readText())
    }

    @Test
    fun `initialize didOpen diagnostics shutdown exit tiennent sur le vrai jar`() {
        assumeTrue(jar != null, "distribution forge-lsp-xml absente — fumée sautée")
        val racine = Files.createTempDirectory("fumee-xml")

        // La fixture : un module Android avec sa racine res/, servie par le
        // VRAI fournisseur « file » (.forge/workspace.json découvert).
        val res = racine.resolve("app/src/main/res").apply { Files.createDirectories(this) }
        val modele = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = racine.resolve("app").toString(),
                    kind = ModuleKind.ANDROID_APPLICATION,
                    android = AndroidInfo(namespace = "com.exemple.fumee"),
                    sourceSets = listOf(
                        SourceSetEntry(
                            name = "main",
                            resourceRoots = listOf(res.toString()),
                            javaRoots = listOf(racine.resolve("app/src/main/java").toString()),
                        ),
                    ),
                ),
            ),
        )
        Files.createDirectories(racine.resolve(".forge"))
        ModelIo.write(racine.resolve(".forge/workspace.json"), modele)

        val ecran = res.resolve("layout/ecran.xml").toUri().toString()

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
                """{"textDocument":{"uri":"$ecran","languageId":"xml","version":1,"text":"<LinearLayout >"}}""",
            )

            // Un XML MAL FORMÉ (balise jamais fermée) : la publication doit
            // arriver — le moteur parse et diagnostique depuis le jar.
            val publiee = serveur.attendreNotification("textDocument/publishDiagnostics")
            assertTrue("\"uri\":\"$ecran\"" in publiee, "les diagnostics visent le document ouvert : $publiee")

            assertEquals(0, serveur.sessionPropre(), "shutdown + exit + fermeture stdin → sortie propre")
        }
    }
}
