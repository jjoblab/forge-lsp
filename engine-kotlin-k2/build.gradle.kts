// engine-kotlin-k2 — forge-lsp (ADR 0001, lot L9 — ADR 0011).
// L'étage 2 Kotlin : l'oracle K2 en SOUS-PROCESSUS (le compilateur
// VÉRITABLE) servi par le DÉCORATEUR LanguageEngine qui enveloppe
// l'étage 1 (construction par INJECTION — aucune dépendance de code
// vers engine-kotlin : la table ADR 0001 l'interdit et l'assembleur
// server-kotlin porte le lien).
//
// Le compilateur voyage en runtimeOnly : ses classes ne sont JAMAIS
// chargées par le serveur (l'ancre est lue SANS initialisation —
// CodeSource seulement) ; le jar alimente le SOUS-PROCESSUS et la
// distribution (lib/ du jar lanceur, ADR 0011). Le pack ART l'EXCLUT
// (55 Mo à dexer : l'hôte Android le provisionne séparément —
// docs/limites.md).
dependencies {
    api(project(":lsp-core"))
    implementation(project(":workspace-model"))

    // Le compilateur du sous-processus (mission §7.4) — la version de la
    // chaîne d'outils du dépôt (ADR 0009 : 2.2.10). runtimeOnly : le
    // serveur ne compile JAMAIS contre lui, il le LOCALISE.
    runtimeOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.2.10")

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
}
