// La FAÇADE SPI du moteur Kotlin (lot L6, étage 1 — ADR 0007/0009) :
// l'implémentation de [jo.forge.lsp.core.LanguageEngine] qui possède le
// moteur porté ([KotlinLanguageEngineCore] — l'index des appelables, le
// scan paresseux, les classes synthétiques Android, le descripteur de
// pack) et son ADAPTATEUR protocole ([ServiceDocumentsKotlin], la chirurgie
// de `ServerLanguageKotlin`). Miroir de `EngineJava` (L4) et `EngineXml` (L5).
//
// Le NOURRISSAGE : `onSnapshot` traduit l'instantané du modèle en
// [ClasspathKotlin] — les racines sources (les RÉPERTOIRES des modules : le
// scanneur exclut `build/` en sortie, fiche 035 de code-lsp), les entrées
// du classpath de COMPILATION (jars + classes des AAR explosés — l'entrée
// AAR du moteur attend une ARCHIVE .aar, le modèle forge-lsp n'en porte
// pas : les classes.jar explosés deviennent des entrées JAR, sémantiquement
// équivalentes), l'empreinte posée par l'hôte (taille+mtime — le moteur ne
// la recalcule jamais) et le dossier d'index persistant (convention cache
// du dépôt, miroir de `IndexJarPersistant` Java).
package jo.forge.lsp.engine.kotlin.adapter

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.api.PhaseIndexationKotlin
import jo.forge.lsp.engine.kotlin.session.KotlinLanguageEngineCore
import jo.forge.lsp.model.DependencyKind
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.services.LanguageClient

/**
 * Le moteur Kotlin assemblé pour lsp-core (ADR 0007, lot L6 — étage 1) :
 * l'implémentation du SPI [LanguageEngine] qui possède
 * [KotlinLanguageEngineCore] (nourri par les instantanés du modèle — §4.3 :
 * une passe par remplacement, les sessions câblées sur le nourrissage) et
 * son ADAPTATEUR protocole ([ServiceDocumentsKotlin]).
 *
 * Séquence d'assemblage (server-kotlin) : `connect(client)` (le lanceur
 * lsp-core branche le client → l'adaptateur s'installe et crée la session,
 * l'amorce du scan part sur le fil dédié) ; `onSnapshot` nourrit l'index à
 * chaque remplacement du modèle ; un `initialize` ultérieur du client
 * fusionne [contributeCapabilities].
 */
public class EngineKotlin public constructor() : LanguageEngine {

    /** Le moteur porté (l'état partagé : index + scan + synthétiques). */
    public val engine: KotlinLanguageEngineService = KotlinLanguageEngineCore()

    /** L'adaptateur protocole (la façade de documents et d'espace de travail). */
    public val adaptateur: ServiceDocumentsKotlin = ServiceDocumentsKotlin(engine)

    /** La poignée d'observation du passage d'indexation (LIVE-REPUBLISH). */
    private var poigneeIndexation: java.io.Closeable? = null

    override val languageId: String = "kotlin"

    override fun textDocumentService(): org.eclipse.lsp4j.services.TextDocumentService = adaptateur

    override fun workspaceService(): org.eclipse.lsp4j.services.WorkspaceService = adaptateur

    private var installe = false

    override fun connect(client: LanguageClient) {
        adaptateur.connect(client)
        if (!installe) {
            adaptateur.installer()
            // LIVE-REPUBLISH (miroir Java/XML) : une passe d'indexation
            // ABOUTIE republie les documents ouverts — le modèle peut
            // remplacer l'état APRÈS des didOpen ; la PROGRESSION (lot
            // L16) y vit AUSSI : chaque événement se signale au client
            // ($/progress — silencieux sans capacité annoncée).
            if (engine is KotlinLanguageEngineCore) {
                poigneeIndexation = engine.recordObserverIndexation { evenement ->
                    if (evenement.phase == PhaseIndexationKotlin.PRET ||
                        evenement.phase == PhaseIndexationKotlin.PARTIAL
                    ) {
                        adaptateur.republierDocumentsOuverts()
                    }
                    adaptateur.signalerProgressionIndexation(evenement)
                }
            }
            installe = true
        }
    }

    override fun onClientCapabilities(capabilities: ClientCapabilities) {
        // Lot L16 : la PROGRESSION se négocie enfin — la capacité client
        // `window.workDoneProgress` ou la voie au `$/progress` de la passe
        // d'indexation (sans elle, silence honnête : le client n'a rien
        // demandé). Le reste de la négociation demeure réservé.
        adaptateur.capaciteProgression = capabilities.window?.workDoneProgress ?: false
    }

    override fun contributeCapabilities(): ServerCapabilities =
        ServerCapabilityCatalog.capabilities()

    /**
     * Le NOURRISSAGE (§4.3) : l'instantané devient [ClasspathKotlin] et
     * part à la passe du moteur (ADR 0211 de code-lsp : une fois par sync,
     * fil dédié — le snapshot publié à l'issue des segments traverse la
     * couture des sessions). La session VIVANTE reçoit AUSSI le classpath :
     * son `definirClasspath` n'est PAS un no-op (il pose les RACINES de son
     * propre scanneur — la palette d'espace inter-fichiers — et le
     * classpath courant de la vue ; seul l'index est épargné, le moteur
     * étant nourricier). Miroir exact du `EngineXml.onSnapshot`.
     */
    override fun onSnapshot(snapshot: WorkspaceSnapshot) {
        val modele = snapshot.model ?: return // sans modèle : régime dégradé honnête
        val classpath = classpathDuModele(modele)
        engine.definirClasspath(classpath)
        adaptateur.sessionLive()?.definirClasspath(classpath)
    }

    override fun shutdown() {
        runCatching { poigneeIndexation?.close() }
        poigneeIndexation = null
        adaptateur.fermer()
    }

    // ------------------------------------------------------------------ //
    // Le modèle → le classpath du moteur Kotlin
    // ------------------------------------------------------------------ //

    /**
     * Traduit le modèle complet en classpath Kotlin (entrées + racines + index).
     *
     * Les FAITS ANDROID du module (miroir de `EngineJava.jarsDuModule`) :
     * le `platformJar` (android.jar : LA plateforme d'un module Android) et
     * le `rClassJar` (le R.jar du build) voyagent en FAITS du module — pas
     * en dépendances de compilation. Le moteur Kotlin ne les lisait JAMAIS
     * (le correctif du rapport appareil du 2026-12-09 : le modèle ÉMIS
     * chantier 8 porte la plateforme en fait android, la complétion
     * d'import « android. » rendait une liste VIDE honnête — le moteur
     * Java, lui, les consommait depuis toujours).
     */
    internal fun classpathDuModele(modele: jo.forge.lsp.model.WorkspaceModel): ClasspathKotlin {
        val entrees = mutableListOf<EntryClasspathKotlin>()
        val racines = mutableListOf<String>()

        for (module in modele.modules) {
            // Les RACINES : les racines DÉCLARÉES des source sets
            // (`src/main/java`, `src/main/kotlin`…) — les classes
            // synthétiques (R, BuildConfig, ViewBinding) y lisent le
            // `res/` et le manifeste FRÈRES par la convention AGP de
            // `srcMainOf` (rapport d'appareil du 2026-12-11 : la racine
            // RÉPERTOIRE DU MODULE échouait `srcMainOf` — les groupes
            // synthétiques restaient VIDES, « binding. » ne complétait
            // jamais) ; le répertoire du module reste le REPLI du mode
            // conventions (un modèle sans source sets déclarés).
            val racinesDeclarees = module.sourceSets.asSequence()
                .flatMap { ensemble -> ensemble.javaRoots.asSequence() + ensemble.kotlinRoots.asSequence() }
                .mapNotNull { racine ->
                    runCatching { Path.of(racine).toAbsolutePath().normalize() }.getOrNull()
                }
                .filter { Files.isDirectory(it) }
                .map { it.toString() }
                .toList()
            if (racinesDeclarees.isNotEmpty()) {
                racines += racinesDeclarees
            } else {
                val dossier = Path.of(module.dir).toAbsolutePath().normalize()
                if (Files.isDirectory(dossier)) racines += dossier.toString()
            }

            // LES FAITS ANDROID D'ABORD (la plateforme en tête du classpath —
            // le régime pré-plateforme éprouvé : android.jar avant les
            // bibliothèques, la résolution des références le voit en premier).
            val android = module.android
            if (android != null) {
                for (fait in listOfNotNull(android.platformJar, android.rClassJar)) {
                    val jar = Path.of(fait)
                    if (Files.isRegularFile(jar)) {
                        entrees += EntryClasspathKotlin(
                            kind = KindEntryKotlin.JAR,
                            path = jar.toString(),
                            fingerprint = empreinteDe(jar),
                        )
                    }
                }
            }

            module.dependencies?.compile?.forEach { entree ->
                when (entree.kind) {
                    DependencyKind.JAR -> {
                        val jar = Path.of(entree.path)
                        if (Files.isRegularFile(jar)) {
                            entrees += EntryClasspathKotlin(
                                kind = KindEntryKotlin.JAR,
                                path = jar.toString(),
                                fingerprint = empreinteDe(jar),
                            )
                        }
                    }
                    DependencyKind.AAR_EXPLODED -> {
                        // Le modèle porte l'AAR EXPLOSÉ : ses classes.jar
                        // deviennent des entrées JAR (l'entrée AAR du
                        // moteur attend une archive — le modèle n'en porte
                        // pas, consigné dans docs/limites.md).
                        for (classes in entree.classes) {
                            val jar = Path.of(classes)
                            if (Files.isRegularFile(jar)) {
                                entrees += EntryClasspathKotlin(
                                    kind = KindEntryKotlin.JAR,
                                    path = jar.toString(),
                                    fingerprint = empreinteDe(jar),
                                )
                            }
                        }
                    }
                }
            }
        }

        return ClasspathKotlin(
            entries = entrees.toList(),
            rootsSources = racines.distinct(),
            directoryIndex = directoryIndex().toString(),
        )
    }

    /**
     * L'empreinte d'une entrée, POSÉE PAR L'HÔTE (le moteur ne la recalcule
     * jamais — contrat de l'entrée) : taille + mtime (artefacts immuables
     * de cache, miroir de `IndexJarPersistant`).
     */
    private fun empreinteDe(jar: Path): String =
        "fl:${Files.size(jar)}:${jar.toFile().lastModified()}"

    /**
     * Le dossier de l'index PERSISTANT des appelables
     * (`kotlin-appelables/<sha>.kidx`, ADR 0108 de code-lsp) : propriété
     * `forge.lsp.cache.dir` (l'option `--cache-dir` du serveur la posera,
     * L8), sinon la convention XDG (`XDG_CACHE_HOME`, `~/.cache`) +
     * `forge-lsp/index-kotlin`.
     */
    private fun directoryIndex(): Path {
        System.getProperty("forge.lsp.cache.dir")?.let { return Path.of(it) }
        val base = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
            ?: Path.of(System.getProperty("user.home"), ".cache").toString()
        return Path.of(base, "forge-lsp", "index-kotlin")
    }

    /** Le moteur Kotlin vit-il ? (sonde des tests.) */
    public fun estVivant(): Boolean = installe
}
