package jo.forge.lsp.server.common

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import jo.forge.lsp.core.model.Freshness
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.model.WorkspaceModel

/**
 * L'adaptateur fournisseur → ModelSource (lot L8, §6.4 / ADR 0005) : le
 * chargement suit la découverte, la fraîcheur compare l'empreinte du
 * modèle aux fichiers de build RECALCULÉS, la surveillance relaie la
 * réécriture du fichier — et le mode vide est dégradé HONNÊTE.
 */
class SourceModeleFournisseursTest {

    /** Un répertoire temporaire par test. */
    private val racine: Path = Files.createTempDirectory("source-l8")

    @Test
    fun `le chargement lit le modèle du fournisseur file`() {
        Files.createDirectories(racine.resolve(".forge"))
        Files.writeString(racine.resolve(".forge/workspace.json"), MODELE)

        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { null })
        val charge = source.initialLoad()

        val modele = assertIs<WorkspaceModel>(charge.model)
        assertEquals(1, modele.modules.size)
        assertFalse(charge.degraded, "un modèle valide n'est pas dégradé")
        assertTrue(".forge/workspace.json" in charge.origin)
    }

    @Test
    fun `la racine explicite prime sur la racine annoncée`() {
        // Deux répertoires : l'annoncé ne porte RIEN, l'explicite porte le modèle.
        Files.createDirectories(racine.resolve(".forge"))
        Files.writeString(racine.resolve(".forge/workspace.json"), MODELE)
        val annonce = Files.createTempDirectory("source-l8-vide")

        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { annonce })
        val charge = source.initialLoad()
        assertTrue(charge.model != null, "l'explicite gagne — le modèle est servi malgré un rootUri vide")
    }

    @Test
    fun `la fraîcheur compare l'empreinte du modèle aux fichiers de build recalculés`() {
        Files.createDirectories(racine.resolve(".forge"))
        Files.writeString(racine.resolve(".forge/workspace.json"), MODELE)
        // L'empreinte du modèle est FAUSSE (le fichier de build existe mais
        // l'empreinte annoncée ne correspond à rien) : périmé, annoncé.
        Files.writeString(racine.resolve("settings.gradle.kts"), "rootProject.name = \"x\"\n")

        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { null })
        val modele = assertIs<WorkspaceModel>(source.initialLoad().model)
        val instantane = WorkspaceSnapshot(modele, emptyList(), "test", degraded = false, generation = 1)

        val fraicheur = source.freshness(instantane)
        assertFalse(fraicheur.upToDate, "empreinte fausse : le modèle est PÉRIMÉ, annoncé")
        assertTrue(fraicheur.computedHash != null, "l'empreinte recalculée accompagne l'annonce")
    }

    @Test
    fun `la surveillance relaie la réécriture du modèle`() {
        Files.createDirectories(racine.resolve(".forge"))
        val fichier = racine.resolve(".forge/workspace.json")
        Files.writeString(fichier, MODELE)

        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { null })
        val signal = CountDownLatch(1)
        source.startWatching { signal.countDown() }

        // Réécriture atomique (suppression + renommage, comme un vrai outil).
        val temporaire = racine.resolve(".forge/workspace.json.tmp")
        Files.writeString(temporaire, MODELE)
        Files.move(temporaire, fichier, java.nio.file.StandardCopyOption.REPLACE_EXISTING)

        assertTrue(signal.await(10, TimeUnit.SECONDS), "la réécriture du modèle déclenche le rappel")
        source.stop()
    }

    @Test
    fun `le mode sans modèle est dégradé honnête`() {
        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { null })
        val charge = source.initialLoad()
        assertTrue(charge.model == null, "aucun modèle inventé")
        assertTrue(charge.degraded, "le mode vide est annoncé dégradé")
        assertEquals(Freshness.UNKNOWN, source.freshness(WorkspaceSnapshot(null, emptyList(), "test", true, 1)))
    }

    // --- le modèle annoncé PAR LE CLIENT (initializationOptions, ADR 0012) ---

    @Test
    fun `le modèle client CONTENU prime sur le fichier découvert`() {
        // Le fichier découvert dit :app ; le client annonce :autre en ligne —
        // la voix du client gagne, le fichier reste muet.
        Files.createDirectories(racine.resolve(".forge"))
        Files.writeString(racine.resolve(".forge/workspace.json"), MODELE)

        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { null })
        source.onClientModel(chemin = null, contenu = MODELE_CLIENT)

        val charge = source.initialLoad()
        val modele = assertIs<WorkspaceModel>(charge.model)
        assertEquals(":autre", modele.modules.single().id, "le modèle annoncé en ligne gagne")
        assertFalse(charge.degraded)
        assertTrue("initializationOptions.workspaceModel" in charge.origin)
        assertTrue("(contenu)" in charge.origin)
        // et la fraîcheur n'a pas d'avis : le client possède le cycle de vie
        assertEquals(Freshness.UNKNOWN, source.freshness(WorkspaceSnapshot(modele, emptyList(), "test", false, 1)))
    }

    @Test
    fun `le modèle client CHEMIN lit le fichier désigné - même hors de la racine`() {
        val horsRacine = Files.createTempDirectory("source-l12-hors")
        val fichier = horsRacine.resolve("modele-client.json")
        Files.writeString(fichier, MODELE)

        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { null })
        source.onClientModel(chemin = fichier, contenu = null)

        val charge = source.initialLoad()
        val modele = assertIs<WorkspaceModel>(charge.model)
        assertEquals(":app", modele.modules.single().id, "le fichier désigné par le client est servi")
        assertTrue("chemin" in charge.origin)
    }

    @Test
    fun `un chemin client ABSENT reste dégradé honnête`() {
        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { null })
        source.onClientModel(chemin = racine.resolve("nul-part.json"), contenu = null)
        val charge = source.initialLoad()
        assertTrue(charge.model == null, "aucun modèle inventé")
        assertTrue(charge.degraded, "l'absence est annoncée, jamais fatal")
        assertTrue(charge.problems.isNotEmpty(), "le problème de lecture est rapporté")
    }

    @Test
    fun `une annonce vide rend la parole à la découverte`() {
        Files.createDirectories(racine.resolve(".forge"))
        Files.writeString(racine.resolve(".forge/workspace.json"), MODELE)

        val source = SourceModeleFournisseurs(racineExplicite = racine, racineAnnoncee = { null })
        source.onClientModel(chemin = null, contenu = MODELE_CLIENT)
        source.onClientModel(chemin = null, contenu = null) // l'annonce se retire

        val charge = source.initialLoad()
        val modele = assertIs<WorkspaceModel>(charge.model)
        assertEquals(":app", modele.modules.single().id, "sans annonce, la découverte reprend ses droits")
    }

    private companion object {
        private val MODELE = """
            {
              "schemaVersion": "1.0.0",
              "workspaceRoot": "/tmp/fixture",
              "freshness": {
                "buildFilesHash": "sha256:0000000000000000000000000000000000000000000000000000000000000000"
              },
              "modules": [
                { "id": ":app", "dir": "/tmp/fixture/app", "kind": "java-library" }
              ]
            }
        """.trimIndent()

        /** Le modèle du client : un AUTRE module — la preuve qu'il gagne. */
        private val MODELE_CLIENT = """
            {
              "schemaVersion": "1.0.0",
              "workspaceRoot": "/tmp/fixture-client",
              "modules": [
                { "id": ":autre", "dir": "/tmp/fixture-client/autre", "kind": "java-library" }
              ]
            }
        """.trimIndent()
    }
}
