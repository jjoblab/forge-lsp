package jo.forge.lsp.server.common

import java.util.logging.Level
import java.util.logging.LogManager
import kotlin.system.exitProcess
import jo.forge.lsp.core.ForgeLspServer
import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.core.LspServerFactory
import jo.forge.lsp.core.ServerOptions

/**
 * Le lanceur commun des serveurs forge-lsp (§9, lot L8) : chaque module
 * `server-*` n'apporte que son NOM, ses MOTEURS et un `main()` de trois
 * lignes — tout le reste vit ici, une seule fois :
 *
 * - la ligne de commande (§9 : `--workspace`, `--stdio|--socket|--pipe`,
 *   `--max-heap`, `--low-memory`, `--cache-dir`, `--log-level`, `--no-k2`,
 *   plus `--aide` et `--version`) ;
 * - la découverte des fournisseurs et l'adaptateur [SourceModeleFournisseurs] ;
 * - le branchement du transport (stdio, socket TCP local, tuyau nommé) ;
 * - la REPRISE après crash : les moteurs passés en FABRIQUES, le registre
 *   les recrée à la demande (ADR 0010).
 *
 * Codes de sortie : 0 (fin normale, --aide, --version), 1 (échec
 * d'exécution — transport impossible), 2 (ligne de commande incorrecte).
 * La bannière et les journaux vont sur STDERR — stdout porte le protocole.
 */
public object LanceurServeur {

    /** L'issue de l'analyse de la ligne de commande (pure, testable). */
    public sealed interface Issue {
        /** L'aide a été demandée : l'afficher puis sortir (code 0). */
        public object Aide : Issue

        /** La version a été demandée : l'afficher puis sortir (code 0). */
        public object Version : Issue

        /** Le serveur doit démarrer avec ces options. */
        public data class Demarrage(public val options: ServerOptions) : Issue

        /** La ligne de commande est incorrecte : message + usage, code 2. */
        public data class ErreurUsage(public val message: String) : Issue
    }

    /**
     * Analyse les arguments (PURE — jamais d'effet de bord) : `--aide` prime
     * sur `--version`, tous deux court-circuitent le reste (un script qui
     * interroge le serveur n'a pas à se soucier du solde d'options).
     */
    public fun analyser(args: List<String>): Issue {
        if (args.any { it in AIDE }) return Issue.Aide
        if (args.any { it in VERSION }) return Issue.Version
        val (options, erreur) = ServerOptions.parse(args)
        return when {
            erreur != null -> Issue.ErreurUsage(erreur)
            else -> Issue.Demarrage(options!!)
        }
    }

    /**
     * Le point d'entrée partagé : analyse, démarre, boucle jusqu'à la fin
     * de la session, sort.
     *
     * @param args les arguments du processus.
     * @param nom le nom affiché du serveur (« forge-lsp-java »…).
     * @param moteurs les moteurs du serveur, par langage — des FABRIQUES :
     *   l'instance de démarrage en sort, la reprise après crash en sort
     *   d'autres (ADR 0010).
     */
    public fun lancer(args: Array<String>, nom: String, moteurs: Map<String, () -> LanguageEngine>) {
        lancer(args, nom) { _: ServerOptions -> moteurs }
    }

    /**
     * Le point d'entrée des serveurs dont l'ASSEMBLAGE dépend des options
     * (lot L9 : `--no-k2` fait assembler l'étage 1 Kotlin NU — la
     * fabrique de moteurs reçoit les options ANALYSÉES, elle choisit).
     */
    public fun lancer(
        args: Array<String>,
        nom: String,
        moteursParOptions: (ServerOptions) -> Map<String, () -> LanguageEngine>,
    ) {
        when (val issue = analyser(args.toList())) {
            Issue.Aide -> {
                println(aide(nom))
                exitProcess(0)
            }
            Issue.Version -> {
                println("$nom ${version()}")
                exitProcess(0)
            }
            is Issue.ErreurUsage -> {
                System.err.println("$nom : ${issue.message}")
                System.err.println()
                System.err.println(aide(nom))
                exitProcess(EXIT_USAGE)
            }
            is Issue.Demarrage -> demarrer(issue.options, nom, moteursParOptions(issue.options))
        }
    }

    /** Le démarrage proprement dit : source, moteurs, transport, boucle. */
    private fun demarrer(options: ServerOptions, nom: String, moteurs: Map<String, () -> LanguageEngine>) {
        configurerJournal(options.logLevel)

        // Le home JDK du sous-processus K2 (--java-home, v0.1.5) : la
        // propriété système `forge.lsp.java.home` est LA voix de l'oracle
        // (un serveur CLI lancé sur une machine sans JAVA_HOME y pose son
        // JDK explicite — le miroir de l'hôte embarqué qui la pose avant
        // l'assemblage in-process).
        options.javaHome?.let { maison ->
            System.setProperty(ServerOptions.PROP_JAVA_HOME, maison.toString())
        }

        // La racine de découverte : --workspace PRIME, sinon le rootUri que
        // le client annoncera à initialize (capturé par le serveur) —
        // l'adaptateur résout paresseusement, après initialize.
        var serveur: ForgeLspServer? = null
        val source = SourceModeleFournisseurs(options.workspace) { serveur?.racineAnnoncee }

        val instances = moteurs.values.map { fabrique -> fabrique() }
        val construit = LspServerFactory.build(source, options, engines = instances, engineFactories = moteurs)
        serveur = construit.server

        try {
            val handle = when (options.transport) {
                ServerOptions.Transport.STDIO -> {
                    banniere(nom, "stdio")
                    LspServerFactory.connectStdio(construit, System.`in`, System.out)
                }
                ServerOptions.Transport.SOCKET -> {
                    val (branchement, port) = LspServerFactory.connectSocket(construit, options.socketPort)
                    banniere(nom, "tcp:$port")
                    branchement
                }
                ServerOptions.Transport.PIPE -> {
                    banniere(nom, "tuyau:${options.pipePath}")
                    LspServerFactory.connectPipe(construit, options.pipePath!!)
                }
            }
            handle.use { branchement -> branchement.awaitSession() }
            exitProcess(0)
        } catch (e: Exception) {
            System.err.println("$nom : échec d'exécution (${e.message})")
            exitProcess(EXIT_RUNTIME)
        }
    }

    /** La bannière de démarrage — STDERR uniquement (stdout porte le protocole). */
    private fun banniere(nom: String, transport: String) {
        System.err.println("$nom ${version()} — transport $transport, attente du client")
    }

    /** Le niveau JUL depuis l'option --log-level (stderr, jamais stdout). */
    private fun configurerJournal(niveau: String) {
        val jul = when (niveau) {
            "trace" -> Level.FINEST
            "debug" -> Level.FINE
            "info" -> Level.INFO
            "warning" -> Level.WARNING
            else -> Level.SEVERE
        }
        LogManager.getLogManager().getLogger("").level = jul
    }

    /** La version du pack embarquée au build (jamais codée en dur). */
    private fun version(): String =
        LanceurServeur::class.java.`package`.implementationVersion ?: "développement"

    /** Le texte d'aide (les options §9, identiques pour tous les serveurs). */
    private fun aide(nom: String): String {
        // Le nom complet du serveur varie (forge-lsp-java, forge-lsp…) :
        // les colonnes s'alignent sur son padding, pas sur une largeur fixe.
        val b = nom.padEnd(15)
        return """
$nom — serveur de langage forge-lsp (protocole LSP 3.17)

USAGE
  $b [options]          serveur sur stdio (transport par défaut)
  $b --socket 4444      serveur sur TCP localhost:4444 (un client)
  $b --pipe <chemin>    serveur sur un tuyau nommé (socket de domaine
                        Unix — Linux/macOS)

OPTIONS
  --workspace <rép>    racine de l'espace de travail (défaut : le rootUri
                       annoncé par le client à initialize)
  --stdio              transport stdio (défaut ; explicite pour scripts)
  --socket <N>         transport TCP sur localhost (0 = port libre)
  --pipe <chemin>      transport tuyau nommé (socket de domaine Unix)
  --max-heap <Mo>      plafond de tas visé pour le budget mémoire
  --low-memory         mode basse mémoire (appareil : ordonnanceur réduit)
  --cache-dir <rép>    répertoire de cache (index persistants)
  --log-level <niveau> trace|debug|info|warning|error (défaut : info)
  --no-k2              désactive l'étage 2 Kotlin (le compilateur K2
                       consulté à la sauvegarde — lot L9)
  --java-home <rép>    home JDK du sous-processus K2 (bin/java explicite —
                       un hôte sans JAVA_HOME y pose son JDK)
  --version, -V        afficher la version puis sortir
  --aide, --help, -h   cette aide

LE MODÈLE D'ESPACE DE TRAVAIL
  Le serveur découvre le modèle dans l'ordre : .forge/workspace.json
  (écrit par Forge ou le script d'initialisation Gradle), .forge-lsp.json
  (écrit à la main), puis les conventions (racines standard, mode limité
  annoncé). Sans modèle, le serveur continue en mode dégradé honnête.

EXEMPLES
  java -jar $nom.jar
  java -jar $nom.jar --workspace ~/projets/monapp
  java -jar $nom.jar --socket 2089 --log-level debug
""".trim()
    }

    private val AIDE = setOf("--aide", "--help", "-h")
    private val VERSION = setOf("--version", "-V")

    /** Code de sortie d'une ligne de commande incorrecte (usage). */
    private const val EXIT_USAGE: Int = 2

    /** Code de sortie d'un échec d'exécution (transport, journal…). */
    private const val EXIT_RUNTIME: Int = 1
}
