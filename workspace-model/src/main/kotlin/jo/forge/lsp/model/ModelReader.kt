package jo.forge.lsp.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Résultat d'une lecture de modèle : le modèle (null si le fichier est
 * refusé) et TOUS les problèmes rencontrés — la lecture ne s'arrête pas à la
 * première erreur, l'utilisateur doit voir l'inventaire complet.
 */
public data class ModelLoadResult(
    public val model: WorkspaceModel?,
    public val problems: List<ValidationProblem>,
) {
    /** Vrai quand le modèle est consommable (aucune erreur bloquante). */
    public val isValid: Boolean
        get() = model != null && problems.none { it.severity == Severity.ERROR }

    /** Les problèmes bloquants (fichier refusé). */
    public val errors: List<ValidationProblem>
        get() = problems.filter { it.severity == Severity.ERROR }

    /** Les problèmes tolérés (fichier accepté, signalé). */
    public val warnings: List<ValidationProblem>
        get() = problems.filter { it.severity == Severity.WARNING }

    /** Les informations (champs inconnus ignorés, éléments réservés…). */
    public val notes: List<ValidationProblem>
        get() = problems.filter { it.severity == Severity.NOTE }
}

/**
 * Lecture et validation du modèle d'espace de travail (contrat 1.x).
 *
 * La lecture est tolérante par conception (ADR 0003) : les champs inconnus
 * sont ignorés et signalés en NOTE, les incohérences tolérables en
 * AVERTISSEMENT, seules les errors bloquantes refusent le fichier. Le
 * parsing ne s'arrête jamais à la première faute : le rapport est complet.
 *
 * Aucune API de date n'est utilisée (pas de `java.time`) : le module doit
 * rester dexable pour ART sans bibliothèque de désucrage — la validation
 * ISO-8601 se fait par motif.
 */
public object ModelReader {

    private val json = Json { ignoreUnknownKeys = true }

    // Motifs de validation (pas de java.time — voir KDoc de l'objet).
    private val semverPattern = Regex("^[0-9]+\\.[0-9]+\\.[0-9]+$")
    private val sha256Pattern = Regex("^sha256:[0-9a-f]{64}$")
    private val iso8601Pattern = Regex(
        "^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]+)?(Z|[+-][0-9]{2}:[0-9]{2})$"
    )
    private val languageVersionPattern = Regex("^[0-9]+\\.[0-9]+$")
    private val jvmTargetPattern = Regex("^[0-9]+$")
    private val moduleIdPattern = Regex("^:[^/\\s]+(:[^/\\s]+)*$")

    /** Lit et valide un texte de modèle (UTF-8 déjà décodé). */
    public fun read(texte: String): ModelLoadResult {
        val problems = mutableListOf<ValidationProblem>()

        // 1. Parsing JSON brut.
        val root = try {
            json.parseToJsonElement(texte)
        } catch (e: Exception) {
            return ModelLoadResult(
                null,
                listOf(ValidationProblem(Severity.ERROR, "/", Messages.malformedJson(e.message ?: "syntaxe invalide")))
            )
        }
        if (root !is JsonObject) {
            return ModelLoadResult(
                null,
                listOf(ValidationProblem(Severity.ERROR, "/", Messages.expectedType("la racine", "un objet", root.typeName())))
            )
        }
        val ctx = Recorder(problems)
        val model = readRoot(ctx, root)
        return ModelLoadResult(if (problems.hasNoErrors()) model else null, problems)
    }

    // ------------------------------------------------------------------
    // Racine
    // ------------------------------------------------------------------

    private fun readRoot(ctx: Recorder, root: JsonObject): WorkspaceModel? {
        // Pointeur de base VIDE à la racine : les sous-pointeurs donnent
        // « /schemaVersion », pas « //schemaVersion ».
        ctx.reportUnknownFields(root, "", KEYS_ROOT)

        // schemaVersion : obligatoire, semver, famille 1.x (ContractVersion).
        val version = root.stringField(ctx, "", "schemaVersion", required = true)
        if (version != null) {
            if (!semverPattern.matches(version)) {
                ctx.error("/schemaVersion", Messages.malformedVersion(version))
            } else if (!ContractVersion.isFamilyAccepted(version)) {
                ctx.error("/schemaVersion", Messages.unknownFamily(version, ContractVersion.EXPECTED_FAMILY.toString()))
            }
        }

        // workspaceRoot : obligatoire, chemin absolu.
        val workspaceRootPath = root.stringField(ctx, "", "workspaceRoot", required = true)
        if (workspaceRootPath != null) ctx.checkPath("/workspaceRoot", workspaceRootPath)

        // generator : optionnel mais, si présent, name + version requis.
        val generator = root["generator"]?.let { element ->
            readGenerator(ctx, element, "/generator")
        }

        // generatedAt : avertissement si non ISO-8601 (jamais bloquant).
        val generatedAtValue = root.stringField(ctx, "", "generatedAt", required = false)
        if (generatedAtValue != null && !iso8601Pattern.matches(generatedAtValue)) {
            ctx.warning("/generatedAt", Messages.invalidDate(generatedAtValue))
        }

        val freshness = root["freshness"]?.let { readFreshness(ctx, it, "/freshness") }
        val jdk = root["jdk"]?.let { readJdk(ctx, it, "/jdk") }

        // modules : obligatoire (un tableau, éventuellement vide).
        val modulesJson = root["modules"]
        val modules = mutableListOf<WorkspaceModule>()
        if (modulesJson == null) {
            ctx.error("/", Messages.missingField("modules"))
        } else if (modulesJson !is JsonArray) {
            ctx.error("/modules", Messages.expectedType("modules", "un tableau", modulesJson.typeName()))
        } else {
            modulesJson.forEachIndexed { index, element ->
                readModule(ctx, element, "/modules/$index")?.let { modules.add(it) }
            }
        }

        val diagnostics = readDiagnostics(ctx, root["diagnostics"])

        val model = WorkspaceModel(
            schemaVersion = version ?: "inconnue",
            workspaceRoot = workspaceRootPath ?: "",
            generator = generator,
            generatedAt = generatedAtValue,
            freshness = freshness,
            jdk = jdk,
            modules = modules,
            diagnostics = diagnostics,
        )

        // Contrôles croisés : ils voient TOUS les modules d'un coup.
        crossValidate(ctx, model)
        return model
    }

    // ------------------------------------------------------------------
    // Champs simples
    // ------------------------------------------------------------------

    private fun readGenerator(ctx: Recorder, element: JsonElement, pointer: String): GeneratorInfo? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("generator", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_GENERATOR)
        return GeneratorInfo(
            name = element.stringField(ctx, pointer, "name", required = true) ?: return null,
            version = element.stringField(ctx, pointer, "version", required = true) ?: return null,
            buildTool = element.stringField(ctx, pointer, "buildTool", required = false),
            buildToolVersion = element.stringField(ctx, pointer, "buildToolVersion", required = false),
        )
    }

    private fun readFreshness(ctx: Recorder, element: JsonElement, pointer: String): FreshnessInfo? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("freshness", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_FRESHNESS)
        val modelHash = element.stringField(ctx, pointer, "modelHash", required = false)
        if (modelHash != null && !sha256Pattern.matches(modelHash)) {
            ctx.warning("$pointer/modelHash", Messages.invalidSha256("modelHash", modelHash))
        }
        val buildFilesHash = element.stringField(ctx, pointer, "buildFilesHash", required = false)
        if (buildFilesHash != null && !sha256Pattern.matches(buildFilesHash)) {
            ctx.warning("$pointer/buildFilesHash", Messages.invalidSha256("buildFilesHash", buildFilesHash))
        }
        return FreshnessInfo(modelHash, buildFilesHash)
    }

    private fun readJdk(ctx: Recorder, element: JsonElement, pointer: String): JdkInfo? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("jdk", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_JDK)
        val home = element.stringField(ctx, pointer, "home", required = false)
        if (home != null) ctx.checkPath("$pointer/home", home)
        return JdkInfo(
            release = element.intField(ctx, pointer, "release"),
            home = home,
        )
    }

    // ------------------------------------------------------------------
    // Modules
    // ------------------------------------------------------------------

    private fun readModule(ctx: Recorder, element: JsonElement, pointer: String): WorkspaceModule? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("module", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_MODULE)

        val id = element.stringField(ctx, pointer, "id", required = true) ?: return null
        if (!moduleIdPattern.matches(id)) {
            ctx.error("$pointer/id", Messages.invalidModuleId(id))
            return null
        }
        val dir = element.stringField(ctx, pointer, "dir", required = true) ?: return null
        ctx.checkPath("$pointer/dir", dir)

        val kindTexte = element.stringField(ctx, pointer, "kind", required = true) ?: return null
        val kind = ModuleKind.fromJson(kindTexte)
        if (kind == null) {
            ctx.error("$pointer/kind", Messages.unknownModuleKind(kindTexte))
            return null
        }
        if (kind == ModuleKind.KOTLIN_MULTIPLATFORM) {
            ctx.note("$pointer/kind", Messages.reservedKind())
        }

        val variant = element["variant"]?.let { readVariant(ctx, it, "$pointer/variant") }
        val language = element["language"]?.let { readLanguage(ctx, it, "$pointer/language") }

        val sourceSetsJson = element["sourceSets"]
        val sourceSets = mutableListOf<SourceSetEntry>()
        if (sourceSetsJson is JsonArray) {
            sourceSetsJson.forEachIndexed { index, ss ->
                readSourceSet(ctx, ss, "$pointer/sourceSets/$index")?.let { sourceSets.add(it) }
            }
        } else if (sourceSetsJson != null) {
            ctx.error("$pointer/sourceSets", Messages.expectedType("sourceSets", "un tableau", sourceSetsJson.typeName()))
        }

        val dependencies = element["dependencies"]?.let { readDependencies(ctx, it, "$pointer/dependencies") }

        val pluginsJson = element["compilerPlugins"]
        val plugins = mutableListOf<CompilerPlugin>()
        if (pluginsJson is JsonArray) {
            pluginsJson.forEachIndexed { index, p ->
                if (p !is JsonObject) {
                    ctx.error("$pointer/compilerPlugins/$index", Messages.expectedType("compilerPlugins[$index]", "un objet", p.typeName()))
                } else {
                    ctx.reportUnknownFields(p, "$pointer/compilerPlugins/$index", KEYS_COMPILER_PLUGIN)
                    val pid = p.stringField(ctx, "$pointer/compilerPlugins/$index", "id", required = true)
                    val jar = p.stringField(ctx, "$pointer/compilerPlugins/$index", "jar", required = true)
                    if (pid != null && jar != null) {
                        ctx.checkPath("$pointer/compilerPlugins/$index/jar", jar)
                        plugins.add(CompilerPlugin(pid, jar, p.stringListField("$pointer/compilerPlugins/$index", "options")))
                    }
                }
            }
        } else if (pluginsJson != null) {
            ctx.error("$pointer/compilerPlugins", Messages.expectedType("compilerPlugins", "un tableau", pluginsJson.typeName()))
        }

        val android = element["android"]?.let { readAndroid(ctx, it, "$pointer/android") }

        // android obligatoire pour les natures android-* (schéma if/then).
        if (kind == ModuleKind.ANDROID_APPLICATION || kind == ModuleKind.ANDROID_LIBRARY) {
            if (android == null) {
                ctx.error(pointer, Messages.missingAndroid(kind.json))
            }
        } else if (android != null) {
            ctx.warning("$pointer/android", Messages.androidOnNonAndroidKind())
        }

        return WorkspaceModule(
            id = id,
            dir = dir,
            kind = kind,
            variant = variant,
            language = language,
            sourceSets = sourceSets,
            dependencies = dependencies,
            compilerPlugins = plugins,
            android = android,
        )
    }

    private fun readVariant(ctx: Recorder, element: JsonElement, pointer: String): VariantInfo? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("variant", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_VARIANT)
        val active = element.stringField(ctx, pointer, "active", required = true) ?: return null
        val available = element.stringListField(pointer, "available")
        if (available.isNotEmpty() && active !in available) {
            ctx.warning("$pointer/active", Messages.activeNotInAvailable(active, available.joinToString(", ")))
        }
        return VariantInfo(active, available)
    }

    private fun readLanguage(ctx: Recorder, element: JsonElement, pointer: String): LanguageInfo? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("language", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_LANGUAGE)
        val kotlin = element["kotlin"]?.let { k ->
            if (k !is JsonObject) {
                ctx.error("$pointer/kotlin", Messages.expectedType("language.kotlin", "un objet", k.typeName()))
                null
            } else {
                ctx.reportUnknownFields(k, "$pointer/kotlin", KEYS_KOTLIN)
                val languageVersion = k.stringField(ctx, "$pointer/kotlin", "languageVersion", required = false)
                if (languageVersion != null && !languageVersionPattern.matches(languageVersion)) {
                    ctx.warning("$pointer/kotlin/languageVersion", Messages.invalidKotlinVersion("languageVersion", languageVersion))
                }
                val apiVersion = k.stringField(ctx, "$pointer/kotlin", "apiVersion", required = false)
                if (apiVersion != null && !languageVersionPattern.matches(apiVersion)) {
                    ctx.warning("$pointer/kotlin/apiVersion", Messages.invalidKotlinVersion("apiVersion", apiVersion))
                }
                val jvmTarget = k.stringField(ctx, "$pointer/kotlin", "jvmTarget", required = false)
                if (jvmTarget != null && !jvmTargetPattern.matches(jvmTarget)) {
                    ctx.warning("$pointer/kotlin/jvmTarget", Messages.invalidJvmTarget(jvmTarget))
                }
                KotlinLanguageInfo(
                    languageVersion = languageVersion,
                    apiVersion = apiVersion,
                    jvmTarget = jvmTarget,
                    freeCompilerArgs = k.stringListField("$pointer/kotlin", "freeCompilerArgs"),
                )
            }
        }
        return LanguageInfo(
            javaRelease = element.intField(ctx, pointer, "javaRelease"),
            kotlin = kotlin,
        )
    }

    private fun readSourceSet(ctx: Recorder, element: JsonElement, pointer: String): SourceSetEntry? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("sourceSet", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_SOURCE_SET)
        val name = element.stringField(ctx, pointer, "name", required = true) ?: return null

        val javaRoots = element.pathListField(ctx, pointer, "javaRoots")
        val kotlinRoots = element.pathListField(ctx, pointer, "kotlinRoots")
        val resourceRoots = element.pathListField(ctx, pointer, "resourceRoots")

        val generatedJson = element["generatedRoots"]
        val generated = mutableListOf<GeneratedRoot>()
        if (generatedJson is JsonArray) {
            generatedJson.forEachIndexed { index, g ->
                if (g !is JsonObject) {
                    ctx.error("$pointer/generatedRoots/$index", Messages.expectedType("generatedRoots[$index]", "un objet", g.typeName()))
                } else {
                    ctx.reportUnknownFields(g, "$pointer/generatedRoots/$index", KEYS_GENERATED_ROOT)
                    val path = g.stringField(ctx, "$pointer/generatedRoots/$index", "path", required = true)
                    val origin = g.stringField(ctx, "$pointer/generatedRoots/$index", "origin", required = true)
                    if (path != null && origin != null) {
                        ctx.checkPath("$pointer/generatedRoots/$index/path", path)
                        generated.add(GeneratedRoot(path, origin, g.stringField(ctx, "$pointer/generatedRoots/$index", "language", required = false)))
                    }
                }
            }
        } else if (generatedJson != null) {
            ctx.error("$pointer/generatedRoots", Messages.expectedType("generatedRoots", "un tableau", generatedJson.typeName()))
        }

        val dependsOn = element.stringListField(pointer, "dependsOn")
        return SourceSetEntry(name, javaRoots, kotlinRoots, resourceRoots, generated, dependsOn)
    }

    private fun readDependencies(ctx: Recorder, element: JsonElement, pointer: String): ModuleDependencies? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("dependencies", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_DEPENDENCIES)
        return ModuleDependencies(
            compile = readClasspathEntries(ctx, element["compile"], "$pointer/compile"),
            test = readClasspathEntries(ctx, element["test"], "$pointer/test"),
            modules = element["modules"]?.let { m ->
                if (m !is JsonArray) {
                    ctx.error("$pointer/modules", Messages.expectedType("dependencies.modules", "un tableau", m.typeName()))
                    emptyList()
                } else {
                    m.mapIndexedNotNull { index, e ->
                        if (e !is JsonObject) {
                            ctx.error("$pointer/modules/$index", Messages.expectedType("dependencies.modules[$index]", "un objet", e.typeName()))
                            null
                        } else {
                            ctx.reportUnknownFields(e, "$pointer/modules/$index", KEYS_MODULE_DEPENDENCY)
                            val target = e.stringField(ctx, "$pointer/modules/$index", "module", required = true)
                            if (target != null) {
                                if (!moduleIdPattern.matches(target)) {
                                    ctx.error("$pointer/modules/$index/module", Messages.invalidModuleId(target))
                                }
                                ModuleDependency(target, e.stringField(ctx, "$pointer/modules/$index", "scope", required = false))
                            } else null
                        }
                    }
                }
            } ?: emptyList(),
            annotationProcessors = element.pathListField(ctx, pointer, "annotationProcessors"),
            kspProcessors = element.pathListField(ctx, pointer, "kspProcessors"),
        )
    }

    private fun readClasspathEntries(ctx: Recorder, element: JsonElement?, pointer: String): List<DependencyEntry> {
        if (element == null) return emptyList()
        if (element !is JsonArray) {
            ctx.error(pointer, Messages.expectedType("les entrées de classpath", "un tableau", element.typeName()))
            return emptyList()
        }
        return element.mapIndexedNotNull { index, e ->
            if (e !is JsonObject) {
                ctx.error("$pointer/$index", Messages.expectedType("l'entrée de classpath", "un objet", e.typeName()))
                null
            } else {
                ctx.reportUnknownFields(e, "$pointer/$index", KEYS_CLASSPATH_ENTRY)
                val path = e.stringField(ctx, "$pointer/$index", "path", required = true)
                val kindText = e.stringField(ctx, "$pointer/$index", "kind", required = true)
                if (path == null || kindText == null) return@mapIndexedNotNull null
                val kind = DependencyKind.fromJson(kindText)
                if (kind == null) {
                    ctx.error("$pointer/$index/kind", Messages.unknownDependencyKind(kindText))
                    return@mapIndexedNotNull null
                }
                ctx.checkPath("$pointer/$index/path", path)
                val classes = e.pathListField(ctx, "$pointer/$index", "classes")
                if (kind == DependencyKind.AAR_EXPLODED && classes.isEmpty()) {
                    ctx.warning("$pointer/$index", Messages.aarWithoutClasses(path))
                }
                val sources = e.stringField(ctx, "$pointer/$index", "sources", required = false)
                if (sources != null) ctx.checkPath("$pointer/$index/sources", sources)
                val rTxt = e.stringField(ctx, "$pointer/$index", "rTxt", required = false)
                if (rTxt != null) ctx.checkPath("$pointer/$index/rTxt", rTxt)
                val resDir = e.stringField(ctx, "$pointer/$index", "resDir", required = false)
                if (resDir != null) ctx.checkPath("$pointer/$index/resDir", resDir)
                val manifest = e.stringField(ctx, "$pointer/$index", "manifest", required = false)
                if (manifest != null) ctx.checkPath("$pointer/$index/manifest", manifest)
                DependencyEntry(
                    path = path,
                    kind = kind,
                    coordinate = e.stringField(ctx, "$pointer/$index", "coordinate", required = false),
                    sources = sources,
                    classes = classes,
                    rTxt = rTxt,
                    resDir = resDir,
                    manifest = manifest,
                )
            }
        }
    }

    private fun readAndroid(ctx: Recorder, element: JsonElement, pointer: String): AndroidInfo? {
        if (element !is JsonObject) {
            ctx.error(pointer, Messages.expectedType("android", "un objet", element.typeName()))
            return null
        }
        ctx.reportUnknownFields(element, pointer, KEYS_ANDROID)
        val namespace = element.stringField(ctx, pointer, "namespace", required = true) ?: return null

        val manifest = element["manifest"]?.let { m ->
            if (m !is JsonObject) {
                ctx.error("$pointer/manifest", Messages.expectedType("android.manifest", "un objet", m.typeName()))
                null
            } else {
                ctx.reportUnknownFields(m, "$pointer/manifest", KEYS_MANIFEST)
                val source = m.stringField(ctx, "$pointer/manifest", "source", required = false)
                if (source != null) ctx.checkPath("$pointer/manifest/source", source)
                val merged = m.stringField(ctx, "$pointer/manifest", "merged", required = false)
                if (merged != null) ctx.checkPath("$pointer/manifest/merged", merged)
                ManifestInfo(source, merged)
            }
        }

        val buildFeatures = element["buildFeatures"]?.let { b ->
            if (b !is JsonObject) {
                ctx.error("$pointer/buildFeatures", Messages.expectedType("android.buildFeatures", "un objet", b.typeName()))
                null
            } else {
                ctx.reportUnknownFields(b, "$pointer/buildFeatures", KEYS_BUILD_FEATURES)
                BuildFeatures(
                    viewBinding = b.boolField(ctx, "$pointer/buildFeatures", "viewBinding"),
                    compose = b.boolField(ctx, "$pointer/buildFeatures", "compose"),
                    buildConfig = b.boolField(ctx, "$pointer/buildFeatures", "buildConfig"),
                    dataBinding = b.boolField(ctx, "$pointer/buildFeatures", "dataBinding"),
                )
            }
        }

        val platformJar = element.stringField(ctx, pointer, "platformJar", required = false)
        if (platformJar != null) ctx.checkPath("$pointer/platformJar", platformJar)
        val rClassJar = element.stringField(ctx, pointer, "rClassJar", required = false)
        if (rClassJar != null) ctx.checkPath("$pointer/rClassJar", rClassJar)

        return AndroidInfo(
            namespace = namespace,
            applicationId = element.stringField(ctx, pointer, "applicationId", required = false),
            compileSdk = element.intField(ctx, pointer, "compileSdk"),
            minSdk = element.intField(ctx, pointer, "minSdk"),
            targetSdk = element.intField(ctx, pointer, "targetSdk"),
            platformJar = platformJar,
            manifest = manifest,
            resourceDirs = element.pathListField(ctx, pointer, "resourceDirs"),
            generatedResourceDirs = element.pathListField(ctx, pointer, "generatedResourceDirs"),
            assetDirs = element.pathListField(ctx, pointer, "assetDirs"),
            buildFeatures = buildFeatures,
            rClassJar = rClassJar,
        )
    }

    private fun readDiagnostics(ctx: Recorder, element: JsonElement?): List<ModelDiagnostic> {
        if (element == null) return emptyList()
        if (element !is JsonArray) {
            ctx.error("/diagnostics", Messages.expectedType("diagnostics", "un tableau", element.typeName()))
            return emptyList()
        }
        return element.mapIndexedNotNull { index, d ->
            if (d !is JsonObject) {
                ctx.error("/diagnostics/$index", Messages.expectedType("diagnostics[$index]", "un objet", d.typeName()))
                null
            } else {
                ctx.reportUnknownFields(d, "/diagnostics/$index", KEYS_DIAGNOSTIC)
                val severityText = d.stringField(ctx, "/diagnostics/$index", "severity", required = true)
                val severity = severityText?.let { ModelDiagnosticSeverity.fromJson(it) }
                if (severityText != null && severity == null) {
                    ctx.error("/diagnostics/$index/severity", Messages.unknownSeverity(severityText))
                    return@mapIndexedNotNull null
                }
                val message = d.stringField(ctx, "/diagnostics/$index", "message", required = true)
                if (severity == null || message == null) return@mapIndexedNotNull null
                ModelDiagnostic(severity, d.stringField(ctx, "/diagnostics/$index", "module", required = false), message)
            }
        }
    }

    // ------------------------------------------------------------------
    // Contrôles croisés (voient tous les modules)
    // ------------------------------------------------------------------

    private fun crossValidate(ctx: Recorder, model: WorkspaceModel) {
        val ids = mutableSetOf<String>()
        val moduleIndex = model.modules.associateBy { it.id }

        model.modules.forEach { module ->
            val pointer = "/modules/${model.modules.indexOf(module)}"

            // Unicité des ids.
            if (!ids.add(module.id)) {
                ctx.error("$pointer/id", Messages.duplicateModuleId(module.id))
            }

            // Unicité des names de source sets + dependsOn qui résout.
            val names = mutableSetOf<String>()
            module.sourceSets.forEach { ss ->
                if (!names.add(ss.name)) {
                    ctx.error("$pointer/sourceSets", Messages.duplicateSourceSet(module.id, ss.name))
                }
            }
            module.sourceSets.forEach { ss ->
                ss.dependsOn.forEach { target ->
                    if (target !in names) {
                        // ADR 0003 : une référence qui ne résout pas est une
                        // ERREUR (le graphe des source sets est cassé).
                        ctx.error(
                            "$pointer/sourceSets",
                            Messages.unknownSourceSetDependency(module.id, names.joinToString(", "), target)
                        )
                    }
                }
            }

            // Dépendances entre modules qui résolvent.
            module.dependencies?.modules?.forEach { dep ->
                if (dep.module !in moduleIndex) {
                    ctx.error(
                        "$pointer/dependencies/modules",
                        Messages.unknownModuleDependency(dep.module)
                    )
                }
            }

            // Référence du module dans les diagnostics du générateur.
            model.diagnostics.forEach { diag ->
                if (diag.module != null && diag.module !in moduleIndex) {
                    ctx.warning("/diagnostics", Messages.unknownDiagnosticModule(diag.module))
                }
            }

            // dir sous la racine de l'espace de travail (avertissement seulement :
            // un build composite peut légitimement pointer ailleurs).
            if (model.workspaceRoot.isNotEmpty() && !module.dir.startsWith(model.workspaceRoot.ensureTrailingSlash())) {
                ctx.warning("$pointer/dir", Messages.dirOutsideRoot(module.id))
            }

            // Cohérence des SDK.
            val android = module.android
            if (android != null) {
                if (android.minSdk != null && android.targetSdk != null && android.minSdk > android.targetSdk) {
                    ctx.warning("$pointer/android/minSdk", Messages.inconsistentSdk("minSdk", android.minSdk, "targetSdk", android.targetSdk))
                }
                if (android.targetSdk != null && android.compileSdk != null && android.targetSdk > android.compileSdk) {
                    ctx.warning("$pointer/android/targetSdk", Messages.inconsistentSdk("targetSdk", android.targetSdk, "compileSdk", android.compileSdk))
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Petits outils DOM (contexte + extensions privées)
    // ------------------------------------------------------------------

    private class Recorder(val problems: MutableList<ValidationProblem>) {
        fun error(pointer: String, message: String) = problems.add(ValidationProblem(Severity.ERROR, pointer, message))
        fun warning(pointer: String, message: String) = problems.add(ValidationProblem(Severity.WARNING, pointer, message))
        fun note(pointer: String, message: String) = problems.add(ValidationProblem(Severity.NOTE, pointer, message))
    }

    private fun List<ValidationProblem>.hasNoErrors(): Boolean = none { it.severity == Severity.ERROR }

    private fun JsonElement.typeName(): String = when (this) {
        is JsonObject -> "un objet"
        is JsonArray -> "un tableau"
        is JsonPrimitive -> if (isString) "une chaîne" else (intOrNull?.let { "l'entier $it" } ?: booleanOrNull?.let { "le booléen $it" } ?: content)
        else -> "une valeur nulle"
    }

    private fun String.ensureTrailingSlash(): String = if (endsWith("/")) this else "$this/"

    /** Signale en NOTE tout champ non connu de l'objet (ignoré, jamais bloquant). */
    private fun Recorder.reportUnknownFields(obj: JsonObject, pointer: String, known: Set<String>) {
        obj.keys.forEach { key ->
            if (key !in known) note("$pointer/$key", Messages.unknownField(key))
        }
    }

    /** Valide un chemin absolu POSIX (règle commune à tous les champs de chemin).
     * Chaque violation est signalée : un chemin Windows cumule par exemple
     * « relatif » ET « antislash » — tout masquer sous la première faute
     * cacherait l'information à l'utilisateur. */
    private fun Recorder.checkPath(pointer: String, value: String) {
        if (!value.startsWith("/")) error(pointer, Messages.relativePath(value))
        if ("\\" in value) error(pointer, Messages.backslashInPath(value))
        if (value.split("/").contains("..")) error(pointer, Messages.pathTraversal(value))
        if ("//" in value) error(pointer, Messages.emptyPathSegment(value))
    }

    private fun JsonObject.stringField(ctx: Recorder, pointer: String, fieldName: String, required: Boolean): String? {
        val element = this[fieldName] ?: run {
            if (required) ctx.error("$pointer/$fieldName", Messages.missingField(fieldName))
            return null
        }
        if (element !is JsonPrimitive || !element.isString) {
            ctx.error("$pointer/$fieldName", Messages.expectedType(fieldName, "une chaîne", element.typeName()))
            return null
        }
        return element.content
    }

    private fun JsonObject.intField(ctx: Recorder, pointer: String, fieldName: String): Int? {
        val element = this[fieldName] ?: return null
        if (element !is JsonPrimitive) {
            ctx.error("$pointer/$fieldName", Messages.expectedType(fieldName, "un entier", element.typeName()))
            return null
        }
        return element.intOrNull ?: run {
            ctx.error("$pointer/$fieldName", Messages.invalidInteger(fieldName, element.content))
            null
        }
    }

    private fun JsonObject.boolField(ctx: Recorder, pointer: String, fieldName: String): Boolean? {
        val element = this[fieldName] ?: return null
        if (element !is JsonPrimitive) {
            ctx.error("$pointer/$fieldName", Messages.expectedType(fieldName, "un booléen", element.typeName()))
            return null
        }
        return element.booleanOrNull ?: run {
            ctx.error("$pointer/$fieldName", Messages.expectedType(fieldName, "un booléen", element.content))
            null
        }
    }

    private fun JsonObject.stringListField(pointer: String, fieldName: String): List<String> {
        val element = this[fieldName] ?: return emptyList()
        if (element !is JsonArray) return emptyList() // l'erreur de type est signalée par l'appelant si nécessaire
        return element.mapNotNull { e -> (e as? JsonPrimitive)?.takeIf { it.isString }?.content }
    }

    private fun JsonObject.pathListField(ctx: Recorder, pointer: String, fieldName: String): List<String> {
        val element = this[fieldName] ?: return emptyList()
        if (element !is JsonArray) {
            ctx.error("$pointer/$fieldName", Messages.expectedType(fieldName, "un tableau", element.typeName()))
            return emptyList()
        }
        return element.mapIndexedNotNull { index, e ->
            if (e !is JsonPrimitive || !e.isString) {
                ctx.error("$pointer/$fieldName/$index", Messages.expectedType("$fieldName[$index]", "une chaîne", e.typeName()))
                null
            } else {
                ctx.checkPath("$pointer/$fieldName/$index", e.content)
                e.content
            }
        }
    }

    // Clés connues de chaque objet (tout le reste est signalé en NOTE puis ignoré).
    private val KEYS_ROOT = setOf(
        "schemaVersion", "generator", "workspaceRoot", "generatedAt", "freshness", "jdk", "modules", "diagnostics")
    private val KEYS_GENERATOR = setOf("name", "version", "buildTool", "buildToolVersion")
    private val KEYS_FRESHNESS = setOf("modelHash", "buildFilesHash")
    private val KEYS_JDK = setOf("release", "home")
    private val KEYS_MODULE = setOf(
        "id", "dir", "kind", "variant", "language", "sourceSets", "dependencies", "compilerPlugins", "android")
    private val KEYS_VARIANT = setOf("active", "available")
    private val KEYS_LANGUAGE = setOf("javaRelease", "kotlin")
    private val KEYS_KOTLIN = setOf("languageVersion", "apiVersion", "jvmTarget", "freeCompilerArgs")
    private val KEYS_SOURCE_SET = setOf(
        "name", "javaRoots", "kotlinRoots", "resourceRoots", "generatedRoots", "dependsOn")
    private val KEYS_GENERATED_ROOT = setOf("path", "origin", "language")
    private val KEYS_DEPENDENCIES = setOf(
        "compile", "test", "modules", "annotationProcessors", "kspProcessors")
    private val KEYS_MODULE_DEPENDENCY = setOf("module", "scope")
    private val KEYS_CLASSPATH_ENTRY = setOf(
        "path", "kind", "coordinate", "sources", "classes", "rTxt", "resDir", "manifest")
    private val KEYS_COMPILER_PLUGIN = setOf("id", "jar", "options")
    private val KEYS_ANDROID = setOf(
        "namespace", "applicationId", "compileSdk", "minSdk", "targetSdk", "platformJar",
        "manifest", "resourceDirs", "generatedResourceDirs", "assetDirs", "buildFeatures", "rClassJar")
    private val KEYS_MANIFEST = setOf("source", "merged")
    private val KEYS_BUILD_FEATURES = setOf("viewBinding", "compose", "buildConfig", "dataBinding")
    private val KEYS_DIAGNOSTIC = setOf("severity", "module", "message")
}
