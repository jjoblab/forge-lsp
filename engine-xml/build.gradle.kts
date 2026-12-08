// engine-xml — forge-lsp (ADR 0001, lot L5).
// Le moteur XML : reprise du moteur de code-lsp (lsp-xml/moteur, :xml —
// la spécification de comportement est sa suite de tests, §3 du prompt),
// RENOMMÉ jo.forge.lsp.engine.xml, SANS le lanceur (launcher/ : server-xml,
// L8) ni la couche protocole (server/XmlLanguageServer : remplacée par
// l'adaptateur adapter/, ADR 0007 — même chirurgie que ServiceDocumentsJava
// en L4). Le moteur est pur Kotlin SANS dépendance (parseur écrit main :
// comportement identique JVM/ART).
//
// Tests : la suite de code-lsp :xml est JUnit 4 (org.junit.Test, règles
// TemporaryFolder) — elle tourne sur la plateforme JUnit 5 du dépôt par
// l'ENGINE VINTAGE, SANS AUCUNE modification des tests (la fidélité du
// portage prime sur la conversion mécanique ; miroir du choix de code-lsp).
dependencies {
    api(project(":lsp-core"))
    implementation(project(":workspace-model"))

    // Suite JUnit 4 portée telle quelle (26 fichiers, @Rule TemporaryFolder).
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:5.11.4")
}

tasks.withType<Test>().configureEach {
    // Corpus LayoutLib (dépôt frère de code-lsp, LSP_XML §7) : absent du
    // bac forge-lsp → la suite S'AUTO-SKIP honnêtement (patron d'origine
    // conservé) ; `-Dcorpus.racine=…` force la racine si on la fournit.
    System.getProperty("corpus.racine")
        ?.let { systemProperty("corpus.racine", it) }
}
