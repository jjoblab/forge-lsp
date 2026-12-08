package jo.forge.lsp.engine.java

/**
 * Rôle et périmètre du module : voir docs/INDEX.md et l'ADR 0001.
 *
 * Lot L4 : le moteur Java — reprise du moteur de code-lsp (`lsp-java/moteur`,
 * `jo.forge.lsp.engine.java`) sur la base ECJ patché `ecj-art` (binaire,
 * partie I-A) ; la couche protocole vit dans lsp-core (ADR 0004).
 */
public object ModuleInfo {
    /** Le nom du module, pour les journaux et les tests d'architecture. */
    public const val NAME: String = "engine-java"
}
