package jo.forge.lsp.provider.static

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.model.ModelDiagnostic
import jo.forge.lsp.model.ModelDiagnosticSeverity
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.ValidationProblem
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import jo.forge.lsp.model.Severity

/**
 * La détection par conventions (§6.1, mode sans modèle) : quand aucun
 * fichier de modèle n'existe, le serveur continue en mode LIMITÉ et LE DIT
 * — racines standard, aucun classpath externe.
 *
 * Règles (du plus spécifique au plus général) :
 * 1. la racine elle-même a `src/main/java` ou `src/main/kotlin` → un
 *    module `:app` ;
 * 2. sinon, chaque répertoire de PREMIER NIVEAU portant `src/main/java`
 *    ou `src/main/kotlin` devient un module (`:core`, `:app`…) ;
 * 3. `AndroidManifest.xml` sous `src/main` et un `res/` → fait Android.
 */
public object Conventions {

    /** Le résultat de la détection : un modèle (toujours dégradé) ou null si rien ne ressemble à du code. */
    public data class Detection(
        public val model: WorkspaceModel,
        public val problems: List<ValidationProblem>,
    )

    /** Détecte un espace de travail par conventions ; null si le répertoire ne ressemble à rien. */
    public fun detect(root: Path): Detection? {
        val absoluteRoot = root.toAbsolutePath()
        val modules = mutableListOf<WorkspaceModule>()

        // 1. La racine est-elle elle-même un module ?
        if (hasSources(absoluteRoot)) {
            modules.add(moduleByConventions(":app", absoluteRoot))
        } else {
            // 2. Les répertoires de premier niveau.
            val candidates = if (Files.isDirectory(absoluteRoot)) {
                Files.list(absoluteRoot).use { stream ->
                    stream.filter { Files.isDirectory(it) }
                        .filter { hasSources(it) }
                        .sorted()
                        .toList()
                }
            } else {
                emptyList()
            }
            candidates.forEach { directory ->
                val id = ":" + directory.fileName.toString().replace(Regex("[^A-Za-z0-9_.-]"), "_")
                modules.add(moduleByConventions(id, directory))
            }
        }

        if (modules.isEmpty()) return null
        val diagnostic = ModelDiagnostic(
            severity = ModelDiagnosticSeverity.INFO,
            message = "aucun modèle d'espace de travail : conventions appliquées " +
                "(mode limité — pas de classpath externe, racines standard seulement)",
        )
        val model = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = absoluteRoot.toString(),
            generator = null,
            modules = modules,
            diagnostics = listOf(diagnostic),
        )
        return Detection(
            model,
            listOf(
                ValidationProblem(
                    Severity.NOTE,
                    "/",
                    "mode sans modèle : conventions détectées (${modules.size} module(s))",
                )
            ),
        )
    }

    private fun hasSources(directory: Path): Boolean =
        Files.isDirectory(directory.resolve("src/main/java")) ||
            Files.isDirectory(directory.resolve("src/main/kotlin"))

    private fun moduleByConventions(id: String, directory: Path): WorkspaceModule {
        val main = directory.resolve("src/main")
        val javaRoots = listOfNotNull(main.resolve("java").takeIf { Files.isDirectory(it) }?.toString())
        val kotlinRoots = listOfNotNull(main.resolve("kotlin").takeIf { Files.isDirectory(it) }?.toString())
        val resourceRoots = listOfNotNull(main.resolve("resources").takeIf { Files.isDirectory(it) }?.toString())
        val manifest = main.resolve("AndroidManifest.xml")
        val androidVu = Files.isRegularFile(manifest)

        val sourceSet = SourceSetEntry(
            name = "main",
            javaRoots = javaRoots,
            kotlinRoots = kotlinRoots,
            resourceRoots = resourceRoots,
        )
        val test = directory.resolve("src/test")
        val sourceSets = mutableListOf(sourceSet)
        if (Files.isDirectory(test.resolve("java")) || Files.isDirectory(test.resolve("kotlin"))) {
            sourceSets.add(
                SourceSetEntry(
                    name = "test",
                    javaRoots = listOfNotNull(test.resolve("java").takeIf { Files.isDirectory(it) }?.toString()),
                    kotlinRoots = listOfNotNull(test.resolve("kotlin").takeIf { Files.isDirectory(it) }?.toString()),
                    dependsOn = listOf("main"),
                )
            )
        }

        if (androidVu) {
            // Manifeste vu mais kind non prétendu : sans namespace, un kind
            // android serait un fait inventé (dégradation honnête).
        }
        return WorkspaceModule(
            id = id,
            dir = directory.toString(),
            kind = if (kotlinRoots.isNotEmpty() && javaRoots.isEmpty()) ModuleKind.KOTLIN_JVM else ModuleKind.JAVA_LIBRARY,
            sourceSets = sourceSets,
        )
    }
}
