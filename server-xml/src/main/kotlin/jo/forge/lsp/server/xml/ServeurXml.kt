package jo.forge.lsp.server.xml

import jo.forge.lsp.engine.xml.adapter.EngineXml
import jo.forge.lsp.server.common.LanceurServeur

/**
 * Le point d'entrée du serveur de langage XML (`forge-lsp-xml`, lot L8) :
 * le moteur XML générique + Android (ADR 0008) sur le socle commun des
 * lanceurs — découverte des fournisseurs, transports, reprise après
 * crash.
 */
public fun main(args: Array<String>) {
    LanceurServeur.lancer(args, "forge-lsp-xml", mapOf("xml" to { EngineXml() }))
}
