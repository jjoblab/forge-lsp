package jo.forge.lsp.provider

import java.nio.file.Path
import jo.forge.lsp.model.ModelLoadResult

/**
 * Le SPI « fournisseur de modèle » (§4.1, §6) : découvre, charge et
 * surveille un modèle d'espace de travail pour une racine donnée.
 *
 * Les fournisseurs ne dépendent d'AUCUN moteur (règles ADR 0001) — ce sont
 * les modules `server-*` (L8) qui assemblent fournisseur → serveur via
 * l'adaptateur `ModelSource` (ADR 0005). Ordre de découverte : la plus
 * HAUTE priorité gagne (Forge `.forge/workspace.json` avant le fichier à
 * la main, avant les conventions).
 */
public interface ModelProvider {

    /** L'identifiant du fournisseur (« file », « static », « gradle »…). */
    public val id: String

    /** La priorité de découverte (plus haut = examiné d'abord). */
    public val priority: Int

    /** Cherche un modèle sous [root] ; null si ce fournisseur n'en voit pas. */
    public fun discover(root: Path): DiscoveredModel?

    /** Charge le modèle découvert (validation complète par workspace-model). */
    public fun load(discovered: DiscoveredModel): ProviderResult

    /**
     * Surveille la source découverte et appelle [onChange] à chaque
     * changement (fichier réécrit, supprimé…). Retourne une ressource
     * fermable ; le rappel peut venir de n'importe quel fil.
     */
    public fun watch(discovered: DiscoveredModel, onChange: () -> Unit): AutoCloseable

    /**
     * Les fichiers de build dont l'empreinte conditionne la fraîcheur du
     * modèle (seuls ceux qui existent) ; vide = fraîcheur non suivie.
     */
    public fun buildFiles(root: Path): List<Path> = emptyList()
}

/** Un modèle découvert par un fournisseur. */
public data class DiscoveredModel(
    /** Le fournisseur qui a découvert ([ModelProvider.id]). */
    public val provider: String,
    /** La racine de l'espace de travail. */
    public val root: Path,
    /** Le fichier de modèle ; null pour les conventions (mode sans fichier). */
    public val file: Path?,
) {
    /** Description lisible (journaux, statut du serveur). */
    public val description: String
        get() = file?.toString() ?: "conventions sous $root"
}

/** Le chargement d'un modèle par un fournisseur. */
public data class ProviderResult(
    /** Le résultat de lecture/validation de workspace-model. */
    public val result: ModelLoadResult,
    /** D'où vient le modèle (« .forge/workspace.json »…). */
    public val origin: String,
    /** Vrai quand le serveur doit annoncer un mode limité (pas de modèle exploitable). */
    public val degraded: Boolean,
) {
    public companion object {
        /** Un modèle chargé et valide. */
        public fun of(result: ModelLoadResult, origin: String): ProviderResult =
            ProviderResult(result, origin, degraded = result.model == null)
    }
}
