// server-xml — forge-lsp (ADR 0001).
dependencies {
api(project(":engine-xml"))
implementation(project(":provider-api")); implementation(project(":lsp-core")); implementation(project(":workspace-model"))
}
