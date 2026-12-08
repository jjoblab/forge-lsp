package jo.forge.lsp.model

/**
 * Les six échantillons golden du contrat (livrable L1) : ils sont construits
 * en Kotlin typé puis écrits par [ModelWriter] — la forme canonique est
 * garantie PAR CONSTRUCTION, et la régénération (motif forge des golden
 * files) se fait avec -DforgeLsp.golden.regenerate=true.
 */
internal object Echantillons {

    /** Le modèle minimal : racine, version, aucun module. */
    fun minimal(): WorkspaceModel = WorkspaceModel(
        schemaVersion = "1.0.0",
        workspaceRoot = "/home/u/vide",
    )

    /** Un module Java seul, avec classpath, JDK et fraîcheur. */
    fun javaSeul(): WorkspaceModel = WorkspaceModel(
        schemaVersion = "1.0.0",
        generator = GeneratorInfo("forge-lsp-gradle-init", "0.1.0", "gradle", "8.10.2"),
        workspaceRoot = "/home/u/MonApp",
        generatedAt = "2026-12-07T13:00:00Z",
        freshness = FreshnessInfo(
            modelHash = "sha256:8f1a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6e7f8",
            buildFilesHash = "sha256:1a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6e7f809",
        ),
        jdk = JdkInfo(release = 17, home = "/usr/lib/jvm/temurin-17"),
        modules = listOf(
            WorkspaceModule(
                id = ":core",
                dir = "/home/u/MonApp/core",
                kind = ModuleKind.JAVA_LIBRARY,
                language = LanguageInfo(javaRelease = 17),
                sourceSets = listOf(
                    SourceSetEntry(
                        name = "main",
                        javaRoots = listOf("/home/u/MonApp/core/src/main/java"),
                        resourceRoots = listOf("/home/u/MonApp/core/src/main/resources"),
                    ),
                    SourceSetEntry(
                        name = "test",
                        javaRoots = listOf("/home/u/MonApp/core/src/test/java"),
                        dependsOn = listOf("main"),
                    ),
                ),
                dependencies = ModuleDependencies(
                    compile = listOf(
                        DependencyEntry(
                            path = "/home/u/.gradle/caches/modules-2/files-2.1/org.slf4j/slf4j-api/2.0.13/5e6f708192a3b4c5/slf4j-api-2.0.13.jar",
                            kind = DependencyKind.JAR,
                            coordinate = "org.slf4j:slf4j-api:2.0.13",
                            sources = "/home/u/.gradle/caches/modules-2/files-2.1/org.slf4j/slf4j-api/2.0.13/1a2b3c4d5e6f7081/slf4j-api-2.0.13-sources.jar",
                        ),
                    ),
                    test = listOf(
                        DependencyEntry(
                            path = "/home/u/.gradle/caches/modules-2/files-2.1/org.junit.jupiter/junit-jupiter-api/5.10.2/9a3b4c5d6e7f8091/junit-jupiter-api-5.10.2.jar",
                            kind = DependencyKind.JAR,
                            coordinate = "org.junit.jupiter:junit-jupiter-api:5.10.2",
                        ),
                    ),
                ),
            ),
        ),
    )

    /** Un module Kotlin JVM avec arguments libres et dépendance de module. */
    fun kotlinJvm(): WorkspaceModel = WorkspaceModel(
        schemaVersion = "1.0.0",
        generator = GeneratorInfo("forge-lsp-gradle-init", "0.1.0", "gradle", "8.10.2"),
        workspaceRoot = "/home/u/MonApp",
        jdk = JdkInfo(release = 17),
        modules = listOf(
            WorkspaceModule(
                id = ":core",
                dir = "/home/u/MonApp/core",
                kind = ModuleKind.JAVA_LIBRARY,
                sourceSets = listOf(
                    SourceSetEntry(name = "main", javaRoots = listOf("/home/u/MonApp/core/src/main/java")),
                ),
            ),
            WorkspaceModule(
                id = ":math",
                dir = "/home/u/MonApp/math",
                kind = ModuleKind.KOTLIN_JVM,
                language = LanguageInfo(
                    javaRelease = 17,
                    kotlin = KotlinLanguageInfo(
                        languageVersion = "2.1",
                        apiVersion = "2.1",
                        jvmTarget = "17",
                        freeCompilerArgs = listOf("-Xjvm-default=all"),
                    ),
                ),
                sourceSets = listOf(
                    SourceSetEntry(
                        name = "main",
                        kotlinRoots = listOf("/home/u/MonApp/math/src/main/kotlin"),
                        resourceRoots = listOf("/home/u/MonApp/math/src/main/resources"),
                    ),
                    SourceSetEntry(
                        name = "test",
                        kotlinRoots = listOf("/home/u/MonApp/math/src/test/kotlin"),
                        dependsOn = listOf("main"),
                    ),
                ),
                dependencies = ModuleDependencies(
                    compile = listOf(
                        DependencyEntry(
                            path = "/home/u/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.1.0/0123456789abcdef/kotlin-stdlib-2.1.0.jar",
                            kind = DependencyKind.JAR,
                            coordinate = "org.jetbrains.kotlin:kotlin-stdlib:2.1.0",
                        ),
                    ),
                    modules = listOf(ModuleDependency(":core", "api")),
                ),
            ),
        ),
    )

    /** Une bibliothèque Android (AAR décompressés dans le classpath). */
    fun bibliothequeAndroid(): WorkspaceModel = WorkspaceModel(
        schemaVersion = "1.0.0",
        generator = GeneratorInfo("forge-lsp-gradle-init", "0.1.0", "gradle", "8.10.2"),
        workspaceRoot = "/home/u/MonApp",
        jdk = JdkInfo(release = 17),
        modules = listOf(
            WorkspaceModule(
                id = ":ui-kit",
                dir = "/home/u/MonApp/ui-kit",
                kind = ModuleKind.ANDROID_LIBRARY,
                variant = VariantInfo(active = "debug", available = listOf("debug", "release")),
                sourceSets = listOf(
                    SourceSetEntry(
                        name = "main",
                        javaRoots = listOf("/home/u/MonApp/ui-kit/src/main/java"),
                        kotlinRoots = listOf("/home/u/MonApp/ui-kit/src/main/kotlin"),
                        resourceRoots = listOf("/home/u/MonApp/ui-kit/src/main/res"),
                    ),
                ),
                dependencies = ModuleDependencies(
                    compile = listOf(
                        DependencyEntry(
                            path = "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0",
                            kind = DependencyKind.AAR_EXPLODED,
                            coordinate = "androidx.appcompat:appcompat:1.7.0",
                            classes = listOf(
                                "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0/jars/classes.jar"
                            ),
                            rTxt = "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0/R.txt",
                            resDir = "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0/res",
                            manifest = "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0/AndroidManifest.xml",
                        ),
                        DependencyEntry(
                            path = "/home/u/.gradle/caches/transforms-3/fedcba98/transformed/material-1.12.0",
                            kind = DependencyKind.AAR_EXPLODED,
                            coordinate = "com.google.android.material:material:1.12.0",
                            classes = listOf(
                                "/home/u/.gradle/caches/transforms-3/fedcba98/transformed/material-1.12.0/jars/classes.jar"
                            ),
                            rTxt = "/home/u/.gradle/caches/transforms-3/fedcba98/transformed/material-1.12.0/R.txt",
                            resDir = "/home/u/.gradle/caches/transforms-3/fedcba98/transformed/material-1.12.0/res",
                            manifest = "/home/u/.gradle/caches/transforms-3/fedcba98/transformed/material-1.12.0/AndroidManifest.xml",
                        ),
                    ),
                ),
                android = AndroidInfo(
                    namespace = "com.exemple.uikit",
                    compileSdk = 35,
                    minSdk = 24,
                    targetSdk = 35,
                    platformJar = "/home/u/Android/Sdk/platforms/android-35/android.jar",
                    manifest = ManifestInfo(source = "/home/u/MonApp/ui-kit/src/main/AndroidManifest.xml"),
                    resourceDirs = listOf("/home/u/MonApp/ui-kit/src/main/res"),
                    buildFeatures = BuildFeatures(viewBinding = true, compose = false, buildConfig = false, dataBinding = false),
                ),
            ),
        ),
    )

    /** L'application Android complète : Compose, KSP, ViewBinding, plugins. */
    fun applicationAndroid(): WorkspaceModel = WorkspaceModel(
        schemaVersion = "1.0.0",
        generator = GeneratorInfo("forge-lsp-gradle-init", "0.1.0", "gradle", "8.10.2"),
        workspaceRoot = "/home/u/MonApp",
        generatedAt = "2026-12-07T13:00:00Z",
        freshness = FreshnessInfo(
            modelHash = "sha256:7e8f9a0b1c2d3e4f5061728394a5b6c7d8e9f0a1b2c3d4e5f60718293a4b5c6d",
            buildFilesHash = "sha256:2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6e7f8091a",
        ),
        jdk = JdkInfo(release = 17, home = "/usr/lib/jvm/temurin-17"),
        modules = listOf(
            WorkspaceModule(
                id = ":app",
                dir = "/home/u/MonApp/app",
                kind = ModuleKind.ANDROID_APPLICATION,
                variant = VariantInfo(active = "debug", available = listOf("debug", "release")),
                language = LanguageInfo(
                    javaRelease = 17,
                    kotlin = KotlinLanguageInfo(
                        languageVersion = "2.1",
                        apiVersion = "2.1",
                        jvmTarget = "17",
                        freeCompilerArgs = listOf(),
                    ),
                ),
                sourceSets = listOf(
                    SourceSetEntry(
                        name = "main",
                        javaRoots = listOf("/home/u/MonApp/app/src/main/java"),
                        kotlinRoots = listOf("/home/u/MonApp/app/src/main/kotlin"),
                        generatedRoots = listOf(
                            GeneratedRoot(
                                path = "/home/u/MonApp/app/build/generated/data_binding_base_class_source_out/debug",
                                origin = "viewbinding",
                                language = "java",
                            ),
                            GeneratedRoot(
                                path = "/home/u/MonApp/app/build/generated/ksp/debug/kotlin",
                                origin = "ksp",
                                language = "kotlin",
                            ),
                            GeneratedRoot(
                                path = "/home/u/MonApp/app/build/generated/source/buildConfig/debug",
                                origin = "buildconfig",
                                language = "java",
                            ),
                        ),
                    ),
                    SourceSetEntry(
                        name = "test",
                        dependsOn = listOf("main"),
                    ),
                ),
                dependencies = ModuleDependencies(
                    compile = listOf(
                        DependencyEntry(
                            path = "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0",
                            kind = DependencyKind.AAR_EXPLODED,
                            coordinate = "androidx.appcompat:appcompat:1.7.0",
                            classes = listOf(
                                "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0/jars/classes.jar"
                            ),
                            rTxt = "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0/R.txt",
                            resDir = "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0/res",
                            manifest = "/home/u/.gradle/caches/transforms-3/abcdef12/transformed/appcompat-1.7.0/AndroidManifest.xml",
                        ),
                        DependencyEntry(
                            path = "/home/u/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.1.0/0123456789abcdef/kotlin-stdlib-2.1.0.jar",
                            kind = DependencyKind.JAR,
                            coordinate = "org.jetbrains.kotlin:kotlin-stdlib:2.1.0",
                            sources = "/home/u/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.1.0/fedcba9876543210/kotlin-stdlib-2.1.0-sources.jar",
                        ),
                    ),
                    modules = listOf(ModuleDependency(":core", "api")),
                    kspProcessors = listOf(
                        "/home/u/.gradle/caches/modules-2/files-2.1/androidx.room/room-compiler/2.6.1/3c4d5e6f708192a3/room-compiler-2.6.1.jar"
                    ),
                ),
                compilerPlugins = listOf(
                    CompilerPlugin(
                        id = "compose",
                        jar = "/home/u/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compose-compiler-plugin-embeddable/2.1.0/4d5e6f708192a3b4/kotlin-compose-compiler-plugin-embeddable-2.1.0.jar",
                    ),
                ),
                android = AndroidInfo(
                    namespace = "com.exemple.app",
                    applicationId = "com.exemple.app",
                    compileSdk = 35,
                    minSdk = 24,
                    targetSdk = 35,
                    platformJar = "/home/u/Android/Sdk/platforms/android-35/android.jar",
                    manifest = ManifestInfo(
                        source = "/home/u/MonApp/app/src/main/AndroidManifest.xml",
                        merged = "/home/u/MonApp/app/build/intermediates/merged_manifests/debug/AndroidManifest.xml",
                    ),
                    resourceDirs = listOf("/home/u/MonApp/app/src/main/res"),
                    assetDirs = listOf("/home/u/MonApp/app/src/main/assets"),
                    buildFeatures = BuildFeatures(
                        viewBinding = true,
                        compose = true,
                        buildConfig = true,
                        dataBinding = false,
                    ),
                    rClassJar = "/home/u/MonApp/app/build/intermediates/compile_and_runtime_not_namespaced_r_class_jar/debug/R.jar",
                ),
            ),
            WorkspaceModule(
                id = ":core",
                dir = "/home/u/MonApp/core",
                kind = ModuleKind.JAVA_LIBRARY,
                sourceSets = listOf(
                    SourceSetEntry(name = "main", javaRoots = listOf("/home/u/MonApp/core/src/main/java")),
                ),
            ),
        ),
        diagnostics = listOf(
            ModelDiagnostic(
                severity = ModelDiagnosticSeverity.WARNING,
                module = ":app",
                message = "kapt non exécuté : processeurs non résolus",
            ),
        ),
    )

    /** Multi-modules avec module imbriqué :a:b. */
    fun multiModulesImbriques(): WorkspaceModel = WorkspaceModel(
        schemaVersion = "1.0.0",
        generator = GeneratorInfo("forge-lsp-gradle-init", "0.1.0", "gradle", "8.10.2"),
        workspaceRoot = "/home/u/MonApp",
        jdk = JdkInfo(release = 17),
        modules = listOf(
            WorkspaceModule(
                id = ":a",
                dir = "/home/u/MonApp/a",
                kind = ModuleKind.JAVA_LIBRARY,
                sourceSets = listOf(
                    SourceSetEntry(name = "main", javaRoots = listOf("/home/u/MonApp/a/src/main/java")),
                ),
            ),
            WorkspaceModule(
                id = ":a:b",
                dir = "/home/u/MonApp/a/b",
                kind = ModuleKind.JAVA_LIBRARY,
                sourceSets = listOf(
                    SourceSetEntry(name = "main", javaRoots = listOf("/home/u/MonApp/a/b/src/main/java")),
                ),
                dependencies = ModuleDependencies(
                    modules = listOf(ModuleDependency(":a", "api")),
                ),
            ),
            WorkspaceModule(
                id = ":app",
                dir = "/home/u/MonApp/app",
                kind = ModuleKind.KOTLIN_JVM,
                language = LanguageInfo(
                    kotlin = KotlinLanguageInfo(languageVersion = "2.1", jvmTarget = "17"),
                ),
                sourceSets = listOf(
                    SourceSetEntry(
                        name = "main",
                        kotlinRoots = listOf("/home/u/MonApp/app/src/main/kotlin"),
                    ),
                ),
                dependencies = ModuleDependencies(
                    modules = listOf(
                        ModuleDependency(":a:b", "implementation"),
                    ),
                ),
            ),
        ),
    )

    /** Les six échantillons, nom de fichier → modèle. */
    fun tous(): List<Pair<String, WorkspaceModel>> = listOf(
        "minimal.json" to minimal(),
        "java-seul.json" to javaSeul(),
        "kotlin-jvm.json" to kotlinJvm(),
        "bibliotheque-android.json" to bibliothequeAndroid(),
        "application-android.json" to applicationAndroid(),
        "multi-modules-imbriques.json" to multiModulesImbriques(),
    )
}
