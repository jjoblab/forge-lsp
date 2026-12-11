package jo.forge.lsp.server.common

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import jo.forge.lsp.core.ServerOptions

/**
 * La ligne de commande du lanceur (lot L8, §9) : `--aide` et `--version`
 * court-circuitent tout, une option inconnue ou contradictoire est une
 * erreur d'usage (code 2) — jamais une interprétation hasardeuse.
 */
class LanceurCliTest {

    @Test
    fun `aide prime sur tout le reste`() {
        val issue = LanceurServeur.analyser(listOf("--socket", "4444", "--aide"))
        assertIs<LanceurServeur.Issue.Aide>(issue)
    }

    @Test
    fun `version court-circuite les options`() {
        val issue = LanceurServeur.analyser(listOf("--version", "--workspace", "/x"))
        assertIs<LanceurServeur.Issue.Version>(issue)
    }

    @Test
    fun `aucune option donne le démarrage stdio par défaut`() {
        val issue = LanceurServeur.analyser(emptyList())
        val demarrage = assertIs<LanceurServeur.Issue.Demarrage>(issue)
        assertTrue(demarrage.options.transport == ServerOptions.Transport.STDIO)
        assertTrue(demarrage.options.workspace == null)
    }

    @Test
    fun `le tuyau nommé se choisit et se rapporte`() {
        val issue = LanceurServeur.analyser(listOf("--pipe", "/tmp/forge.sock"))
        val demarrage = assertIs<LanceurServeur.Issue.Demarrage>(issue)
        assertTrue(demarrage.options.transport == ServerOptions.Transport.PIPE)
        assertTrue(demarrage.options.pipePath == Path.of("/tmp/forge.sock"))
    }

    @Test
    fun `les transports contradictoires sont refusés`() {
        val issue = LanceurServeur.analyser(listOf("--pipe", "/tmp/x.sock", "--socket", "4444"))
        val erreur = assertIs<LanceurServeur.Issue.ErreurUsage>(issue)
        assertTrue("transports contradictoires" in erreur.message)
    }

    @Test
    fun `une option inconnue est une erreur d'usage`() {
        val issue = LanceurServeur.analyser(listOf("--nourrisage", "/x"))
        assertIs<LanceurServeur.Issue.ErreurUsage>(issue)
    }

    @Test
    fun `le workspace et le port passent au démarrage`() {
        val issue = LanceurServeur.analyser(
            listOf("--workspace", "/projets/monapp", "--socket", "2089", "--log-level", "debug")
        )
        val demarrage = assertIs<LanceurServeur.Issue.Demarrage>(issue)
        assertTrue(demarrage.options.workspace == Path.of("/projets/monapp"))
        assertTrue(demarrage.options.transport == ServerOptions.Transport.SOCKET)
        assertTrue(demarrage.options.socketPort == 2089)
        assertTrue(demarrage.options.logLevel == "debug")
    }

    /** v0.1.5 : le home JDK du sous-processus K2 se choisit (l'hôte sans JAVA_HOME). */
    @Test
    fun `le home jdk du sous-processus se choisit`() {
        val issue = LanceurServeur.analyser(listOf("--java-home", "/data/data/app/files/usr/lib/jvm/java-17-openjdk"))
        val demarrage = assertIs<LanceurServeur.Issue.Demarrage>(issue)
        assertTrue(
            demarrage.options.javaHome == Path.of("/data/data/app/files/usr/lib/jvm/java-17-openjdk"),
        )
        assertTrue(demarrage.options.noK2.not(), "sans --no-k2 l'étage 2 reste assemblé")
    }

    @Test
    fun `le home jdk sans valeur est une erreur d'usage`() {
        val issue = LanceurServeur.analyser(listOf("--java-home"))
        val erreur = assertIs<LanceurServeur.Issue.ErreurUsage>(issue)
        assertTrue("--java-home exige un répertoire JDK" in erreur.message)
    }
}
