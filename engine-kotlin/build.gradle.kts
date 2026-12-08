import org.jetbrains.kotlin.gradle.dsl.ExplicitApiMode
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

// engine-kotlin — forge-lsp (ADR 0001, lot L6 — étage 1).
// Le moteur Kotlin : reprise du moteur de code-lsp (lsp-kotlin/moteur, :kotlin
// — la spécification de comportement est sa suite de tests, §3 du prompt),
// RENOMMÉ jo.forge.lsp.engine.kotlin, SANS le lanceur (launcher/ : server-kotlin,
// L8) ni la couche protocole (protocol/ServerLanguageKotlin : remplacée par
// l'adaptateur adapter/, ADR 0007/0009 — même chirurgie que L4/L5 ; les 4
// fichiers AUXILIAIRES de protocol/ sont repris dans adapter/).
//
// La GRAMMAIRE vendorée (src/main/vendor — org.jetbrains.kotlin.kmp.*, tag
// amont v2.3.0, Apache-2.0, octet pour octet) : compilation SÉPARÉE avec
// EXEMPTION explicitApi (miroir exact du build :kotlin de code-lsp, ADR
// 0121/0009 — les sources amont n'utilisent pas les modificateurs de
// visibilité explicites). Le build RACINE pose explicitApi() sur
// l'extension : la tâche compileVendorKotlin la désactive LOCALEMENT.
//
// JDK 17 PARTOUT (toolchain racine) : la garde de l'incident List.removeLast
// (code-lsp, 30/10) est préservée — la grammaire compile ET teste sous 17.
// ---------------------------------------------------------------------------
// La grammaire vendorée : compilation séparée (exemption explicitApi).
// ---------------------------------------------------------------------------
val grammaireVendor = sourceSets.create("vendor") {
    kotlin.srcDir("src/main/vendor")
}

sourceSets.named("main") {
    // Le moteur voit la grammaire vendorée au classpath de compilation.
    compileClasspath += grammaireVendor.output
    runtimeClasspath += grammaireVendor.output
}

sourceSets.named("test") {
    compileClasspath += grammaireVendor.output
    runtimeClasspath += grammaireVendor.output
}

dependencies {
    api(project(":lsp-core"))
    implementation(project(":workspace-model"))

    // La pile de parsing (étage 0) : syntax-api (intellij-dependencies,
    // épinglée par le tag amont v2.3.0 de la grammaire vendorée — dépôt
    // cache-redirector déclaré dans settings.gradle.kts) + annotations en
    // portée vendor (le POM de syntax-api ne la porte qu'en runtime).
    implementation("org.jetbrains:syntax-api:0.3.340")
    "vendorImplementation"("org.jetbrains:syntax-api:0.3.340")
    "vendorImplementation"("org.jetbrains:annotations:26.0.2")

    // Décodage @Metadata des jars du classpath (ADR 0108 de code-lsp) —
    // épinglée à la chaîne d'outils (Kotlin 2.2.10, ADR 0121).
    implementation("org.jetbrains.kotlin:kotlin-metadata-jvm:2.2.10")

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")

    // ── Corpus de test (jars RÉELS du classpath, ancrés par classe) ────
    testImplementation("com.google.android:android:4.1.1.4")
    testImplementation("org.jetbrains.kotlinx:kotlinx-datetime-jvm:0.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.9.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0")
    // L'oracle K2 du banc de fidélité (sous-processus — test seul).
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.2.10")
}

// L'exemption : le build racine pose explicitApi() sur l'EXTENSION (toutes
// les compilations) — la tâche vendor la désactive (les sources amont ne
// portent pas les modificateurs explicites, miroir du build :kotlin).
tasks.named<KotlinCompile>("compileVendorKotlin") {
    compilerOptions {
        explicitApiMode.set(ExplicitApiMode.Disabled)
    }
}

// Le jar embarque la grammaire vendorée (pack UN et indivisible, ADR 0101
// de code-lsp) ET les notices du vendoring (Apache-2.0 : la licence
// accompagne la redistribution — miroir META-INF/vendor-kotlin).
tasks.jar {
    from(grammaireVendor.output)
    from(layout.projectDirectory.dir("src/main/vendor")) {
        include("VENDOR.md", "LICENSE.txt", "COPYRIGHT.txt")
        into("META-INF/vendor-kotlin")
    }
}

tasks.test {
    // Convention du dépôt d'origine (tas borné).
    maxHeapSize = "640m"
    // Les propriétés de la suite de parité (fiche 010) et du banc de
    // fidélité (vague 2g) traversent vers la JVM de test :
    //   -Dparite.majBase=true  re-signature du digeste du corpus (avec
    //                          --rerun-tasks) ; la baseline signée vit dans
    //                          src/test/resources/parite/digeste-corpus.txt ;
    //   -Dparite.racineCorpus=…  corpus externe forcé ;
    //   -Dfidelite.majBase=true  re-signature de la baseline K2.
    systemProperty("parite.majBase", providers.systemProperty("parite.majBase").getOrElse("false"))
    systemProperty("parite.racineCorpus", providers.systemProperty("parite.racineCorpus").getOrElse(""))
    systemProperty("fidelite.majBase", providers.systemProperty("fidelite.majBase").getOrElse("false"))
}

// ---------------------------------------------------------------------------
// Le descripteur de pack langue (contrat D6 de code-lsp) — GÉNÉRÉ.
// ---------------------------------------------------------------------------
// id/version/minApp/grammaire : valeurs RÉELLES (fiche 001 : « valeurs
// réelles pas des replis »). L'identifiant d'origine (jo-codeide-lsp-kotlin)
// devient l'identité forge-lsp (lot L6, PROVENANCE) ; la version de
// grammaire reste ÉPINGLÉE au tag amont (unique point de vérité).
val dossierPackGenere = layout.buildDirectory.dir("version-pack")

val genererDescripteurPack = tasks.register("genererDescripteurPack") {
    description = "Génère le descripteur de pack langue (version.properties, contrat D6) — NE PAS ÉDITER."
    inputs.property("versionGrammaire", "v2.3.0")
    outputs.dir(dossierPackGenere)
    doLast {
        val cible = dossierPackGenere.get()
            .dir("jo/forge/lsp/engine/kotlin/pack").asFile
            .resolve("version.properties")
        cible.parentFile.mkdirs()
        cible.writeText(
            """
            |# Généré par :engine-kotlin:genererDescripteurPack — NE PAS ÉDITER (contrat D6).
            |id=jo.forge.lsp.engine.kotlin
            |version=0.1.0
            |minApp=0.1.0
            |grammaire=v2.3.0
            """.trimMargin() + "\n",
        )
    }
}

sourceSets.main {
    resources.srcDir(dossierPackGenere)
}

tasks.processResources {
    dependsOn(genererDescripteurPack)
}
