package jo.forge.lsp.core

import java.net.StandardProtocolFamily
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.assertNotNull
import kotlin.io.path.deleteIfExists
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource

/**
 * Le transport TUYAU NOMMÉ (lot L8) : socket de domaine Unix — le serveur
 * crée le chemin, un client s'y connecte COMME UN ÉDITEUR, le filage
 * JSON-RPC complet tient (initialize → réponse capabilities), et la
 * fermeture du handle RETIRE le fichier du système de fichiers (sinon le
 * prochain démarrage échouerait sur « address already in use »).
 *
 * Porte de sortie honnête : AF_UNIX n'est pas servi par la JVM sous
 * Windows — le test s'auto-skippe ailleurs que Linux/macOS.
 */
class TransportTuyauTest {

    /** Le tuyau du test (sous un répertoire temporaire). */
    private var tuyau: Path? = null

    /** Le handle du serveur (fermé par le test). */
    private var handle: LspServerFactory.ServerHandle? = null

    @AfterTest
    fun apres() {
        handle?.close()
        tuyau?.let { runCatching { it.deleteIfExists() } }
    }

    /** La source de modèle vide des tests. */
    private object SourceVide : ModelSource {
        override val description: String = "test"
        override fun initialLoad(): LoadedModel = LoadedModel(null, emptyList(), "test", degraded = true)
        override fun startWatching(onChange: () -> Unit) = Unit
        override fun stop() = Unit
    }

    @Test
    fun `initialize tient sur le tuyau nommé de bout en bout`() {
        assumeTrue(
            !System.getProperty("os.name").lowercase().contains("win"),
            "AF_UNIX n'est pas disponible sous Windows — transport tuyau non servi (dégradation documentée)",
        )
        val chemin = Files.createTempDirectory("forge-lsp-tuyau").resolve("serveur.sock")
        tuyau = chemin
        val construit = LspServerFactory.build(SourceVide)

        // Le serveur écoute le tuyau sur son propre fil (connectPipe bloque
        // jusqu'à la connexion du client).
        val filServeur = Thread {
            handle = runCatching { LspServerFactory.connectPipe(construit, chemin) }.getOrNull()
        }
        filServeur.isDaemon = true
        filServeur.start()

        // Le client (l'éditeur) attend que le chemin EXISTS puis s'y connecte.
        val echeance = System.currentTimeMillis() + 10_000
        while (!Files.exists(chemin) && System.currentTimeMillis() < echeance) Thread.sleep(20)
        assertTrue(Files.exists(chemin), "le serveur crée le chemin du tuyau")

        SocketChannel.open(StandardProtocolFamily.UNIX).use { canal ->
            canal.connect(java.net.UnixDomainSocketAddress.of(chemin.toAbsolutePath()))
            // AF_UNIX n'a pas d'adaptateur Socket (soTimeout impossible) :
            // le client sonde en NON-BLOQUANT avec sa propre échéance.
            canal.configureBlocking(false)

            // Une requête initialize JSON-RPC, cadrée Content-Length (le fil
            // exact d'un éditeur — pas d'API lsp4j côté client).
            val requete = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"," +
                "\"params\":{\"capabilities\":{},\"rootUri\":null}}"
            val cadre = "Content-Length: ${requete.toByteArray(StandardCharsets.UTF_8).size}\r\n\r\n$requete"
            canal.write(ByteBuffer.wrap(cadre.toByteArray(StandardCharsets.UTF_8)))

            // La réponse : elle contient les capacités du serveur.
            val reponse = lireReponse(canal, 10_000)
            assertNotNull(reponse, "une réponse initialize arrive par le tuyau")
            assertTrue("\"capabilities\"" in reponse, "la réponse porte les capacités : $reponse")
        }

        // La session finie (EOF client), le handle se ferme et RETIRE le tuyau.
        filServeur.join(10_000)
        handle?.close()
        handle = null
        val disparu = System.currentTimeMillis() + 5_000
        while (Files.exists(chemin) && System.currentTimeMillis() < disparu) Thread.sleep(20)
        assertTrue(!Files.exists(chemin), "la fermeture du handle retire le fichier du tuyau")
    }

    /** Lit UNE réponse JSON-RPC cadrée Content-Length depuis le canal. */
    private fun lireReponse(canal: SocketChannel, delaiMs: Long): String? {
        val echeance = System.currentTimeMillis() + delaiMs
        val tampon = ByteBuffer.allocate(64 * 1024)
        val recu = StringBuilder()
        while (System.currentTimeMillis() < echeance) {
            val lus = runCatching { canal.read(tampon) }.getOrDefault(0)
            if (lus > 0) {
                tampon.flip()
                recu.append(StandardCharsets.UTF_8.decode(tampon).toString())
                tampon.clear()
            } else {
                Thread.sleep(10) // rien à lire (non-bloquant) : sonder encore
            }
            val texte = recu.toString()
            val separateur = texte.indexOf("\r\n\r\n")
            if (separateur >= 0) {
                val entete = texte.substring(0, separateur)
                val longueur = Regex("Content-Length: (\\d+)").find(entete)?.groupValues?.get(1)?.toIntOrNull()
                if (longueur != null && texte.length >= separateur + 4 + longueur) {
                    return texte.substring(separateur + 4, separateur + 4 + longueur)
                }
            }
        }
        return null
    }
}
