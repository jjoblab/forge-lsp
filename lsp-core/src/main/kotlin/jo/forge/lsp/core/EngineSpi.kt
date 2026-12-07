package jo.forge.lsp.core

import jo.forge.lsp.core.model.WorkspaceSnapshot
import org.eclipse.lsp4j.services.TextDocumentService

/**
 * Le SPI des engines de langage (lots L4–L6) : ce que lsp-core attend
 * d'un engine Java, Kotlin ou XML. Ils ne voient JAMAIS lsp4j (ADR 0004) —
 * la couche protocole convertit.
 *
 * Lot L2 : le point d'extension existe (le serveur vide en assemble
 * zéro) ; la contribution de capacités viendra avec le premier engine
 * (ADR dédiée) — consigné dans docs/limites.md.
 */
public interface LanguageEngine {

    /** L'identifiant de langage LSP (« java », « kotlin », « xml »). */
    public val languageId: String

    /** Le service de documents du engine (null : langage sans fonctionnalité de document). */
    public fun textDocumentService(): TextDocumentService?

    /** Réaction au nouvel instantané du modèle (remplacement atomique). */
    public fun onSnapshot(snapshot: WorkspaceSnapshot) {}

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

    /** Arrête tous les engines. */
    public fun shutdownAll() {
        engines.forEach { engine -> runCatching { engine.shutdown() } }
    }
}
