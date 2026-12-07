package jo.forge.lsp.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Écriture du modèle d'espace de travail, **déterministe** : même modèle,
 * mêmes octets (les golden reposent dessus).
 *
 * Règles canoniques (ADR 0002) :
 * - ordre des clés fixe, défini une fois pour all (celui du schéma) ;
 * - all les listes sont triées, SAUF `freeCompilerArgs` dont l'ordre est
 *   signifiant pour le compilateur ;
 * - les scalaires nulls sont omis ; dans un objet présent, les champs de
 *   collection sont toujours écrits (même vides) — la forme reste stable
 *   même quand un producteur omet une liste ;
 * - indentation de deux espaces, saut de ligne final.
 */
public object ModelWriter {

    /** Écrit le modèle en JSON canonique (chaîne, UTF-8 à encoder par l'appelant). */
    public fun write(model: WorkspaceModel): String {
        val root = rootObject(model)
        return prettyPrint(root) + "\n"
    }

    // ------------------------------------------------------------------
    // Construction de l'arbre (ordre des clés = celui du schéma)
    // ------------------------------------------------------------------

    internal fun rootObject(model: WorkspaceModel): JsonObject = buildJsonObject {
        put("schemaVersion", model.schemaVersion)
        model.generator?.let { put("generator", generatorObject(it)) }
        put("workspaceRoot", model.workspaceRoot)
        model.generatedAt?.let { put("generatedAt", it) }
        model.freshness?.let { put("freshness", freshnessObject(it)) }
        model.jdk?.let { put("jdk", jdkObject(it)) }
        put("modules", JsonArray(model.modules.sortedBy { it.id }.map { moduleObject(it) }))
        if (model.diagnostics.isNotEmpty()) {
            put("diagnostics", JsonArray(model.diagnostics.sortedWith(
                compareBy({ it.module ?: "" }, { it.severity.ordinal }, { it.message })
            ).map { diagnosticObject(it) }))
        }
    }

    private fun generatorObject(g: GeneratorInfo): JsonObject = buildJsonObject {
        put("name", g.name)
        put("version", g.version)
        g.buildTool?.let { put("buildTool", it) }
        g.buildToolVersion?.let { put("buildToolVersion", it) }
    }

    private fun freshnessObject(f: FreshnessInfo): JsonObject = buildJsonObject {
        f.modelHash?.let { put("modelHash", it) }
        f.buildFilesHash?.let { put("buildFilesHash", it) }
    }

    private fun jdkObject(j: JdkInfo): JsonObject = buildJsonObject {
        j.release?.let { put("release", it) }
        j.home?.let { put("home", it) }
    }

    internal fun moduleObject(m: WorkspaceModule): JsonObject = buildJsonObject {
        put("id", m.id)
        put("dir", m.dir)
        put("kind", m.kind.json)
        m.variant?.let { v ->
            put("variant", buildJsonObject {
                put("active", v.active)
                put("available", JsonArray(v.available.distinct().sorted().map { JsonPrimitive(it) }))
            })
        }
        m.language?.let { l ->
            put("language", buildJsonObject {
                l.javaRelease?.let { put("javaRelease", it) }
                l.kotlin?.let { k ->
                    put("kotlin", buildJsonObject {
                        k.languageVersion?.let { put("languageVersion", it) }
                        k.apiVersion?.let { put("apiVersion", it) }
                        k.jvmTarget?.let { put("jvmTarget", it) }
                        put("freeCompilerArgs", JsonArray(k.freeCompilerArgs.map { JsonPrimitive(it) }))
                    })
                }
            })
        }
        put("sourceSets", JsonArray(m.sourceSets.sortedBy { it.name }.map { sourceSetObject(it) }))
        m.dependencies?.let { put("dependencies", dependenciesObject(it)) }
        put("compilerPlugins", JsonArray(m.compilerPlugins.sortedWith(
            compareBy({ it.id }, { it.jar })
        ).map { p ->
            buildJsonObject {
                put("id", p.id)
                put("jar", p.jar)
                put("options", JsonArray(p.options.map { JsonPrimitive(it) }))
            }
        }))
        m.android?.let { put("android", androidObject(it)) }
    }

    private fun sourceSetObject(ss: SourceSetEntry): JsonObject = buildJsonObject {
        put("name", ss.name)
        put("javaRoots", sortedArray(ss.javaRoots))
        put("kotlinRoots", sortedArray(ss.kotlinRoots))
        put("resourceRoots", sortedArray(ss.resourceRoots))
        put("generatedRoots", JsonArray(ss.generatedRoots.sortedWith(
            compareBy({ it.path }, { it.origin })
        ).map { g ->
            buildJsonObject {
                put("path", g.path)
                put("origin", g.origin)
                g.language?.let { put("language", it) }
            }
        }))
        put("dependsOn", sortedArray(ss.dependsOn))
    }

    private fun dependenciesObject(d: ModuleDependencies): JsonObject = buildJsonObject {
        put("compile", JsonArray(d.compile.sortedWith(compareBy({ it.path }, { it.coordinate ?: "" })).map { entryObject(it) }))
        put("test", JsonArray(d.test.sortedWith(compareBy({ it.path }, { it.coordinate ?: "" })).map { entryObject(it) }))
        put("modules", JsonArray(d.modules.sortedWith(compareBy({ it.module }, { it.scope ?: "" })).map { e ->
            buildJsonObject {
                put("module", e.module)
                e.scope?.let { put("scope", it) }
            }
        }))
        put("annotationProcessors", sortedArray(d.annotationProcessors))
        put("kspProcessors", sortedArray(d.kspProcessors))
    }

    private fun entryObject(e: DependencyEntry): JsonObject = buildJsonObject {
        put("path", e.path)
        put("kind", e.kind.json)
        e.coordinate?.let { put("coordinate", it) }
        e.sources?.let { put("sources", it) }
        put("classes", sortedArray(e.classes))
        e.rTxt?.let { put("rTxt", it) }
        e.resDir?.let { put("resDir", it) }
        e.manifest?.let { put("manifest", it) }
    }

    private fun androidObject(a: AndroidInfo): JsonObject = buildJsonObject {
        put("namespace", a.namespace)
        a.applicationId?.let { put("applicationId", it) }
        a.compileSdk?.let { put("compileSdk", it) }
        a.minSdk?.let { put("minSdk", it) }
        a.targetSdk?.let { put("targetSdk", it) }
        a.platformJar?.let { put("platformJar", it) }
        a.manifest?.let { m ->
            put("manifest", buildJsonObject {
                m.source?.let { put("source", it) }
                m.merged?.let { put("merged", it) }
            })
        }
        put("resourceDirs", sortedArray(a.resourceDirs))
        put("generatedResourceDirs", sortedArray(a.generatedResourceDirs))
        put("assetDirs", sortedArray(a.assetDirs))
        a.buildFeatures?.let { b ->
            put("buildFeatures", buildJsonObject {
                b.viewBinding?.let { put("viewBinding", it) }
                b.compose?.let { put("compose", it) }
                b.buildConfig?.let { put("buildConfig", it) }
                b.dataBinding?.let { put("dataBinding", it) }
            })
        }
        a.rClassJar?.let { put("rClassJar", it) }
    }

    private fun diagnosticObject(d: ModelDiagnostic): JsonObject = buildJsonObject {
        put("severity", d.severity.json)
        d.module?.let { put("module", it) }
        put("message", d.message)
    }

    private fun sortedArray(valeurs: List<String>): JsonArray =
        JsonArray(valeurs.distinct().sorted().map { JsonPrimitive(it) })

    // ------------------------------------------------------------------
    // Impression lisible, stable, sans dépendre de la configuration globale
    // ------------------------------------------------------------------

    private fun prettyPrint(element: JsonObject): String {
        val sb = StringBuilder()
        printElement(sb, element, 0)
        return sb.toString()
    }

    private fun printElement(sb: StringBuilder, element: JsonElement, depth: Int) {
        val indentation = "  ".repeat(depth)
        val childIndent = "  ".repeat(depth + 1)
        when (element) {
            is JsonObject -> {
                if (element.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append("{\n")
                element.entries.forEachIndexed { index, (key, value) ->
                    sb.append(childIndent).append(JsonPrimitive(key)).append(": ")
                    printElement(sb, value, depth + 1)
                    if (index < element.size - 1) sb.append(",")
                    sb.append("\n")
                }
                sb.append(indentation).append("}")
            }
            is JsonArray -> {
                if (element.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append("[\n")
                element.forEachIndexed { index, value ->
                    sb.append(childIndent)
                    printElement(sb, value, depth + 1)
                    if (index < element.size - 1) sb.append(",")
                    sb.append("\n")
                }
                sb.append(indentation).append("]")
            }
            else -> sb.append(element.toString())
        }
    }
}
