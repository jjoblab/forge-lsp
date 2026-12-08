package jo.forge.lsp.engine.kotlin.k2

/**
 * Rôle et périmètre du module : l'étage 2 Kotlin (lot L9, ADR 0011) —
 * le compilateur K2 VÉRITABLE consulté en sous-processus à la
 * sauvegarde, assemblé AU-DESSUS du moteur étage 1 par le décorateur
 * [EngineKotlinK2]. Voir docs/adr/0011 et docs/INDEX.md.
 */
public object ModuleInfo {
    /** Le nom du module, pour les journaux et les tests d'architecture. */
    public const val NAME: String = "engine-kotlin-k2"
}
