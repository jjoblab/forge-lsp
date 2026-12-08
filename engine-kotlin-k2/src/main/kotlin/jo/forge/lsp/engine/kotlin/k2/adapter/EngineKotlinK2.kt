// engine-kotlin-k2 — forge-lsp (lot L9, ADR 0011).
//
// LE DÉCORATEUR D'ÉTAGE 2 : [LanguageEngine] qui ENVELOPPE le moteur
// Kotlin étage 1 (constructeur — AUCUNE dépendance de code vers
// engine-kotlin : l'étage 2 s'assemble AU-DESSUS du SPI, la table ADR
// 0001 reste stricte) et y AJOUTE les diagnostics FAISANT AUTORITÉ du
// compilateur K2, consulté en SOUS-PROCESSUS À LA SAUVEGARDE.
//
// Les trois contrats de la mission §7.4 :
//   - JAMAIS sur le chemin de frappe : la consultation part de didSave
//     (l'acte explicite de l'utilisateur), coalescée par un délai ;
//   - DÉSACTIVABLE : `--no-k2` fait assembler l'étage 1 NU (le serveur
//     ne construit jamais ce décorateur) ;
//   - BUDGET RESPECTÉ : le compilateur vit dans un FILS au tas borné,
//     interrompu proprement (sauvegarde suivante, arrêt, délai).
//
// La FUSION des publications : l'étage 1 publie ses diagnostics sûrs
// (tampon vivant) ; le décorateur les RETIENT (proxy du client), y
// AJOUTE ceux de l'oracle (quand il en rend) et republie l'UNION
// dédupliquée — la provenance voyage dans le champ `source`
// (« forge-lsp-k2 » : jamais une réponse de l'étage 2 ne se fait passer
// pour une réponse de l'étage 1). Un oracle INDISPONIBLE laisse la
// publication de l'étage 1 TRANQUILLE et se dit UNE FOIS (message info).
package jo.forge.lsp.engine.kotlin.k2.adapter

import jo.forge.lsp.engine.kotlin.k2.DiagnosticK2
import jo.forge.lsp.engine.kotlin.k2.K2Options
import jo.forge.lsp.engine.kotlin.k2.OracleK2
import jo.forge.lsp.engine.kotlin.k2.ResultatK2

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.logging.Logger
import jo.forge.lsp.core.ForgeLspClient
import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.model.DependencyKind
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.MessageType
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService

/**
 * L'étage 2 Kotlin assemblé au-dessus de l'étage 1 (lot L9, ADR 0011) :
 * délègue TOUT le SPI au moteur enveloppé et ajoute, à la sauvegarde de
 * chaque document Kotlin, la consultation de l'[OracleK2] — le
 * compilateur VÉRITABLE en sous-processus, nourri du modèle (classpath,
 * version de langage, plugins, racines des modules frères).
 *
 * @param etage1 le moteur Kotlin étage 1 (n'importe quelle implémentation
 *        du SPI « kotlin » — engine-kotlin à l'assemblage, moteur factice
 *        dans les tests) ;
 * @param options le budget, le délai d'activation et le délai d'expiration ;
 * @param oracle l'oracle (injectable — le vrai en production).
 */
public class EngineKotlinK2 public constructor(
    private val etage1: LanguageEngine,
    private val options: K2Options = K2Options(),
    private val oracle: OracleK2 = OracleK2(),
) : LanguageEngine {

    /** Le journal de l'étage 2 (stderr par la convention du dépôt). */
    private val journal: Logger = Logger.getLogger("forge-lsp-k2")

    /** Le client RÉEL (celui du lanceur — les publications fusionnées y vont). */
    @Volatile private var clientReel: LanguageClient? = null

    /** Le client FUSIONNEUR passé à l'étage 1 (retient ses publications). */
    @Volatile private var clientFusionneur: LanguageClient? = null

    /** Les derniers diagnostics de l'ÉTAGE 1 par URI (le tampon vivant). */
    private val diagnosticsEtage1 = ConcurrentHashMap<String, List<Diagnostic>>()

    /** Les derniers diagnostics de l'ORACLE par URI (l'autorité). */
    private val diagnosticsK2 = ConcurrentHashMap<String, List<Diagnostic>>()

    /** Le fil unique des consultations (UN sous-processus à la fois : budget). */
    private val executeur = java.util.concurrent.ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "forge-lsp-k2").apply { isDaemon = true }
    }

    /** La consultation en cours par URI (annulée par la sauvegarde suivante). */
    private val consultations = ConcurrentHashMap<String, Future<*>>()

    /** L'instantané courant du modèle (classpath, versions, racines). */
    @Volatile private var instantane: WorkspaceSnapshot? = null

    /** L'indisponibilité a-t-elle déjà été ANNONCÉE ? (une fois par session). */
    @Volatile private var indisponibiliteAnnoncee = false

    /** Le classpath incomplet a-t-il déjà été ANNONCÉ ? (une fois par session). */
    @Volatile private var incompletAnnonce = false

    override val languageId: String get() = etage1.languageId

    override fun textDocumentService(): TextDocumentService {
        val interne = etage1.textDocumentService()
            ?: return proxyMuet() // étage 1 sans documents : le décorateur veille quand même
        return java.lang.reflect.Proxy.newProxyInstance(
            EngineKotlinK2::class.java.classLoader,
            arrayOf(TextDocumentService::class.java),
        ) { _, methode, args ->
            val nom = methode.name
            if (nom == "didSave" && args != null && args.size == 1 && args[0] is DidSaveTextDocumentParams) {
                val params = args[0] as DidSaveTextDocumentParams
                methode.invoke(interne, *args)
                declencherOracle(params.textDocument.uri)
                null
            } else if (nom == "didClose" && args != null && args.size == 1 && args[0] is DidCloseTextDocumentParams) {
                val params = args[0] as DidCloseTextDocumentParams
                methode.invoke(interne, *args)
                // Document fermé : l'autorité du dernier passage n'a plus
                // d'objet — la publication vide de l'étage 1 doit rester vide.
                diagnosticsK2.remove(params.textDocument.uri)
                null
            } else {
                methode.invoke(interne, *(args ?: arrayOfNulls<Any>(0)))
            }
        } as TextDocumentService
    }

    /** Un service muet quand l'étage 1 n'en a pas (routage : null interdit). */
    private fun proxyMuet(): TextDocumentService =
        java.lang.reflect.Proxy.newProxyInstance(
            EngineKotlinK2::class.java.classLoader,
            arrayOf(TextDocumentService::class.java),
        ) { _, _, _ -> null } as TextDocumentService

    override fun workspaceService(): WorkspaceService? = etage1.workspaceService()

    override fun onSnapshot(snapshot: WorkspaceSnapshot) {
        instantane = snapshot
        etage1.onSnapshot(snapshot)
    }

    override fun contributeCapabilities(): org.eclipse.lsp4j.ServerCapabilities = etage1.contributeCapabilities()

    override fun onClientCapabilities(capabilities: org.eclipse.lsp4j.ClientCapabilities): Unit =
        etage1.onClientCapabilities(capabilities)

    override fun connect(client: LanguageClient) {
        clientReel = client
        if (clientFusionneur == null) clientFusionneur = proxyClient(client)
        etage1.connect(clientFusionneur!!)
    }

    override fun shutdown() {
        consultations.values.forEach { it.cancel(true) }
        consultations.clear()
        executeur.shutdownNow()
        etage1.shutdown()
    }

    // ------------------------------------------------------------------ //
    // La consultation de l'oracle, nourrie du modèle
    // ------------------------------------------------------------------ //

    /**
     * La consultation après la sauvegarde : coalescée par le délai
     * d'activation (une par salve), annulée par la suivante, menée sur le
     * FIL dédié (jamais le fil du protocole). Sans modèle, sans module
     * porteur ou document hors des racines déclarées : silence de
     * l'étage 2 (l'étage 1 a déjà publié — le modèle absent est annoncé
     * par le serveur lui-même, ADR 0005).
     */
    private fun declencherOracle(uri: String) {
        val snapshot = instantane ?: return
        val modele = snapshot.model ?: return
        val fichier = cheminDe(uri) ?: return
        if (!Files.isRegularFile(fichier)) return
        val module = modulePorteur(modele, fichier) ?: return
        val impliques = modulesImpliques(modele, module)
        val classpath = classpathDe(impliques)
        val racines = racinesDe(impliques)
        val langage = module.language?.kotlin
        consultations.remove(uri)?.cancel(true)
        consultations[uri] = executeur.schedule(
            {
                try {
                    consultations.remove(uri)
                    val resultat = oracle.diagnostiquer(
                        fichier = fichier,
                        racinesSources = racines,
                        classpath = classpath,
                        languageVersion = langage?.languageVersion?.takeIf { VERSION_LANGAGE.matches(it) },
                        jvmTarget = langage?.jvmTarget,
                        pluginsJars = pluginsDe(impliques),
                        options = options,
                    )
                    when (resultat) {
                        is ResultatK2.Succes -> {
                            // LA GARDE DU CLASSPATH VIDE (mission §2 : « jamais
                            // de résultat faux ») : un module sans jars résolus
                            // verrait TOUTES ses importations externes « non
                            // résolues » par le compilateur — des erreurs qui ne
                            // sont pas celles du projet, seulement celles d'un
                            // modèle PARTIEL. Sur un classpath NU (stdlib seule),
                            // les « unresolved reference » sont TUÉS (annoncé une
                            // fois) ; les AUTRES diagnostics (syntaxe, types des
                            // symboles résolus) restent — l'autorité honnête.
                            val classpathNu = classpath.none {
                                it.toAbsolutePath().normalize() != ancreStdlib()?.toAbsolutePath()?.normalize()
                            }
                            val publiables = if (classpathNu) {
                                resultat.diagnostics.filterNot {
                                    it.message.startsWith("unresolved reference")
                                }.also {
                                    if (it.size != resultat.diagnostics.size && !incompletAnnonce) {
                                        incompletAnnonce = true
                                        clientReel?.showMessage(
                                            org.eclipse.lsp4j.MessageParams(
                                                MessageType.Info,
                                                "Classpath non résolu (modèle partiel) : " +
                                                    "l'étage 2 ignore les références non résolues " +
                                                    "jusqu'à la prochaine résolution.",
                                            ),
                                        )
                                    }
                                }
                            } else resultat.diagnostics
                            diagnosticsK2[uri] = publiables.map { versLsp(it) }
                            republier(uri)
                        }
                        is ResultatK2.Indisponible -> annoncerIndisponible(resultat.raison)
                    }
                } catch (e: Throwable) {
                    // Une panne de l'étage 2 n'est JAMAIS une panne du
                    // serveur : l'étage 1 a déjà parlé, on le dit une fois.
                    annoncerIndisponible("panne inattendue : ${e.message ?: e.javaClass.simpleName}")
                }
            },
            options.delaiActivationMs,
            TimeUnit.MILLISECONDS,
        )
    }

    /** Le motif d'une version de langage du modèle (X.Y — champ du schéma). */
    private val VERSION_LANGAGE = Regex("^[0-9]+\\.[0-9]+$")

    /** Le chemin d'un URI file:// (null : tout autre schéma). */
    private fun cheminDe(uri: String): Path? = try {
        val adresse = URI.create(uri)
        if (adresse.scheme == "file") Path.of(adresse) else null
    } catch (_: Throwable) {
        null
    }

    /** Le module dont une RACINE DÉCLARÉE porte le fichier (null : hors modèle). */
    private fun modulePorteur(modele: WorkspaceModel, fichier: Path): WorkspaceModule? {
        val chemin = fichier.toAbsolutePath().normalize()
        return modele.modules.firstOrNull { module ->
            module.sourceSets.any { ensemble ->
                ensemble.javaRoots.any { sous(chemin, it) } ||
                    ensemble.kotlinRoots.any { sous(chemin, it) } ||
                    ensemble.generatedRoots.any { sous(chemin, it.path) }
            }
        }
    }

    /** chemin est-il sous racine (les deux normalisés) ? */
    private fun sous(chemin: Path, racine: String): Boolean = try {
        val racineNormee = Path.of(racine).toAbsolutePath().normalize()
        chemin.startsWith(racineNormee)
    } catch (_: Throwable) {
        false
    }

    /**
     * Les modules IMPLIQUÉS dans la compilation du fichier : le module
     * porteur + ses frères atteignables par les dépendances de modules
     * (transitif) — sinon le compilateur inventerait des erreurs sur des
     * références inter-modules pourtant valides.
     */
    private fun modulesImpliques(modele: WorkspaceModel, module: WorkspaceModule): List<WorkspaceModule> {
        val parId = modele.modules.associateBy { it.id }
        val vus = mutableSetOf(module.id)
        val pile = ArrayDeque(listOf(module))
        val impliques = mutableListOf(module)
        while (pile.isNotEmpty()) {
            val courant = pile.removeLast()
            for (dep in courant.dependencies?.modules.orEmpty()) {
                val frere = parId[dep.module] ?: continue
                if (vus.add(frere.id)) {
                    impliques += frere
                    pile.addLast(frere)
                }
            }
        }
        return impliques
    }

    /** Le classpath de l'oracle : jars + classes d'AAR + plateforme + stdlib. */
    private fun classpathDe(impliques: List<WorkspaceModule>): List<Path> {
        val jars = mutableListOf<Path>()
        fun ajoute(chemin: String) {
            val jar = Path.of(chemin)
            if (Files.isRegularFile(jar)) jars.add(jar)
        }
        for (module in impliques) {
            val deps = module.dependencies ?: continue
            for (entree in deps.compile + deps.test) {
                when (entree.kind) {
                    DependencyKind.JAR -> ajoute(entree.path)
                    DependencyKind.AAR_EXPLODED -> entree.classes.forEach { classes -> ajoute(classes) }
                }
            }
            // La plateforme Android du module (module android).
            module.android?.platformJar?.let { ajoute(it) }
        }
        // La STDLIB : l'ancre du classpath du serveur (contrat -no-stdlib).
        ancreStdlib()?.let { jars.add(it) }
        return jars.distinctBy { it.toAbsolutePath().normalize() }
    }

    /** L'ancre kotlin-stdlib (le jar du classpath du serveur, jamais chargé). */
    private fun ancreStdlib(): Path? = try {
        val classe = Class.forName(
            "kotlin.jvm.internal.Intrinsics", false, EngineKotlinK2::class.java.classLoader,
        )
        Path.of(classe.protectionDomain.codeSource.location.toURI())
    } catch (_: Throwable) {
        null
    }

    /** Les racines sources compilées AVEC le fichier (ensembles déclarés). */
    private fun racinesDe(impliques: List<WorkspaceModule>): List<Path> {
        val racines = mutableListOf<Path>()
        for (module in impliques) {
            for (ensemble in module.sourceSets) {
                val declarees = ensemble.kotlinRoots + ensemble.javaRoots +
                    ensemble.generatedRoots.map { it.path }
                for (racine in declarees) {
                    val chemin = Path.of(racine)
                    if (Files.isDirectory(chemin)) racines.add(chemin)
                }
            }
        }
        return racines.distinctBy { it.toAbsolutePath().normalize() }
    }

    /** Les jars des plugins compilateur actifs des modules impliqués. */
    private fun pluginsDe(impliques: List<WorkspaceModule>): List<Path> =
        impliques.flatMap { module -> module.compilerPlugins.map { it.jar } }
            .mapNotNull { jar -> Path.of(jar).takeIf { Files.isRegularFile(it) } }
            .distinctBy { it.toAbsolutePath().normalize() }

    // ------------------------------------------------------------------ //
    // La fusion des publications (l'étage 1 + l'autorité)
    // ------------------------------------------------------------------ //

    /**
     * Le client FUSIONNEUR : retient la dernière publication de l'étage 1
     * par URI, puis republie l'UNION dédupliquée (étage 1 + oracle du
     * dernier passage) au client RÉEL. Toute autre méthode passe.
     */
    private fun proxyClient(client: LanguageClient): LanguageClient {
        val interfaces = mutableListOf<Class<*>>(LanguageClient::class.java)
        if (client is ForgeLspClient) interfaces += ForgeLspClient::class.java
        return java.lang.reflect.Proxy.newProxyInstance(
            EngineKotlinK2::class.java.classLoader,
            interfaces.toTypedArray(),
        ) { _, methode, args ->
            if (methode.name == "publishDiagnostics" &&
                args != null && args.size == 1 && args[0] is PublishDiagnosticsParams
            ) {
                val params = args[0] as PublishDiagnosticsParams
                diagnosticsEtage1[params.uri] = params.diagnostics ?: emptyList()
                val fusionnes = fusionner(params.uri)
                client.publishDiagnostics(
                    PublishDiagnosticsParams(params.uri, fusionnes, params.version),
                )
                null
            } else {
                methode.invoke(client, *(args ?: arrayOfNulls<Any>(0)))
            }
        } as LanguageClient
    }

    /** Republie l'union pour l'URI (le passage de l'oracle vient de finir). */
    private fun republier(uri: String) {
        val client = clientReel ?: return
        client.publishDiagnostics(PublishDiagnosticsParams(uri, fusionner(uri)))
    }

    /**
     * L'union dédupliquée : les diagnostics de l'étage 1 (d'abord — ils
     * sont sûrs), puis ceux de l'oracle que l'étage 1 n'a PAS déjà dits
     * (même place, même gravité, même texte) ; l'ordre au sein de chaque
     * étage est conservé (stable pour les tests golden).
     */
    private fun fusionner(uri: String): List<Diagnostic> {
        val etage1Diagnostics = diagnosticsEtage1[uri] ?: emptyList()
        val oracle = diagnosticsK2[uri] ?: return etage1Diagnostics
        val ajouts = oracle.filter { k2 ->
            etage1Diagnostics.none { memeDiagnostic(it, k2) }
        }
        return etage1Diagnostics + ajouts
    }

    /**
     * Deux diagnostics disent-ils la même chose ? Le DÉBUT de plage, la
     * gravité et le texte (la FIN diffère par construction : le CLI ne
     * donne que le début — plage au caret — quand l'étage 1 borne le mot).
     */
    private fun memeDiagnostic(a: Diagnostic, b: Diagnostic): Boolean =
        a.range.start.line == b.range.start.line &&
            a.range.start.character == b.range.start.character &&
            a.severity == b.severity &&
            a.message == b.message

    /** Le diagnostic K2 vers LSP : lignes/colonnes 0-based, plage au CARET
     *  (le CLI ne donne que le DÉBUT — une plage vide est honnête), la
     *  provenance dans `source` (« forge-lsp-k2 », ADR 0011). */
    private fun versLsp(k2: DiagnosticK2): Diagnostic = Diagnostic().apply {
        range = Range(
            Position(k2.line - 1, k2.column - 1),
            Position(k2.line - 1, k2.column - 1),
        )
        severity = when (k2.severity) {
            DiagnosticK2.GraviteK2.ERROR -> DiagnosticSeverity.Error
            DiagnosticK2.GraviteK2.WARNING -> DiagnosticSeverity.Warning
        }
        message = k2.message
        source = PROVENANCE
    }

    /**
     * L'annonce d'indisponibilité (dégradation honnête, mission §2) :
     * `window/showMessage` Info UNE FOIS par session, le journal à
     * chaque fois — le serveur continue en mode limité (étage 1 seul),
     * jamais de résultat faux silencieux.
     */
    private fun annoncerIndisponible(raison: String) {
        journal.warning("étage 2 indisponible : $raison")
        if (!indisponibiliteAnnoncee) {
            indisponibiliteAnnoncee = true
            clientReel?.showMessage(
                MessageParams(
                    MessageType.Info,
                    "Étage 2 Kotlin indisponible ($raison) — " +
                        "le serveur continue avec le moteur étage 1 seul.",
                ),
            )
        }
    }

    /** Les diagnostics de l'oracle pour un URI (sonde des tests). */
    public fun diagnosticsOracleDe(uri: String): List<Diagnostic> =
        diagnosticsK2[uri] ?: emptyList()

    public companion object {
        /** L'étiquette de provenance des diagnostics de l'étage 2. */
        public const val PROVENANCE: String = "forge-lsp-k2"
    }
}
