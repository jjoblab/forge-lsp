package jo.forge.lsp.server.common

import java.nio.file.Path
import jo.forge.lsp.provider.ModelProvider
import jo.forge.lsp.provider.file.FileModelProvider
import jo.forge.lsp.provider.static.Conventions
import jo.forge.lsp.provider.static.StaticModelProvider

/**
 * La découverte du modèle d'un espace de travail (§6, lot L8) : la chaîne
 * de priorités du prompt, tenue par les FOURNISSEURS eux-mêmes —
 *
 * 1. `file` (priorité 100) : `.forge/workspace.json`, écrit par Forge
 *    (partie I-B), par le script Gradle (L7) ou par tout autre outil ;
 * 2. `static` (priorité 50) : `.forge-lsp.json`, écrit à la main
 *    (assouplissements signalés en notes) ;
 * 3. `conventions` : sans fichier, racines standard et mode LIMITÉ
 *    ANNONCÉ — ou rien si le répertoire ne ressemble à aucun code.
 *
 * Les fournisseurs sont triés par priorité DÉCROISSANTE : le premier qui
 * VOIT un modèle gagne — jamais de fusion, jamais de silence (le
 * fournisseur écarté est nommé dans la description).
 */
public object DecouverteModeles {

    /** Les fournisseurs embarqués par les serveurs, par priorité décroissante. */
    public val FOURNISSEURS: List<ModelProvider> =
        listOf(FileModelProvider(), StaticModelProvider()).sortedByDescending { it.priority }

    /** Ce que la découverte a trouvé sous une racine. */
    public sealed interface Decouverte {

        /** La racine explorée (absolute). */
        public val racine: Path

        /** La description lisible (journaux, statut du serveur). */
        public val description: String

        /** Un modèle vu par un fournisseur (fichier Forge ou écrit à la main). */
        public data class Fournisseur(
            override val racine: Path,
            /** Le fournisseur qui a découvert (chargement + surveillance). */
            public val fournisseur: ModelProvider,
            /** Le modèle découvert (fichier + racine). */
            public val modele: jo.forge.lsp.provider.DiscoveredModel,
        ) : Decouverte {
            override val description: String get() = modele.description
        }

        /** Pas de fichier : les conventions ont reconnu du code (mode limité). */
        public data class ConventionsDetectees(
            override val racine: Path,
            /** La détection par conventions (modèle dégradé + problèmes). */
            public val detection: Conventions.Detection,
        ) : Decouverte {
            override val description: String get() = "conventions sous $racine"
        }

        /** Rien : aucun fichier, aucune convention — mode limité assumé. */
        public data class AucunModele(override val racine: Path) : Decouverte {
            override val description: String get() = "aucun modèle sous $racine (mode limité)"
        }
    }

    /**
     * Découvre la source du modèle sous [racine].
     *
     * La découverte est VOLONTAIREMENT sans cache : deux vérifications
     * d'existence valent mieux qu'un modèle fantôme si le fichier est
     * supprimé entre deux chargements (la surveillance relaie de toute
     * façon chaque réécriture).
     */
    public fun decouvrir(racine: Path): Decouverte {
        val absolue = racine.toAbsolutePath().normalize()
        for (fournisseur in FOURNISSEURS) {
            val vu = fournisseur.discover(absolue)
            if (vu != null) return Decouverte.Fournisseur(absolue, fournisseur, vu)
        }
        Conventions.detect(absolue)?.let { return Decouverte.ConventionsDetectees(absolue, it) }
        return Decouverte.AucunModele(absolue)
    }
}
