package jo.forge.lsp.server.kotlin

import jo.forge.lsp.engine.kotlin.adapter.EngineKotlin
import jo.forge.lsp.server.common.LanceurServeur

/**
 * Le point d'entrée du serveur de langage Kotlin (`forge-lsp-kotlin`,
 * lot L8) : le moteur Kotlin étage 1 (grammaire vendorée, ADR 0009) sur
 * le socle commun des lanceurs — découverte des fournisseurs, transports,
 * reprise après crash. L'étage 2 (K2) reste optionnel (lot L9).
 */
public fun main(args: Array<String>) {
    LanceurServeur.lancer(args, "forge-lsp-kotlin", mapOf("kotlin" to { EngineKotlin() }))
}
