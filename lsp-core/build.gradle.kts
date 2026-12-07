// lsp-core — forge-lsp (ADR 0001, lot L2).
// Le socle serveur : protocole (lsp4j, ADR 0004), cycle de vie, documents
// incrémentaux UTF-16, annulation, ordonnanceur priorisé, journal, budget
// mémoire, API d'index, gestionnaire de modèle (source neutre, ADR 0005).
dependencies {
    api(project(":workspace-model"))
    // ADR 0004 : lsp4j en `api` — les server-* assemblent avec les types du
    // protocole ; les MOTEURS ne le voient jamais (ils consomment le SPI
    // de lsp-core, vérifié par checkArchitecture).
    api("org.eclipse.lsp4j:org.eclipse.lsp4j:0.21.2")
}
