// engine-java — forge-lsp (ADR 0001, lot L4).
// Le moteur Java : reprise du moteur de code-lsp (lsp-java/moteur, :java —
// la spécification de comportement est sa suite de tests, §3 du prompt),
// RENOMMÉ jo.forge.lsp.engine.java, SANS la couche protocole (protocol/ :
// le protocole vit dans lsp-core, ADR 0004) ni le lanceur (launcher/ :
// server-java, L8) — la colle est réécrite (EngineJava + adaptateur).
//
// ecj-art (D2) : la SEULE dépendance entrante issue de Forge, en BINAIRE
// (jo.forge:ecj-art — binaire issu de la partie I-A, tag 3.40.0-1 du
// dépôt forge, servi par sa branche maven ; l'ère JitPack com.github.*
// prend fin — code-lsp n'est plus maintenue, le module vit en propre). compileOnly en production (l'assemblage
// server-java fournit le jar, comme l'hôte de code-lsp fournissait le
// compagnon ecj) ; testImplementation pour la suite (les tests consomment
// le jar patché — fiche 013 du cahier de code-lsp).
dependencies {
    api(project(":lsp-core"))
    implementation(project(":workspace-model"))

    // ECJ 3.40.0 patché pour ART (classes org.eclipse.jdt.* + shims
    // jo.forge.ecjart.compat embarqués). EPL-2.0 : jamais de code ECJ
    // repris ici, uniquement le BINAIRE — obligations NOTICE du jar.
    compileOnly("jo.forge:ecj-art:3.40.0-1")
    testImplementation("jo.forge:ecj-art:3.40.0-1")

    // JUnit 5 (les tests de cohérence portés utilisent les hypothèses
    // jupiter ; kotlin-test est ajouté par le build racine).
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
}
