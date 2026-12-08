// server-all — forge-lsp (ADR 0001).
dependencies {
api(project(":engine-java")); api(project(":engine-kotlin")); api(project(":engine-xml"))
implementation(project(":server-common"))
implementation(project(":provider-api")); implementation(project(":lsp-core")); implementation(project(":workspace-model"))
}
