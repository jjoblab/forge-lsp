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

// ------------------------------------------------------------------
// LA DISTRIBUTION (lot L8, ADR 0010) — miroir du jarLanceur de code-lsp :
// un jar lanceur (Main-Class + Class-Path vers lib/) dans une distribution
// bin/ + lib/ + LISEZMOI + licences, archivée en zip publiable.
val nomServeur = "forge-lsp-java"
val classePrincipale = "jo.forge.lsp.server.java.ServeurJavaKt"

// Le Class-Path du manifeste suit les jars de lib/ (résolu paresseusement).
val nomsJarsLib = provider {
    configurations.runtimeClasspath.get().filter { it.isFile }
        .distinctBy { it.name }
        .joinToString(" ") { it.name }
}

val jarLanceur = tasks.register<Jar>("jarLanceur") {
    group = "distribution"
    description = "Jar autonome du serveur forge-lsp-java : assemblage + lanceur CLI (manifeste Main-Class + Class-Path vers lib/)."
    archiveFileName.set("$nomServeur.jar")
    destinationDirectory.set(layout.buildDirectory.dir("jar-lanceur"))
    dependsOn(tasks.jar)
    // Contenu EXACT de l'artefact du module (source de vérité unique) —
    // son manifeste est remplacé par celui du lanceur ci-dessous.
    from(zipTree(tasks.jar.get().archiveFile.get().asFile)) {
        exclude("META-INF/MANIFEST.MF")
    }
    manifest {
        attributes(
            "Main-Class" to classePrincipale,
            "Implementation-Title" to nomServeur,
            "Implementation-Version" to project.version.toString(),
        )
    }
    inputs.property("libClassPath", nomsJarsLib)
    doFirst {
        manifest.attributes(mapOf("Class-Path" to nomsJarsLib.get()))
    }
}

val dossierDistribution = layout.buildDirectory.dir("distribution/$nomServeur")

val preparerDistribution = tasks.register<Sync>("preparerDistribution") {
    group = "distribution"
    description = "Assemble le dossier de distribution forge-lsp-java (bin/, lib/, LISEZMOI, licences) — fumée incluse."
    into(dossierDistribution)
    into("lib") {
        from(jarLanceur)
        from(configurations.runtimeClasspath)
    }
    into("bin") {
        from("src/distribution/bin")
        // Exécutable pour tous (0755) : le .sh en a BESOIN — la copie
        // Gradle ne préserve PAS le bit du dépôt.
        filePermissions { unix("rwxr-xr-x") }
    }
    from("src/distribution/LISEZMOI.md")
    from(rootProject.file("LICENSE"))
    from(rootProject.file("NOTICE"))
}

tasks.register<Zip>("distribuer") {
    group = "distribution"
    description = "Archive la distribution autonome forge-lsp-java (build/distributions/forge-lsp-java-<version>.zip, publiable en release)."
    dependsOn(preparerDistribution)
    archiveFileName.set("$nomServeur-${project.version}.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    from(dossierDistribution)
}

// La distribution est un LIVRABLE de premier rang : le cycle assemble la
// produit (CI incluse — build = assemble + check).
tasks.assemble {
    dependsOn(tasks.named("distribuer"))
}

// La FUMÉE (FumeeDistributionTest) exige le dossier DÉPLOYÉ : la suite
// standard construit la distribution d'abord. L'auto-skip honnête du test
// reste la porte de sortie d'une exécution sans build (IDE).
tasks.test {
    dependsOn(preparerDistribution)
    systemProperty("launcher.distribution", dossierDistribution.get().asFile.absolutePath)
}
