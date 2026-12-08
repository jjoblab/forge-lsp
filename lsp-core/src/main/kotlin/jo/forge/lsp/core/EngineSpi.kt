package jo.forge.lsp.core

import jo.forge.lsp.core.model.WorkspaceSnapshot
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService

/**
 * Le SPI des engines de langage (lots L4–L6) : ce que lsp-core attend
 * d'un engine Java, Kotlin ou XML.
 *
 * ADR 0004 : le CŒUR d'un moteur ne voit jamais lsp4j — la conversion est
 * le travail de sa couche protocole. ADR 0007 (lot L4) : chaque engine
 * POSSÈDE cette couche protocole (l'adaptateur, `textDocumentService()` /
 * `workspaceService()`), assemblée par les modules `server-*` ; lsp-core
 * ROUTE les requêtes vers l'engine du langage du document et AGRÈGE les
 * capacités déclarées. Le cœur porté (ex. `jo.forge.lsp.engine.java` hors
 * `adapter/`) reste vérifié libre de lsp4j par checkArchitecture.
 */
public interface LanguageEngine {

    /** L'identifiant de langage LSP (« java », « kotlin », « xml »). */
    public val languageId: String

    /** Le service de documents du engine (null : langage sans fonctionnalité de document). */
    public fun textDocumentService(): TextDocumentService?

    /** Le service d'espace de travail du engine (null : rien à traiter). */
    public fun workspaceService(): WorkspaceService? = null

    /** Réaction au nouvel instantané du modèle (remplacement atomique). */
    public fun onSnapshot(snapshot: WorkspaceSnapshot) {}

    /**
     * Les capacités LSP que l'engine contribue (ADR 0007) : fusionnées
     * dans la réponse `initialize` du serveur. Le serveur reste maître
     * de `textDocumentSync` et du bloc `workspace`.
     */
    public fun contributeCapabilities(): ServerCapabilities = ServerCapabilities()

    /**
     * Les capacités du CLIENT, captées à `initialize` (ADR 0007) : forme
     * du WorkspaceEdit du renommage, workDoneProgress, resolveSupport…
     * chaque engine négocie ce qui le concerne.
     */
    public fun onClientCapabilities(capabilities: ClientCapabilities) {}

    /** Le client LSP branché par le lanceur (publications, messages). */
    public fun connect(client: LanguageClient) {}

    /** Arrêt propre du engine (libération des ressources, arrêt des fils). */
    public fun shutdown() {}
}

/**
 * Le registre des engines assemblés dans un serveur.
 *
 * REPRISE APRÈS CRASH (lot L8) : chaque engine vit dans un SLOT avec sa
 * FABRIQUE (quand l'assembleur en fournit une, `engineFactories` de
 * [LspServerFactory.build]) — un engine dont `onSnapshot` échoue est
 * arrêté, RECRÉÉ par sa fabrique, rebranché au client et renourri par
 * l'instantané en cours ; le serveur (qui écoute [onEngineRestarted])
 * y REJOUE les documents ouverts. Sans fabrique (tests, harnais), le
 * comportement des lots précédents tient : isolement seul, l'échec
 * n'abat pas le serveur.
 */
public class EngineRegistry public constructor(
    engines: List<LanguageEngine>,
    factories: Map<String, () -> LanguageEngine> = emptyMap(),
) {

    /** Un créneau : l'engine courant, sa fabrique de reprise (si fournie). */
    private class Slot(
        @Volatile var engine: LanguageEngine,
        val fabrique: (() -> LanguageEngine)?,
    )

    private val slots: List<Slot> = engines.map { Slot(it, factories[it.languageId]) }

    /** Le dernier client branché — le engine recréé s'y rebranche seul. */
    @Volatile private var client: LanguageClient? = null

    /**
     * L'écouteur de reprise (posé par ForgeLspServer) : appelé avec le
     * NOUVEL engine après un crash — le serveur y rejoue les documents
     * ouverts du langage (l'engine neuf ne connaît ni didOpen ni contenu).
     */
    @Volatile public var onEngineRestarted: ((LanguageEngine) -> Unit)? = null

    /** Les engines enregistrés (courants), par ordre d'assemblage. */
    public val all: List<LanguageEngine>
        get() = slots.map { it.engine }

    /** Le engine d'un langage, ou null. */
    public fun byLanguage(languageId: String): LanguageEngine? =
        slots.firstOrNull { it.engine.languageId == languageId }?.engine

    /** Diffuse un instantané à tous les engines (changement de modèle). */
    public fun broadcast(snapshot: WorkspaceSnapshot) {
        for (slot in slots) {
            runCatching { slot.engine.onSnapshot(snapshot) }
                .onFailure { panne -> reprendre(slot, snapshot, panne) }
        }
    }

    /**
     * La reprise d'un SLOT failli : arrêt de l'ancien (au mieux), recréation
     * par la fabrique, rebranchement du client, renourrissage par
     * l'instantané FAUTIF (le modèle n'a pas changé : c'est l'engine qui a
     * brûlé), puis le rappel de reprise (rejeu des documents par le serveur).
     * Une fabrique absente ou fautive laisse l'isolement des lots
     * précédents : le serveur survit, l'engine reste muet.
     */
    private fun reprendre(slot: Slot, snapshot: WorkspaceSnapshot, panne: Throwable) {
        val fabrique = slot.fabrique ?: return
        runCatching { slot.engine.shutdown() }
        val remplacement = runCatching { fabrique() }.getOrNull() ?: return
        slot.engine = remplacement
        runCatching { client?.let { remplacement.connect(it) } }
        runCatching { remplacement.onSnapshot(snapshot) }
        runCatching { onEngineRestarted?.invoke(remplacement) }
    }

    /** Branche le client à tous les engines (ADR 0007) — et le retient pour la reprise. */
    public fun connectAll(client: LanguageClient) {
        this.client = client
        slots.forEach { slot -> runCatching { slot.engine.connect(client) } }
    }

    /** Les capacités agrégées de tous les engines (ADR 0007). */
    public fun aggregatedCapabilities(): ServerCapabilities {
        val fusion = ServerCapabilities()
        for (engine in all) {
            val contribution = engine.contributeCapabilities()
            CapabilitiesMerger.merge(contribution, fusion)
        }
        return fusion
    }

    /** Arrête tous les engines. */
    public fun shutdownAll() {
        slots.forEach { slot -> runCatching { slot.engine.shutdown() } }
    }
}
