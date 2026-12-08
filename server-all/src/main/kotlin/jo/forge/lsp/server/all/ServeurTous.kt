package jo.forge.lsp.server.all

import jo.forge.lsp.engine.java.adapter.EngineJava
import jo.forge.lsp.engine.kotlin.adapter.EngineKotlin
import jo.forge.lsp.engine.xml.adapter.EngineXml
import jo.forge.lsp.server.common.LanceurServeur

/**
 * Le point d'entrée du serveur TROIS LANGAGES (`forge-lsp`, lot L8) :
 * Java, Kotlin et XML dans le même processus, chacun avec sa fabrique —
 * la reprise après crash d'un moteur ne touche pas les autres (ADR 0010).
 * C'est la distribution recommandée des éditeurs généralistes.
 */
public fun main(args: Array<String>) {
    LanceurServeur.lancer(
        args,
        "forge-lsp",
        mapOf(
            "java" to { EngineJava() },
            "kotlin" to { EngineKotlin() },
            "xml" to { EngineXml() },
        ),
    )
}
