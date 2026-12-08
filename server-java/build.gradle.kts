// server-java — forge-lsp (ADR 0001).
// L'ASSEMBLAGE du serveur Java : engine-java (moteur + adaptateur), les
// fournisseurs, lsp-core — et le COMPAGNON ECJ à l'exécution (D2, ADR 0007) :
// engine-java consomme ecj-art en compileOnly (comme le moteur de code-lsp,
// ADR 0005 — « l'hôte fournit le jar »), c'est le SERVEUR qui embarque le
// binaire dans sa distribution (jar « fat », §9 du prompt — miroir du
// jarLanceur de code-lsp qui posait lib/ecj-3.40.0-art.jar).
dependencies {
    api(project(":engine-java"))
    implementation(project(":server-common"))
    implementation(project(":provider-api")); implementation(project(":lsp-core")); implementation(project(":workspace-model"))

    // Le compagnon ECJ patché (binaire Forge, D2) : runtimeOnly — le CODE du
    // serveur ne référence jamais les classes ECJ, seule l'exécution du
    // moteur les charge ; testImplementation car les tests d'assemblage
    // exécutent le moteur pour de vrai.
    runtimeOnly("com.github.jjoblab.forge:ecj-art:3.40.0-1")
    testImplementation("com.github.jjoblab.forge:ecj-art:3.40.0-1")

    // ADR 0007 : les tests d'assemblage utilisent le harnais du module testing
    // (le vrai filage JSON-RPC en processus) autour du serveur assemblé.
    testImplementation(project(":testing"))
}
