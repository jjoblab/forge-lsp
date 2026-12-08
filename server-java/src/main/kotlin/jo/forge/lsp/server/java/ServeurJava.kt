package jo.forge.lsp.server.java

import jo.forge.lsp.engine.java.adapter.EngineJava
import jo.forge.lsp.server.common.LanceurServeur

/**
 * Le point d'entrée du serveur de langage Java (`forge-lsp-java`, lot L8) :
 * le moteur Java (ECJ patché par ecj-art, ADR 0007) sur le socle commun
 * des lanceurs — découverte des fournisseurs, transports, reprise après
 * crash. Le compagnon ECJ est embarqué dans la distribution (runtimeOnly).
 */
public fun main(args: Array<String>) {
    LanceurServeur.lancer(args, "forge-lsp-java", mapOf("java" to { EngineJava() }))
}
