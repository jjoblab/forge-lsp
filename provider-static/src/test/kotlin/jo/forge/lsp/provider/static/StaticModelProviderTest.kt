package jo.forge.lsp.provider.static

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import jo.forge.lsp.model.Severity

/**
 * Le fournisseur « fichier à la main » et la détection par conventions
 * (§6.1) : assouplissements signalés, repli conventions sur fichier
 * invalide, mode sans modèle annoncé.
 */
class StaticModelProviderTest {

    private fun racine(): Path = Files.createTempDirectory("forge-lsp-statique")

    @Test
    fun `découvre forge-lsp json à la racine`() {
        val root = racine()
        try {
            assertNull(StaticModelProvider().discover(root), "rien avant écriture")
            Files.writeString(root.resolve(".forge-lsp.json"), """{"schemaVersion":"1.0.0","workspaceRoot":"$root","modules":[]}""")
            val decouverte = StaticModelProvider().discover(root)
            assertNotNull(decouverte)
            assertEquals("static", decouverte.provider)
            assertEquals(".forge-lsp.json", decouverte.file!!.fileName.toString())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `les assouplissements s appliquent et se signalent`() {
        val root = racine()
        try {
            // NI schemaVersion NI kind : les deux assouplissements.
            Files.writeString(
                root.resolve(".forge-lsp.json"),
                """{"workspaceRoot":"$root","modules":[
                    {"id":":app","dir":"$root/app"}]}""",
            )
            val provider = StaticModelProvider()
            val resultat = provider.load(provider.discover(root)!!)
            assertTrue(resultat.result.model != null, "modèle attendu : ${resultat.result.problems}")
            assertEquals("1.0.0", resultat.result.model!!.schemaVersion)
            val notes = resultat.result.problems.filter { it.severity == Severity.NOTE }
            assertTrue(notes.any { it.pointer == "/schemaVersion" }, "note schemaVersion attendue : $notes")
            assertTrue(notes.any { it.pointer == "/modules/0/kind" }, "note kind attendue : $notes")
            assertEquals(jo.forge.lsp.model.ModuleKind.JAVA_LIBRARY, resultat.result.model!!.modules[0].kind)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `un fichier cassé retombe sur les conventions annoncees`() {
        val root = racine()
        try {
            Files.createDirectories(root.resolve("src/main/java"))
            Files.writeString(root.resolve(".forge-lsp.json"), "{ json cassé")
            val provider = StaticModelProvider()
            val resultat = provider.load(provider.discover(root)!!)
            assertTrue(resultat.degraded, "dégradation attendue")
            assertNotNull(resultat.result.model, "conventions attendues par-dessus le fichier cassé")
            assertTrue(resultat.origin.contains("invalide"), "l'origine doit le dire : ${resultat.origin}")
            assertEquals(1, resultat.result.model!!.modules.size)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `les conventions détectent la racine et les sous répertoires`() {
        val racineSeule = racine()
        try {
            Files.createDirectories(racineSeule.resolve("src/main/kotlin"))
            val detection = Conventions.detect(racineSeule)
            assertNotNull(detection)
            assertEquals(listOf(":app"), detection.model.modules.map { it.id })
            assertEquals(jo.forge.lsp.model.ModuleKind.KOTLIN_JVM, detection.model.modules[0].kind)
            assertTrue(detection.model.diagnostics.any { it.message.contains("mode limité") })
        } finally {
            racineSeule.toFile().deleteRecursively()
        }

        val multiModules = racine()
        try {
            Files.createDirectories(multiModules.resolve("core/src/main/java"))
            Files.createDirectories(multiModules.resolve("app/src/main/java"))
            val detection = Conventions.detect(multiModules)
            assertNotNull(detection)
            assertEquals(listOf(":app", ":core"), detection.model.modules.map { it.id }.sorted())
        } finally {
            multiModules.toFile().deleteRecursively()
        }

        val vide = racine()
        try {
            assertNull(Conventions.detect(vide), "rien ne ressemble à du code")
        } finally {
            vide.toFile().deleteRecursively()
        }
    }

    @Test
    fun `les conventions voient le source set test`() {
        val root = racine()
        try {
            Files.createDirectories(root.resolve("src/main/java"))
            Files.createDirectories(root.resolve("src/test/java"))
            val detection = Conventions.detect(root)!!
            val module = detection.model.modules[0]
            assertEquals(listOf("main", "test"), module.sourceSets.map { it.name })
            assertEquals(listOf("main"), module.sourceSets[1].dependsOn)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
