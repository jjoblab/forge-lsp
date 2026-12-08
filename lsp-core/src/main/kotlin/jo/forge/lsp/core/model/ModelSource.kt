package jo.forge.lsp.core.model

/**
 * La source de modèle injectée dans lsp-core (ADR 0005) : lsp-core ne
 * dépend d'AUCUN fournisseur (règles ADR 0001) — il consomme cette
 * interface neutre. Les adaptateurs (fournisseur `provider-*` → source)
 * vivront dans les modules `server-*` (lot L8) ; les tests injectent des
 * sources scriptées.
 */
public interface ModelSource {

    /** Description lisible (« .forge/workspace.json sous /x ») — journaux et statut. */
    public val description: String

    /** Charge le modèle maintenant. Jamais de travail long : appelé au démarrage et au rechargement. */
    public fun initialLoad(): LoadedModel

    /**
     * État de fraîcheur de l'instantané courant. L'algorithme d'empreinte
     * des fichiers de build appartient au FOURNISSEUR (lui seul sait
     * quels fichiers il a hachés) — le serveur se contente d'annoncer.
     */
    public fun freshness(snapshot: WorkspaceSnapshot): Freshness = Freshness.UNKNOWN

    /**
     * Surveille la source et appelle [onChange] à chaque changement de
     * modèle (fichier réécrit, modèle périmé…). Le rappel peut venir de
     * n'importe quel fil : le serveur l'amortit et l'applique sur son
     * propre ordonnanceur.
     */
    public fun startWatching(onChange: () -> Unit)

    /** Arrête la surveillance (arrêt propre du serveur). */
    public fun stop()

    /**
     * Le modèle annoncé PAR LE CLIENT (`initializationOptions.workspaceModel`
     * — chemin ou contenu), capté à initialize. No-op par défaut : une
     * source qui n'écoute pas le client garde sa chaîne de découverte.
     * Une source qui l'écoute fait PRIMER cette annonce sur sa découverte
     * (la volonté explicite du client, comme --workspace prime sur rootUri).
     */
    public fun onClientModel(chemin: java.nio.file.Path?, contenu: String?) {}
}
