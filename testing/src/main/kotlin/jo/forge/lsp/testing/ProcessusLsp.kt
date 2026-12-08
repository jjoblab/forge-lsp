package jo.forge.lsp.testing

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Le client LSP SOUS-PROCESSUS (lot L8) : lance le jar DÉPLOYÉ d'un
 * serveur (`java -jar`, transport stdio) exactement comme un éditeur —
 * c'est l'outil des fumées de distribution (FumeeDistributionTest).
 *
 * Ce que la fumée prouve, que les tests en processus ne prouvent pas :
 * le jar démarre SEUL (manifeste Main-Class + Class-Path), le filage
 * JSON-RPC tient sur le VRAI transport, et le processus SORT proprement
 * (shutdown → exit → code 0). Aucune API lsp4j ici : les cadres
 * Content-Length sont écrits et lus à la main, comme un client brut.
 *
 * Les cadres reçus (corps JSON) sont conservés BRUTS : les fumées y
 * cherchent leurs marqueurs (méthode, id, fragments de résultat) sans
 * bibliothèque JSON — l'analyse fine reste le travail des harnais en
 * processus.
 */
public class ProcessusLsp(
    /** Le jar lanceur de la distribution ( Main-Class + Class-Path). */
    jar: Path,
    /** La racine passée par --workspace (ou null : rootUri/CWD du serveur). */
    workspace: Path? = null,
) : AutoCloseable {

    private val processus: Process

    /** Les corps JSON reçus, dans l'ordre d'arrivée. */
    public val cadres: ConcurrentLinkedQueue<String> = ConcurrentLinkedQueue()

    /** Vrai quand le flux du serveur est fermé (fin de session). */
    @Volatile private var fluxFerme: Boolean = false

    private val filLecture: Thread
    private val filErreurs: Thread

    init {
        val commande = mutableListOf(
            File(File(System.getProperty("java.home"), "bin"), "java").absolutePath,
            "-jar", jar.toAbsolutePath().toString(),
        )
        workspace?.let { racine ->
            commande.add("--workspace")
            commande.add(racine.toAbsolutePath().toString())
        }
        processus = ProcessBuilder(commande).start()

        // stderr (bannière, journaux) est DRAINÉ sans être conservé : son
        // seul destinataire est la console du test — sinon le serveur
        // bloquerait sur un tampon plein.
        filErreurs = Thread {
            runCatching { processus.errorStream.bufferedReader().forEachLine { } }
        }.apply { isDaemon = true; start() }

        filLecture = Thread { lire() }.apply { isDaemon = true; start() }
    }

    /** La boucle de lecture : cadres Content-Length → corps JSON bruts. */
    private fun lire() {
        val entree = processus.inputStream
        try {
            while (true) {
                var longueur = -1
                // Les en-têtes : ligne par ligne, jusqu'à la ligne VIDE.
                while (true) {
                    val ligne = lireLigne(entree) ?: return
                    if (ligne.isEmpty()) break
                    if (ligne.startsWith("Content-Length:")) {
                        longueur = ligne.substringAfter(':').trim().toIntOrNull() ?: -1
                    }
                }
                if (longueur <= 0) continue
                // Le corps : EXACTEMENT longueur OCTETS — Content-Length
                // compte en octets, PAS en caractères (leçon de la fumée :
                // un diagnostic « é » multioctet désynchronisait un lecteur
                // en caractères et perdait les cadres suivants).
                val corps = ByteArray(longueur)
                var lus = 0
                while (lus < longueur) {
                    val n = entree.read(corps, lus, longueur - lus)
                    if (n < 0) return
                    lus += n
                }
                cadres.add(String(corps, StandardCharsets.UTF_8))
            }
        } catch (_: Exception) {
            // la fin du processus ferme le flux : rien à signaler
        } finally {
            fluxFerme = true
        }
    }

    /** Une ligne (sans saut) en octets — les en-têtes sont de l'ASCII. */
    private fun lireLigne(entree: java.io.InputStream): String? {
        val tampon = StringBuilder()
        while (true) {
            val octet = entree.read()
            when {
                octet < 0 -> return if (tampon.isEmpty()) null else tampon.toString()
                octet == '\n'.code -> return tampon.toString()
                octet == '\r'.code -> Unit
                else -> tampon.append(octet.toChar())
            }
        }
    }

    /** Envoie une REQUÊTE (avec id) — la réponse s'attend par [attendreReponse]. */
    public fun requete(id: Long, method: String, paramsJson: String) {
        ecrire("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$paramsJson}""")
    }

    /** Envoie une NOTIFICATION (sans id). */
    public fun notification(method: String, paramsJson: String) {
        ecrire("""{"jsonrpc":"2.0","method":"$method","params":$paramsJson}""")
    }

    /** Écrit un corps JSON-RPC cadré Content-Length sur l'entrée du serveur. */
    private fun ecrire(corps: String) {
        val octets = corps.toByteArray(StandardCharsets.UTF_8)
        val sortie = processus.outputStream
        sortie.write("Content-Length: ${octets.size}\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
        sortie.write(octets)
        sortie.flush()
    }

    /**
     * Attend la réponse à la requête [id] (le corps JSON complet, résultat
     * OU erreur) — [AssertionError] à l'échéance, avec le journal des
     * cadres reçus pour le diagnostic.
     */
    public fun attendreReponse(id: Long, delaiMs: Long = 30_000): String {
        val motif = Regex("\"id\":$id[,}]")
        return attendre("réponse à l'id $id", delaiMs) { cadre -> motif.containsMatchIn(cadre) }
    }

    /**
     * Attend la première notification [method] (le corps JSON complet,
     * `"method"` + `"params"`) — [AssertionError] à l'échéance.
     */
    public fun attendreNotification(method: String, delaiMs: Long = 30_000): String =
        attendre("notification $method", delaiMs) { cadre -> cadre.contains("\"method\":\"$method\"") }

    /**
     * Attend la première publication de diagnostics VISANT l'uri (le corps
     * JSON complet) — l'outil des fumées multi-documents, où plusieurs
     * publications circulent en parallèle.
     */
    public fun attendreDiagnostics(uri: String, delaiMs: Long = 60_000): String =
        attendre("diagnostics pour $uri", delaiMs) { cadre ->
            cadre.contains("\"method\":\"textDocument/publishDiagnostics\"") &&
                cadre.contains("\"uri\":\"$uri\"")
        }

    /** Le poll honnête : attend qu'un cadre reçu satisfasse le prédicat. */
    private fun attendre(quoi: String, delaiMs: Long, predicat: (String) -> Boolean): String {
        val echeance = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < echeance) {
            cadres.firstOrNull(predicat)?.let { return it }
            if (!processus.isAlive && fluxFerme) {
                throw AssertionError("le serveur s'est arrêté avant $quoi (code ${processus.exitValue()}) — cadres : ${cadres.toList()}")
            }
            Thread.sleep(25)
        }
        throw AssertionError("aucune $quoi reçue en ${delaiMs}ms — cadres : ${cadres.toList()}")
    }

    /**
     * La fin de session PROPRE, comme un éditeur : requête `shutdown`
     * (réponse attendue), notification `exit`, puis FERMETURE de stdin —
     * le serveur referme la session et sort. Rend le code de sortie.
     */
    public fun sessionPropre(idShutdown: Long = 999, delaiMs: Long = 15_000): Int {
        requete(idShutdown, "shutdown", "null")
        attendreReponse(idShutdown, delaiMs)
        notification("exit", "null")
        processus.outputStream.close()
        return attendreFin(delaiMs)
    }

    /** Attend la fin du processus (code de sortie). */
    public fun attendreFin(delaiMs: Long = 15_000): Int {
        val echeance = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < echeance) {
            if (!processus.isAlive) return processus.exitValue()
            Thread.sleep(25)
        }
        processus.destroyForcibly()
        throw AssertionError("le serveur ne s'est pas arrêté en ${delaiMs}ms")
    }

    /** Le nettoyage du test : arrêt forcé si le processus vit encore. */
    override fun close() {
        runCatching { processus.outputStream.close() }
        if (processus.isAlive) {
            processus.destroy()
            runCatching { processus.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) }
            if (processus.isAlive) processus.destroyForcibly()
        }
    }
}
