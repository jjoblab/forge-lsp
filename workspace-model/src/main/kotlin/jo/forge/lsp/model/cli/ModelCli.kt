package jo.forge.lsp.model.cli

import jo.forge.lsp.model.ModelIo
import jo.forge.lsp.model.Severity
import java.nio.file.Path
import kotlin.io.path.absolutePathString

/**
 * Commande `forge-lsp model validate <fichier>` (livrable du lot L1).
 *
 * Sorties :
 * - 0 : le modèle est valide (les avertissements et notes sont listés) ;
 * - 1 : le modèle est refusé (erreurs de validation listées) ;
 * - 2 : usage incorrect ou fichier illisible.
 */
public object ModelCli {

    /** Point d'entrée (séparable en test : sortie et code capturables). */
    @JvmStatic
    public fun main(args: Array<String>) {
        System.exit(execute(args, System.out, System.err))
    }

    /** Exécute la commande ; renvoie le code de sortie. */
    public fun execute(args: Array<String>, out: Appendable, err: Appendable): Int {
        if (args.isEmpty()) {
            err.append(usage())
            return 2
        }
        return when (args[0]) {
            "model" -> sousCommandeModel(args.drop(1), out, err)
            "--aide", "aide" -> {
                out.append(usage())
                0
            }
            else -> {
                err.append("sous-commande inconnue « ${args[0]} »\n").append(usage())
                2
            }
        }
    }

    private fun sousCommandeModel(args: List<String>, out: Appendable, err: Appendable): Int {
        if (args.isEmpty()) {
            err.append(usageModel())
            return 2
        }
        return when (args[0]) {
            "validate" -> {
                if (args.size != 2) {
                    err.append("un argument attendu : le fichier de modèle\n").append(usageModel())
                    return 2
                }
                valider(Path.of(args[1]), out)
            }
            else -> {
                err.append("sous-commande « model » inconnue pour « ${args[0]} »\n").append(usageModel())
                2
            }
        }
    }

    private fun valider(file: Path, out: Appendable): Int {
        // Fichier illisible = usage (2), pas validation (1) : on distingue
        // « le modèle est mauvais » de « on n'a pas pu le lire ».
        if (!java.nio.file.Files.isReadable(file)) {
            out.append("illisible ${file.absolutePathString()} : fichier absent ou non lisible\n")
            return 2
        }
        val result = ModelIo.read(file)
        when {
            result.errors.isNotEmpty() -> {
                out.append("INVALIDE  ${file.absolutePathString()}\n")
                result.problems.sortedBy { it.pointer }.forEach { out.append(ligne(it)) }
                out.append("${result.errors.size} erreur(s) — le modèle est refusé\n")
                return 1
            }
            else -> {
                out.append("valide    ${file.absolutePathString()}\n")
                val model = result.model
                out.append("  schéma ${model!!.schemaVersion} — ${model.modules.size} module(s), racine ${model.workspaceRoot}\n")
                result.problems.sortedBy { it.pointer }.forEach { out.append(ligne(it)) }
                out.append(
                    "0 erreur, ${result.warnings.size} avertissement(s), ${result.notes.size} note(s)\n"
                )
                return 0
            }
        }
    }

    private fun ligne(problem: jo.forge.lsp.model.ValidationProblem): String {
        val gravite = when (problem.severity) {
            Severity.ERROR -> "ERREUR"
            Severity.WARNING -> "AVERTISSEMENT"
            Severity.NOTE -> "NOTE"
        }
        return "  [$gravite] ${problem.pointer} — ${problem.message}\n"
    }

    private fun usage(): String =
        """forge-lsp — serveurs LSP Java, Kotlin et XML indépendants
Usage :
  forge-lsp model validate <fichier>   valide un modèle d'espace de travail
  forge-lsp aide                       cette aide
"""

    private fun usageModel(): String =
        """Usage :
  forge-lsp model validate <fichier>
     Sortie 0 : modèle valide (avertissements listés).
     Sortie 1 : modèle refusé (erreurs listées, avec pointeur JSON).
     Sortie 2 : usage incorrect ou fichier illisible.
"""
}
