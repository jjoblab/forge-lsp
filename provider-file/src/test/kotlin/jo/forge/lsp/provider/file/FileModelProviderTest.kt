package jo.forge.lsp.provider.file

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import jo.forge.lsp.model.Severity

/**
 * Le fournisseur « fichier de modèle » (§6.3) : découverte, validation
 * complète, fraîcheur par empreinte des fichiers de build, surveillance.
 */
class FileModelProviderTest {

    private fun racine(): Path = Files.createTempDirectory("forge-lsp-fichier")

    private fun ecrireModele(root: Path, json: String) {
        Files.createDirectories(root.resolve(".forge"))
        Files.writeString(root.resolve(".forge/workspace.json"), json)
    }

    @Test
    fun `découvre forge workspace json et charge le modèle validé`() {
        val root = racine()
        try {
            assertNull(FileModelProvider().discover(root))
            ecrireModele(
                root,
                """{"schemaVersion":"1.0.0","workspaceRoot":"$root","modules":[
                    {"id":":app","dir":"$root/app","kind":"kotlin-jvm"}]}""",
            )
            val provider = FileModelProvider()
            val decouverte = provider.discover(root)
            assertNotNull(decouverte)
            val resultat = provider.load(decouverte)
            assertTrue(resultat.result.model != null, "problèmes : ${resultat.result.problems}")
            assertFalse(resultat.degraded)
            assertEquals(listOf(":app"), resultat.result.model!!.modules.map { it.id })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `un modèle invalide est dégradé jamais muet`() {
        val root = racine()
        try {
            ecrireModele(root, """{"schemaVersion":"2.0.0","workspaceRoot":"$root","modules":[]}""")
            val provider = FileModelProvider()
            val resultat = provider.load(provider.discover(root)!!)
            assertTrue(resultat.degraded)
            assertNull(resultat.result.model)
            assertTrue(resultat.result.errors.any { "famille 1" in it.message })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `la fraîcheur compare l empreinte des fichiers de build`() {
        val root = racine()
        try {
            Files.writeString(root.resolve("settings.gradle.kts"), "rootProject.name = \"x\"\n")
            Files.writeString(root.resolve("build.gradle.kts"), "plugins { }\n")
            val provider = FileModelProvider()

            // L'empreinte calculée par le générateur (ici : nous).
            val empreinte = jo.forge.lsp.provider.BuildFilesHash.sha256(root, provider.buildFiles(root))
            assertNotNull(empreinte)
            assertTrue(provider.freshness(root, empreinte) == true, "à jour attendu")

            // Le fichier de build change : le modèle devient périmé.
            Files.writeString(root.resolve("build.gradle.kts"), "plugins { id(\"autre\") }\n")
            assertTrue(provider.freshness(root, empreinte) == false, "périmé attendu")

            // Sans empreinte dans le modèle : fraîcheur inconnue (null).
            assertNull(provider.freshness(root, null))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `les fichiers de build conventionnels ne comptent que s ils existent`() {
        val root = racine()
        try {
            val provider = FileModelProvider()
            assertEquals(0, provider.buildFiles(root).count { Files.exists(it) })
            Files.writeString(root.resolve("gradle.properties"), "kotlin.code.style=official\n")
            assertEquals(1, provider.buildFiles(root).count { Files.exists(it) })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `la surveillance signale une réécriture du modèle`() {
        val root = racine()
        try {
            ecrireModele(root, """{"schemaVersion":"1.0.0","workspaceRoot":"$root","modules":[]}""")
            val provider = FileModelProvider()
            val decouverte = provider.discover(root)!!
            var signal = 0
            val surveillance = provider.watch(decouverte) { signal++ }
            try {
                // Écriture atomique (temp + renommage) : rafale amortie.
                Thread.sleep(300) // le watcher s'installe
                val temp = root.resolve(".forge/.workspace.tmp")
                Files.writeString(temp, """{"schemaVersion":"1.0.0","workspaceRoot":"$root","modules":[]}""")
                Files.move(temp, root.resolve(".forge/workspace.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                val fin = System.currentTimeMillis() + 4000
                while (signal == 0 && System.currentTimeMillis() < fin) Thread.sleep(50)
                assertTrue(signal >= 1, "au moins un signalement attendu")
            } finally {
                surveillance.close()
            }
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
