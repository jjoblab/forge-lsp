package jo.forge.lsp.core.model

import jo.forge.lsp.model.ValidationProblem
import jo.forge.lsp.model.WorkspaceModel

/**
 * Un instantané IMMUABLE du modèle d'espace de travail (prompt §4.3) :
 * remplacé atomiquement quand le fournisseur signale un changement, jamais
 * muté sur place. Les moteurs et les requêtes capturent une référence et
 * travaillent dessus sans verrou.
 */
public data class WorkspaceSnapshot(
    /** Le modèle complet, ou null en mode sans modèle si même les conventions ont échoué. */
    public val model: WorkspaceModel?,
    /** Les problèmes de lecture/validation (avertissements et notes surtout). */
    public val problems: List<ValidationProblem>,
    /** D'où vient cet instantané (« .forge/workspace.json », « conventions »…). */
    public val origin: String,
    /** Vrai quand le serveur fonctionne en mode dégradé annoncé (sans modèle, ou modèle partiel). */
    public val degraded: Boolean,
    /** Numéro d'ordre : 1 pour le premier chargement, +1 à chaque remplacement. */
    public val generation: Int,
) {
    /** Les ids des modules de l'instantané (vide sans modèle). */
    public val moduleIds: List<String>
        get() = model?.modules?.map { it.id } ?: emptyList()
}

/** Le résultat d'un chargement de modèle par une source. */
public data class LoadedModel(
    public val model: WorkspaceModel?,
    public val problems: List<ValidationProblem>,
    public val origin: String,
    public val degraded: Boolean,
)

/** L'état de fraîcheur du modèle (§5.3 : « modèle périmé » annoncé, jamais fatal). */
public data class Freshness(
    /** Vrai si l'empreinte des fichiers de build correspond à celle du modèle. */
    public val upToDate: Boolean,
    /** L'empreinte attendue (celle du modèle), si connue. */
    public val expectedHash: String?,
    /** L'empreinte recalculée par le fournisseur, si calculable. */
    public val computedHash: String?,
) {
    public companion object {
        /** Fraîcheur inconnue : pas d'empreinte dans le modèle, aucun fichier de build suivi. */
        public val UNKNOWN: Freshness = Freshness(upToDate = true, expectedHash = null, computedHash = null)
    }
}
