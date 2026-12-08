package jo.forge.lsp.server.all

import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.core.ServerOptions
import jo.forge.lsp.engine.java.adapter.EngineJava
import jo.forge.lsp.engine.kotlin.adapter.EngineKotlin
import jo.forge.lsp.engine.kotlin.k2.adapter.EngineKotlinK2
import jo.forge.lsp.engine.kotlin.k2.K2Options
import jo.forge.lsp.engine.xml.adapter.EngineXml
import jo.forge.lsp.server.common.LanceurServeur

/**
 * Le point d'entrée du serveur TROIS LANGAGES (`forge-lsp`) : Java,
 * Kotlin et XML dans le même processus, chacun avec sa fabrique — la
 * reprise après crash d'un moteur ne touche pas les autres (ADR 0010).
 * Le Kotlin porte l'étage 2 par défaut (ADR 0011, lot L9) ; `--no-k2`
 * l'assemble nu. C'est la distribution recommandée des éditeurs
 * généralistes.
 */
public fun main(args: Array<String>) {
    LanceurServeur.lancer(args, "forge-lsp", ::composerMoteurs)
}

/** L'assemblage selon les options (miroir de ServeurKotlin, testé là-bas). */
public fun composerMoteurs(options: ServerOptions): Map<String, () -> LanguageEngine> =
    if (options.noK2) {
        mapOf(
            "java" to { EngineJava() },
            "kotlin" to { EngineKotlin() },
            "xml" to { EngineXml() },
        )
    } else {
        mapOf(
            "java" to { EngineJava() },
            "kotlin" to {
                EngineKotlinK2(
                    EngineKotlin(),
                    K2Options.depuisServeur(options.maxHeapMb, options.lowMemory),
                )
            },
            "xml" to { EngineXml() },
        )
    }
