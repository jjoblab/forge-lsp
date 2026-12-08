// server-xml — forge-lsp (ADR 0001, lot L5).
// L'ASSEMBLAGE du serveur XML : engine-xml (moteur + adaptateur), les
// fournisseurs, lsp-core. Le moteur XML est PUR Kotlin sans dépendance
// (aucun compagnon binaire à embarquer, contrairement à server-java).
dependencies {
    api(project(":engine-xml"))
    implementation(project(":server-common"))
    implementation(project(":provider-api")); implementation(project(":lsp-core")); implementation(project(":workspace-model"))

    // ADR 0007 : les tests d'assemblage utilisent le harnais du module testing
    // (le vrai filage JSON-RPC en processus) autour du serveur assemblé.
    testImplementation(project(":testing"))
}
