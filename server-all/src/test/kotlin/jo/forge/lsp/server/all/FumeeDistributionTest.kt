package jo.forge.lsp.server.all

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
 * La FUMÉE BOUT-EN-BOUT de la distribution TROIS LANGAGES `forge-lsp`
 * (lot L8) : le jar DÉPLOYÉ sert Java ET XML dans le MÊME processus — la
 * preuve que le routage par langage (ADR 0007) tient dans la distribution
 * complète, moteurs et fabriques de reprise assemblés (ADR 0010).
 */
class FumeeDistributionTest {

    /** Le dossier de distribution déployé, ou null (skip honnête). */
    private val distDir: Path? =
        System.getProperty("launcher.distribution")?.let(Path::of)?.takeIf { Files.isDirectory(it) }

    /** Le jar du serveur dans la distribution. */
    private val jar: Path? = distDir?.resolve("lib/forge-lsp.jar")?.takeIf { Files.isRegularFile(it) }

    private var processus: ProcessusLsp? = null

    @AfterTest
    fun apres() {
        processus?.close()
    }

    @Test
    fun `java et xml servis par le meme processus distribue`() {
        assumeTrue(jar != null, "distribution forge-lsp absente — fumée sautée (raison : pas de build de distribution)")
        val racine = Files.createTempDirectory("fumee-tous")

        // La fixture : un module Android — du Java ET des ressources XML,
        // les deux racines dans le MÊME modèle découvert par le fournisseur.
        val java = racine.resolve("app/src/main/java").apply { Files.createDirectories(this) }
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
                            javaRoots = listOf(java.toString()),
                            resourceRoots = listOf(res.toString()),
                        ),
                    ),
                ),
            ),
        )
        Files.createDirectories(racine.resolve(".forge"))
        ModelIo.write(racine.resolve(".forge/workspace.json"), modele)

        val principal = java.resolve("Principal.java").toUri().toString()
        val ecran = res.resolve("layout/ecran.xml").toUri().toString()

        ProcessusLsp(jar!!, racine).use { serveur ->
            processus = serveur
            serveur.requete(1, "initialize", """{"capabilities":{},"rootUri":null}""")
            val init = serveur.attendreReponse(1)
            assertTrue("\"capabilities\"" in init, "initialize rend les capacités : $init")

            serveur.notification("initialized", "{}")
            // Le nourrissage d'abord (miroir du workspaceRefresh du test
            // d'assemblage) : la notification changed dit quand le modèle
            // a atteint les moteurs — les didOpen partent NOURRIS.
            serveur.attendreNotification("forgeLsp/workspace/changed")

            // Les DEUX langages dans la même session : Java mal formé
            // (point-virgule manquant, ECJ) et XML mal formé (balise
            // jamais fermée) — chacun routé vers SON moteur.
            serveur.notification(
                "textDocument/didOpen",
                """{"textDocument":{"uri":"$principal","languageId":"java","version":1,"text":"class Principal { int x = 1 }"}}""",
            )
            serveur.notification(
                "textDocument/didOpen",
                """{"textDocument":{"uri":"$ecran","languageId":"xml","version":1,"text":"<LinearLayout >"}}""",
            )

            // Chaque publication VISANT son uri — dans le multi-langages,
            // les diagnostics circulent en parallèle : attendre par URI.
            val publieeJava = serveur.attendreDiagnostics(principal)
            val publieeXml = serveur.attendreDiagnostics(ecran)
            assertTrue("\"code\":\"java\"" in publieeJava || "\"severity\"" in publieeJava,
                "le document Java est diagnostiqué (ECJ) : $publieeJava")
            assertTrue("xml.tagNonFermee" in publieeXml, "le document XML est diagnostiqué : $publieeXml")

            assertEquals(0, serveur.sessionPropre(), "shutdown + exit + fermeture stdin → sortie propre")
        }
    }
}
