// server-common — forge-lsp (ADR 0001, amendé par l'ADR 0010, lot L8).
// LE socle partagé des lanceurs : la découverte des fournisseurs
// (fichier > statique > conventions), l'adaptateur ModelSource et la
// ligne de commande commune — chaque server-* n'apporte que SES moteurs
// et un main() de trois lignes. Aucune logique métier ici.
dependencies {
    api(project(":lsp-core"))
    implementation(project(":provider-api"))
    implementation(project(":provider-file"))
    implementation(project(":provider-static"))
    implementation(project(":workspace-model"))
}
