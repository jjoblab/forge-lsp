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
 * Le registre des engines assemblés dans un serveur : immuable après le
 * démarrage (un engine qui plante est isolé, pas retiré à chaud — la
 * reprise après crash est traitée en L8).
 */
public class EngineRegistry public constructor(engines: List<LanguageEngine>) {

    private val engines: List<LanguageEngine> = engines.toList()

    /** Les engines enregistrés, par ordre d'assemblage. */
    public val all: List<LanguageEngine>
        get() = engines

    /** Le engine d'un langage, ou null. */
    public fun byLanguage(languageId: String): LanguageEngine? =
        engines.firstOrNull { it.languageId == languageId }

    /** Diffuse un instantané à tous les engines (changement de modèle). */
    public fun broadcast(snapshot: WorkspaceSnapshot) {
        engines.forEach { engine ->
            runCatching { engine.onSnapshot(snapshot) }
                .onFailure {
                    // Un moteur qui échoue n'abat pas le serveur : les autres
                    // continuent, l'échec est journalisé par l'appelant.
                }
        }
    }

    /** Branche le client à tous les engines (ADR 0007). */
    public fun connectAll(client: LanguageClient) {
        engines.forEach { engine -> runCatching { engine.connect(client) } }
    }

    /** Les capacités agrégées de tous les engines (ADR 0007). */
    public fun aggregatedCapabilities(): ServerCapabilities {
        val fusion = ServerCapabilities()
        for (engine in engines) {
            val contribution = engine.contributeCapabilities()
            CapabilitiesMerger.merge(contribution, fusion)
        }
        return fusion
    }

    /** Arrête tous les engines. */
    public fun shutdownAll() {
        engines.forEach { engine -> runCatching { engine.shutdown() } }
    }
}
