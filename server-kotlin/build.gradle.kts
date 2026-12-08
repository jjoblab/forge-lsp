// server-kotlin — forge-lsp (ADR 0001, lot L6).
// L'ASSEMBLAGE du serveur Kotlin : engine-kotlin (moteur + grammaire
// vendorée + adaptateur), les fournisseurs, lsp-core. Le moteur embarque
// sa grammaire (source set vendor du module moteur) — aucun compagnon
// binaire externe (contrairement à server-java/ecj-art).
dependencies {
    api(project(":engine-kotlin"))
    implementation(project(":provider-api")); implementation(project(":lsp-core")); implementation(project(":workspace-model"))

    // ADR 0007 : les tests d'assemblage utilisent le harnais du module testing
    // (le vrai filage JSON-RPC en processus) autour du serveur assemblé.
    testImplementation(project(":testing"))
}
