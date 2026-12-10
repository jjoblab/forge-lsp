// La FAÇADE SPI du moteur XML (lot L5, ADR 0007) : l'implémentation de
// [jo.forge.lsp.core.LanguageEngine] qui possède le moteur porté
// ([XmlEngineInHouse], l'état partagé : index des ressources + catalogue
// plateforme) et son ADAPTATEUR protocole ([ServiceDocumentsXml], la
// chirurgie de `XmlLanguageServer`). Miroir de `EngineJava` (L4).
//
// Le NOURRISSAGE : `onSnapshot` traduit l'instantané du modèle en
// [ClasspathXml] — la plateforme SDK (parent du `platformJar` du premier
// module Android), les racines res du projet (resourceRoots des source
// sets + resourceDirs/générées du fait Android), les R.txt des AAR
// EXPLOSÉS des dépendances (les NOMS des ressources de bibliothèques —
// le modèle forge-lsp ne porte PAS d'archives .aar, l'entrée `resDir`
// explosée couvre la déclaration) et la VUE DE NOMS du classpath
// ([VueNomsJars] : les FQCN des jars de compilation — la garde « balise
// inconnue » X4 exige l'accord du classpath).
package jo.forge.lsp.engine.xml.adapter

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.locks.ReentrantLock
import java.util.jar.JarFile
import kotlin.concurrent.withLock
import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.engine.xml.api.ClasspathXml
import jo.forge.lsp.engine.xml.api.PhaseIndexationXml
import jo.forge.lsp.engine.xml.api.ViewNamesXml
import jo.forge.lsp.engine.xml.api.XmlLanguageEngine
import jo.forge.lsp.engine.xml.session.XmlEngineInHouse
import jo.forge.lsp.model.DependencyKind
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.services.LanguageClient

/**
 * Le moteur XML assemblé pour lsp-core (ADR 0007, lot L5) : l'implémentation
 * du SPI [LanguageEngine] qui possède [XmlEngineInHouse] (nourri par les
 * instantanés du modèle — §4.3, un seul régime : l'état partagé nourri à
 * CHAQUE remplacement, les sessions s'y branchent sans re-balayage) et son
 * ADAPTATEUR protocole ([ServiceDocumentsXml], la façade reprise de
 * `XmlLanguageServer` sans cycle de vie ni régime figé).
 *
 * Séquence d'assemblage (server-xml) : `connect(client)` (le lanceur
 * lsp-core branche le client → l'adaptateur s'installe et crée la session) ;
 * `onSnapshot` nourrit l'état partagé à chaque remplacement du modèle ; un
 * `initialize` ultérieur du client fusionne [contributeCapabilities].
 */
public class EngineXml public constructor() : LanguageEngine {

    /** Le moteur porté (l'état partagé : index + catalogue). */
    public val engine: XmlLanguageEngine = XmlEngineInHouse()

    /** L'adaptateur protocole (la façade de documents et d'espace de travail). */
    public val adaptateur: ServiceDocumentsXml = ServiceDocumentsXml(engine)

    /** La vue de noms du classpath (garde X4 — reconstruite sur jars changés). */
    private val vueNoms: VueNomsJars = VueNomsJars()

    /** La poignée d'observation du passage d'indexation (LIVE-REPUBLISH). */
    private var poigneeIndexation: java.io.Closeable? = null

    override val languageId: String = "xml"

    override fun textDocumentService(): org.eclipse.lsp4j.services.TextDocumentService = adaptateur

    override fun workspaceService(): org.eclipse.lsp4j.services.WorkspaceService = adaptateur

    private var installe = false

    override fun connect(client: LanguageClient) {
        adaptateur.connect(client)
        if (!installe) {
            adaptateur.installer()
            // LIVE-REPUBLISH (miroir du publicateur Java) : un passage
            // d'indexation ABOUTIT republie les documents ouverts — le
            // modèle peut remplacer l'état APRÈS des didOpen (l'ordre
            // forge-lsp n'est pas l'ordre pont de code-lsp) ; la
            // PROGRESSION (lot L16) y vit AUSSI : chaque événement se
            // signale au client ($/progress — silencieux sans capacité).
            poigneeIndexation = engine.recordObserverIndexation { evenement ->
                if (evenement.phase == PhaseIndexationXml.PRET ||
                    evenement.phase == PhaseIndexationXml.PARTIAL
                ) {
                    adaptateur.republierDocumentsOuverts()
                }
                adaptateur.signalerProgressionIndexation(evenement)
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
        ServiceDocumentsXml.capabilitiesOfEngine()

    /**
     * Le NOURRISSAGE (§4.3) : l'instantané devient [ClasspathXml] et
     * nourrit l'état PARTAGÉ du moteur (index des ressources + catalogue
     * plateforme, ADR 0211 de code-lsp : une fois par sync) ; la session
     * vivante s'y branche par référence — le `definirClasspath` de la
     * session est le miroir défensif d'origine (no-op quand le moteur
     * possède le nourrissage).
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
    // Le modèle → le classpath du moteur XML
    // ------------------------------------------------------------------ //

    /** Traduit le modèle complet en classpath XML (racines res, R.txt, plateforme, vue de noms). */
    private fun classpathDuModele(modele: jo.forge.lsp.model.WorkspaceModel): ClasspathXml {
        val modules = modele.modules
        val racines = mutableListOf<File>()
        val rtxt = mutableListOf<File>()
        val jars = mutableListOf<Path>()

        for (module in modules) {
            // Les racines res du PROJET : resourceRoots des source sets
            // (convention AGP `src/main/res` — le parent/res des racines
            // Java/Kotlin couvre la même convention), les res fusionnées
            // et générées du fait Android quand elles existent.
            for (ss in module.sourceSets) {
                racines += (ss.resourceRoots + ss.javaRoots + ss.kotlinRoots)
                    .map(::File)
                    .filter { it.isDirectory }
                racines += ss.generatedRoots.map { File(it.path) }.filter { it.isDirectory }
            }
            module.android?.let { android ->
                racines += (android.resourceDirs + android.generatedResourceDirs)
                    .map(::File)
                    .filter { it.isDirectory }
                // Les jars du classpath de COMPILATION (vue de noms X4).
                jars += listOfNotNull(android.platformJar).map { Path.of(it) }
            }
            module.dependencies?.compile?.forEach { entree ->
                when (entree.kind) {
                    DependencyKind.JAR -> jars.add(Path.of(entree.path))
                    DependencyKind.AAR_EXPLODED -> {
                        // Les NOMS des ressources de bibliothèque : le
                        // R.txt explosé (le modèle ne porte pas d'archive
                        // .aar — consigné dans docs/limites.md).
                        entree.rTxt?.let { rtxt += File(it) }
                        jars += entree.classes.map { Path.of(it) }
                    }
                }
            }
        }

        return ClasspathXml(
            directoryPlateforme = directoryPlateforme(modules),
            rootsSources = racines.distinctBy { it.absolutePath },
            viewNames = vueNoms,
            rootsAar = emptyList(),
            filesRTxt = rtxt.distinctBy { it.absolutePath }.filter { it.isFile },
        ).also {
            vueNoms.nourrir(jars.distinctBy { it.toString() }.filter { Files.isRegularFile(it) })
        }
    }

    /**
     * La PLATEFORME du projet : le PARENT du `platformJar` du premier
     * module Android qui en porte un (`platforms/android-XX` — le dossier
     * qui contient `android.jar` ET les données du catalogue
     * `data/widgets.txt`, `data/res/values/attrs*.xml`) ; null = sans
     * catalogue (complétion sans le contributeur plateforme, X4).
     */
    private fun directoryPlateforme(modules: List<jo.forge.lsp.model.WorkspaceModule>): File? =
        modules.asSequence()
            .mapNotNull { it.android?.platformJar }
            .map(::File)
            .firstOrNull { it.isFile }
            ?.parentFile

    /** Le moteur XML vit-il ? (sonde des tests.) */
    public fun estVivant(): Boolean = installe
}

/**
 * La vue de noms du classpath pour la garde « balise inconnue » (X4) :
 * les FQCN des entrées `.class` des jars de compilation, reconstruits
 * quand l'ENSEMBLE des jars change (empreinte chemins + tailles), servis
 * triés (recherche dichotomique du préfixe). Jamais d'exception vers le
 * moteur (D3) : un jar illisible est ignoré.
 */
internal class VueNomsJars : ViewNamesXml {

    private val verrou = ReentrantLock()

    /** Les FQCN triés (vide avant le premier nourrissage réussi). */
    private var noms: List<String> = emptyList()

    /** L'empreinte du dernier nourrissage (chemin + taille par jar). */
    private var empreinte: String = ""

    /** Reconstruit l'index des noms si l'ensemble des jars a changé. */
    fun nourrir(jars: List<Path>) {
        val nouvelleEmpreinte = jars.joinToString("|") { "${it}:${Files.size(it)}" }
        verrou.withLock {
            if (nouvelleEmpreinte == empreinte) return // identique : no-op chaud
            empreinte = nouvelleEmpreinte
        }
        val collectes = mutableListOf<String>()
        for (jar in jars) {
            runCatching {
                JarFile(jar.toFile()).use { archive ->
                    val entrees = archive.entries()
                    while (entrees.hasMoreElements()) {
                        val entree = entrees.nextElement()
                        val nom = entree.name
                        if (nom.endsWith(".class") && !nom.endsWith("module-info.class")) {
                            collectes += nom.removeSuffix(".class").replace('/', '.')
                        }
                    }
                }
            } // jar illisible : IGNORÉ (X4 — sous-rapport, jamais d'exception)
        }
        verrou.withLock { noms = collectes.distinct().sorted() }
    }

    override fun namesCommencantPer(prefix: String, limit: Int): List<String> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val locaux = verrou.withLock { noms }
        if (locaux.isEmpty()) return emptyList()
        // Dichotomie : la première entrée ≥ au préfixe.
        var bas = 0
        var haut = locaux.size
        while (bas < haut) {
            val milieu = (bas + haut) / 2
            if (locaux[milieu] < prefix) bas = milieu + 1 else haut = milieu
        }
        val resultats = mutableListOf<String>()
        var i = bas
        while (i < locaux.size && locaux[i].startsWith(prefix) && resultats.size < limit) {
            resultats += locaux[i]
            i++
        }
        return resultats
    }
}
