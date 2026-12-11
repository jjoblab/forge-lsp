package jo.forge.lsp.engine.java.adapter

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.engine.java.CompilationEnvironment
import jo.forge.lsp.engine.java.index.IndexJarPersistant
import jo.forge.lsp.engine.java.androidproject.ContractAndroidEngine
import jo.forge.lsp.model.DependencyKind
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.services.LanguageClient

/**
 * Le moteur Java assemblé pour lsp-core (ADR 0007, lot L4) : l'implémentation
 * du SPI [LanguageEngine] qui possède [CompilationEnvironment] (nourri par
 * les instantanés du modèle — §4.3, un seul régime : le remplacement
 * atomique de contexte, miroir du régime vivant de code-lsp) et son
 * ADAPTATEUR protocole ([ServiceDocumentsJava], la façade reprise de
 * `JavaLanguageServer` sans cycle de vie ni régime figé).
 *
 * Séquence d'assemblage (server-java, L8) : `connect(client)` (le lanceur
 * lsp-core branche le client → l'adaptateur s'installe et se préchauffe) ;
 * `onSnapshot` nourrit les contextes à chaque remplacement du modèle ; un
 * `initialize` ultérieur du client traverse les capacités et fusionne
 * [contributeCapabilities].
 */
public class EngineJava public constructor() : LanguageEngine {

    /** L'environnement de compilation : les contextes par module (fiche 034). */
    public val environnement: CompilationEnvironment = CompilationEnvironment()

    /** L'adaptateur protocole (la façade de documents et d'espace de travail). */
    public val adaptateur: ServiceDocumentsJava = ServiceDocumentsJava(environnement)

    /** Les modules du dernier instantané (le routeur fichier → module). */
    private var modules: List<jo.forge.lsp.model.WorkspaceModule> = emptyList()

    /**
     * L'index persistant des dépendances (lot L4) : reconstruit quand
     * l'ENSEMBLE des jars du modèle change (empreinte textuelle) — un
     * onSnapshot aux jars identiques ne le touche pas (l'invalidation des
     * époques de setIndexNames ne courrait que pour rien).
     */
    private var indexJar: IndexJarPersistant? = null
    private var empreinteJars: String = ""

    /**
     * Le répertoire de cache de l'index : propriété `forge.lsp.cache.dir`
     * (l'option `--cache-dir` du serveur la posera, L8), sinon la
     * convention XDG (`XDG_CACHE_HOME`, `~/.cache`) + `forge-lsp/index-java`.
     */
    private fun repertoireCache(): Path {
        System.getProperty("forge.lsp.cache.dir")?.let { return Path.of(it) }
        val base = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
            ?: Path.of(System.getProperty("user.home"), ".cache").toString()
        return Path.of(base, "forge-lsp", "index-java")
    }

    override val languageId: String = "java"

    override fun textDocumentService(): org.eclipse.lsp4j.services.TextDocumentService = adaptateur

    override fun workspaceService(): org.eclipse.lsp4j.services.WorkspaceService = adaptateur

    override fun connect(client: LanguageClient) {
        adaptateur.connect(client)
        if (!installe) {
            adaptateur.installer()
            adaptateur.prechauffage()
            installe = true
        }
    }

    private var installe = false

    override fun onClientCapabilities(capabilities: ClientCapabilities) {
        adaptateur.onClientCapabilities(capabilities)
    }

    override fun contributeCapabilities(): ServerCapabilities =
        ServerCapabilityCatalog.responseInitialize().capabilities

    /**
     * Le ROUTAGE fichier → module (fiche 047 — relu à CHAQUE requête par
     * l'environnement) : le répertoire du module qui CONTIENT le fichier,
     * puis à défaut la première racine source qui le contient.
     */
    private fun moduleDuFichier(chemin: String): String? {
        val fichier = try {
            Path.of(chemin).toAbsolutePath().normalize()
        } catch (_: Exception) {
            return null
        }
        // Le plus long répertoire de module qui contient le fichier gagne
        // (modules imbriqués : :a:b avant :a).
        modules.filter { it.dir.isNotBlank() }
            .map { it to Path.of(it.dir).toAbsolutePath().normalize() }
            .filter { (_, rep) -> fichier.startsWith(rep) }
            .maxByOrNull { (_, rep) -> rep.nameCount }
            ?.let { return it.first.id }
        // À défaut : une racine source du module le contient.
        for (module in modules) {
            for (racine in racinesDuModule(module)) {
                if (fichier.startsWith(racine)) return module.id
            }
        }
        return null
    }

    /** Les racines sources EXISTANTES d'un module (java + kotlin + générées). */
    private fun racinesDuModule(module: jo.forge.lsp.model.WorkspaceModule): List<Path> =
        module.sourceSets.asSequence()
            .flatMap { ss ->
                ss.javaRoots.asSequence() + ss.kotlinRoots.asSequence() +
                    ss.generatedRoots.asSequence().map { it.path }
            }
            .map { Path.of(it).toAbsolutePath().normalize() }
            .filter { Files.isDirectory(it) }
            .toList()

    /**
     * Les jars du classpath de COMPILATION d'un module : les dépendances
     * (jars + classes d'AAR) PLUS les faits Android du modèle — le
     * `platformJar` (android.jar : LA plateforme d'un module Android) et
     * le `rClassJar` (le R.jar du build : la source de vérité R dès que le
     * build l'a produit ; sans lui, les classes light du contrat tiennent
     * la réactivité — V-B, ADR 0020).
     */
    private fun jarsDuModule(module: jo.forge.lsp.model.WorkspaceModule): List<Path> {
        val android = module.android
        val faitsAndroid = sequence {
            if (android != null) {
                yieldAll(sequenceOf(android.platformJar, android.rClassJar).filterNotNull())
            }
        }
        return (faitsAndroid + module.dependencies?.compile.orEmpty().asSequence()
            .flatMap { entree ->
                when (entree.kind) {
                    DependencyKind.JAR -> sequenceOf(entree.path)
                    DependencyKind.AAR_EXPLODED -> entree.classes.asSequence()
                }
            })
            .map { Path.of(it).toAbsolutePath().normalize() }
            .filter { Files.isRegularFile(it) }
            .toList()
    }

    /** Le contrat Android du module (R, BuildConfig, ViewBinding — V-B/ADR 0020). */
    private fun contratAndroid(module: jo.forge.lsp.model.WorkspaceModule): ContractAndroidEngine? {
        val android = module.android ?: return null
        return ContractAndroidEngine(
            namespace = android.namespace,
            applicationId = android.applicationId,
            minSdk = android.minSdk,
            targetSdk = android.targetSdk,
            compileSdk = android.compileSdk,
            directoriesRes = (android.resourceDirs + android.generatedResourceDirs)
                .map { Path.of(it).toAbsolutePath().normalize() }
                .filter { Files.isDirectory(it) },
            manifest = android.manifest?.source?.let { Path.of(it) },
            viewBinding = android.buildFeatures?.viewBinding ?: false,
            dataBinding = android.buildFeatures?.dataBinding ?: false,
            buildConfig = android.buildFeatures?.buildConfig ?: false,
            // Les R.txt des AAR explosés : les R transitifs des bibliothèques,
            // sans re-dézipper (lot 4 du contrat code-lsp).
            filesRTxt = module.dependencies?.compile.orEmpty()
                .filter { it.kind == DependencyKind.AAR_EXPLODED && it.rTxt != null }
                .mapNotNull { it.rTxt }
                .map { Path.of(it).toAbsolutePath().normalize() }
                .filter { Files.isRegularFile(it) },
        )
    }

    override fun onSnapshot(snapshot: WorkspaceSnapshot) {
        val modele = snapshot.model
        if (modele == null) {
            // Mode sans modèle : RIEN n'est inventé (§5.3) — les contextes
            // existants restent (le serveur annonce déjà le mode dégradé).
            return
        }
        modules = modele.modules
        environnement.routerFileModule = ::moduleDuFichier
        adaptateur.poserRacines(listOf(Path.of(modele.workspaceRoot)))

        // Le HOME du JDK du MODÈLE (v0.1.5) : un hôte EMBARQUÉ (JoIDE sur
        // ART) n'a pas de jrt lisible — le modèle porte le JDK du terminal
        // (`jdk.home` avec `lib/modules`) et les moteurs y lisent la
        // plateforme java.* complète + `lib/src.zip` (sources attachées).
        // Tolérant : un home absent ou incomplet est ignoré (le régime
        // android.jar d'avant tient la plateforme, v1.1.4).
        modele.jdk?.home?.takeIf { it.isNotBlank() }?.let { maison ->
            runCatching { Path.of(maison).toAbsolutePath().normalize() }.getOrNull()
                ?.let { environnement.remplacerJdkHome(it) }
        }

        // L'index persistant des dépendances (§7.2) : reconstruit si et
        // seulement si l'ensemble des jars du modèle a changé. Le scan des
        // jars inconnus de l'empreinte est le seul coût (le cache disque
        // sert les autres) ; setIndexNames relie le port au moteur et
        // invalide proprement les époques obsolètes.
        val jarsTous = modele.modules.flatMap { jarsDuModule(it) }.distinct().sorted()
        val empreinte = jarsTous.joinToString("|")
        if (empreinte != empreinteJars) {
            indexJar?.close()
            indexJar = IndexJarPersistant(repertoireCache(), jarsTous)
            environnement.setIndexNames(indexJar)
            empreinteJars = empreinte
        }

        for (module in modele.modules) {
            val racines = racinesDuModule(module)
            val jars = jarsDuModule(module)
            val niveau = module.language?.javaRelease?.toString()
            environnement.replaceContextModule(module.id, racines, jars, niveau, contratAndroid(module))
        }

        // Le contexte DÉFAUT : le premier module (le moteur nu de la racine
        // sinon) — miroir de l'hôte code-lsp qui posait le module principal.
        val defaut = modele.modules.firstOrNull()
        if (defaut != null) {
            environnement.replaceContextModule(
                null, racinesDuModule(defaut), jarsDuModule(defaut),
                defaut.language?.javaRelease?.toString(), contratAndroid(defaut),
            )
        } else {
            val racine = Path.of(modele.workspaceRoot)
            environnement.replaceContextModule(
                null, if (Files.isDirectory(racine)) listOf(racine) else emptyList(), emptyList(),
            )
        }
    }

    override fun shutdown() {
        adaptateur.fermer()
    }
}
