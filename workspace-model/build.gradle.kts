// workspace-model — forge-lsp (ADR 0001, lot L1).
// Le contrat neutre : schéma JSON (référence vendorable à la racine du dépôt,
// embarquée ici en RESSOURCE) + bibliothèque de lecture/validation/écriture.
// Ne dépend de RIEN sauf une bibliothèque JSON (ADR 0002 :
// kotlinx-serialization-json en mode DOM, sans codegen ni réflexion).
plugins {
    application
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.9.0")
    testImplementation("com.networknt:json-schema-validator:1.5.9")
}

// Le schéma canonique vit dans schemas/ à la racine du dépôt (URL stable pour
// le vendorage par Forge, I-B) ; il rejoint le jar en ressource racine pour
// que les outils et les tests le chargent depuis le classpath.
sourceSets.main {
    resources.srcDir(rootProject.layout.projectDirectory.dir("schemas"))
}

// Le pont de régénération des golden (motif forge) : la propriété de la JVM
// de build traverse vers la JVM de test.
tasks.withType<Test>().configureEach {
    systemProperty("forgeLsp.golden.regenerate", System.getProperty("forgeLsp.golden.regenerate") ?: "false")
}

// Même discipline que le build racine : l'extension est configurée par son
// TYPE (les accesseurs générés ne sont pas disponibles hors plugins {}).
configure<org.gradle.api.plugins.JavaApplication> {
    mainClass.set("jo.forge.lsp.model.cli.ModelCli")
    applicationName = "forge-lsp"
    // La distribution CLI est un livrable PROVISOIRE du lot L1 : le vrai
    // point d'entrée `forge-lsp` (serveur multi-langage, lot L8) la remplacera.
    applicationDefaultJvmArgs = listOf("-Xmx256m")
}
