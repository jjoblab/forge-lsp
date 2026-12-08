package jo.forge.lsp.server.kotlin

import jo.forge.lsp.core.LanguageEngine
import jo.forge.lsp.core.ServerOptions
import jo.forge.lsp.engine.kotlin.adapter.EngineKotlin
import jo.forge.lsp.engine.kotlin.k2.adapter.EngineKotlinK2
import jo.forge.lsp.engine.kotlin.k2.K2Options
import jo.forge.lsp.server.common.LanceurServeur

/**
 * Le point d'entrée du serveur de langage Kotlin (`forge-lsp-kotlin`) :
 * le moteur Kotlin étage 1 (grammaire vendorée, ADR 0009) ENVELOPPÉ par
 * l'étage 2 (ADR 0011, lot L9) — le compilateur K2 consulté en
 * sous-processus à la sauvegarde, son budget dérivé des options — sur
 * le socle commun des lanceurs. `--no-k2` assemble l'étage 1 NU.
 */
public fun main(args: Array<String>) {
    LanceurServeur.lancer(args, "forge-lsp-kotlin", ::composerMoteurs)
}

/**
 * L'assemblage selon les options (testé) : l'étage 2 est le DÉFAUT —
 * le compilateur voyage dans la distribution (lib/), il ne se charge
 * qu'au sous-processus ; `--no-k2` est la porte de sortie honnête
 * (mission §7.4 : « l'étage 2 est désactivable »).
 */
public fun composerMoteurs(options: ServerOptions): Map<String, () -> LanguageEngine> =
    if (options.noK2) {
        mapOf("kotlin" to { EngineKotlin() })
    } else {
        mapOf(
            "kotlin" to {
                EngineKotlinK2(
                    EngineKotlin(),
                    K2Options.depuisServeur(options.maxHeapMb, options.lowMemory),
                )
            },
        )
    }
