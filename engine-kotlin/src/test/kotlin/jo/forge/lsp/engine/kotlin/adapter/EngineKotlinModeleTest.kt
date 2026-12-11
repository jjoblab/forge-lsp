// CodeIDE — les faits Android du modèle au classpath du moteur Kotlin (le
// correctif du rapport appareil du 2026-12-09). Code NEUF jjoblab.
package jo.forge.lsp.engine.kotlin.adapter

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.model.AndroidInfo
import jo.forge.lsp.model.DependencyEntry
import jo.forge.lsp.model.DependencyKind
import jo.forge.lsp.model.ModuleDependencies
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Le modèle ÉMIS (chantier 8, forge 0.4.11+) porte la plateforme Android en
 * FAIT du module (`android.platformJar`), pas en dépendance de compilation —
 * le moteur Java la consomme depuis toujours (`jarsDuModule`), le moteur
 * Kotlin ne la lisait JAMAIS : la complétion d'import « android. » rendait
 * une liste VIDE honnête. Le correctif : `classpathDuModele` rend le miroir
 * — le `platformJar` et le `rClassJar` voyagent EN TÊTE des entrées.
 */
class EngineKotlinModeleTest {

    @org.junit.jupiter.api.io.TempDir
    lateinit var racine: Path

    /** Le jar android du classpath de test (il porte `android.util.Log`). */
    private fun jarAndroid(): Path = Path.of(
        android.util.Log::class.java.protectionDomain
            .codeSource.location.toURI(),
    )

    /** Le jar kotlin-stdlib du classpath de test. */
    private fun jarStdlib(): Path = Path.of(
        kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
            .codeSource.location.toURI(),
    )

    /** Un module application Android au répertoire temporaire. */
    private fun module(platform: String?, vararg deps: DependencyEntry): WorkspaceModule {
        val dossier = racine.resolve("app")
        Files.createDirectories(dossier)
        return WorkspaceModule(
            id = ":app",
            dir = dossier.toString(),
            kind = ModuleKind.ANDROID_APPLICATION,
            android = if (platform != null) {
                AndroidInfo(namespace = "com.exemple.mykt", platformJar = platform)
            } else {
                null
            },
            dependencies = ModuleDependencies(compile = deps.toList()),
        )
    }

    @Test
    fun `les faits android nourrissent le classpath en tete`() {
        val adapter = EngineKotlin()
        val modele = WorkspaceModel(
            schemaVersion = "1.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                module(
                    jarAndroid().toString(),
                    DependencyEntry(path = jarStdlib().toString(), kind = DependencyKind.JAR),
                ),
            ),
        )
        val classpath = adapter.classpathDuModele(modele)
        assertEquals(
            jarAndroid().toString(),
            classpath.entries.first().path,
            "la plateforme voyage EN TÊTE du classpath (le régime pré-plateforme)",
        )
        assertTrue(
            classpath.entries.any { it.path == jarStdlib().toString() },
            "les dépendances de compilation suivent la plateforme",
        )
    }

    @Test
    fun `sans faits android le classpath ne change pas`() {
        val adapter = EngineKotlin()
        val modele = WorkspaceModel(
            schemaVersion = "1.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                module(null, DependencyEntry(path = jarStdlib().toString(), kind = DependencyKind.JAR)),
            ),
        )
        val classpath = adapter.classpathDuModele(modele)
        assertEquals(1, classpath.entries.size, "aucun fait android, aucune entrée de plus")
        assertEquals(jarStdlib().toString(), classpath.entries.first().path)
    }

    /**
     * Le correctif du rapport d'appareil du 2026-12-11 (« binding. ne
     * complète jamais ») : les racines DÉCLARÉES des source sets
     * (`src/main/java`, `src/main/kotlin`) NOURRISSENT le classpath —
     * `ClassesSynthetic.srcMainOf` exige une racine qui FINIT par
     * `java`/`kotlin` SOUS `main` (la convention AGP) ; la racine
     * RÉPERTOIRE DU MODULE d'avant échouait toujours : R, BuildConfig et
     * les ViewBinding synthétiques restaient VIDE.
     */
    @Test
    fun `les racines declarees des source sets nourrissent le classpath`() {
        val adapter = EngineKotlin()
        val javaRoot = racine.resolve("app/src/main/java")
        val kotlinRoot = racine.resolve("app/src/main/kotlin")
        val testRoot = racine.resolve("app/src/test/java")
        Files.createDirectories(javaRoot)
        Files.createDirectories(kotlinRoot)
        Files.createDirectories(testRoot)
        val dossier = racine.resolve("app")
        val modele = WorkspaceModel(
            schemaVersion = "1.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = dossier.toString(),
                    kind = ModuleKind.ANDROID_APPLICATION,
                    sourceSets = listOf(
                        SourceSetEntry(
                            name = "main",
                            javaRoots = listOf(javaRoot.toString()),
                            kotlinRoots = listOf(kotlinRoot.toString()),
                        ),
                        SourceSetEntry(
                            name = "test",
                            javaRoots = listOf(testRoot.toString()),
                        ),
                    ),
                ),
            ),
        )
        val classpath = adapter.classpathDuModele(modele)
        assertEquals(
            listOf(javaRoot.toString(), kotlinRoot.toString(), testRoot.toString()),
            classpath.rootsSources,
            "les racines DÉCLARÉES voyagent (src/main/java alimente srcMainOf des synthétiques)",
        )
        assertTrue(
            classpath.rootsSources.none { it == dossier.toString() },
            "le répertoire du module ne DOUBLE plus la marche des racines déclarées",
        )
    }

    /** Le REPLI du mode conventions : un modèle SANS source sets garde la racine répertoire d'avant. */
    @Test
    fun `sans source sets la racine repertoire du module reste`() {
        val adapter = EngineKotlin()
        val modele = WorkspaceModel(
            schemaVersion = "1.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                module(null, DependencyEntry(path = jarStdlib().toString(), kind = DependencyKind.JAR)),
            ),
        )
        val classpath = adapter.classpathDuModele(modele)
        assertEquals(
            listOf(racine.resolve("app").toString()),
            classpath.rootsSources,
            "un module sans source sets vit en mode conventions (racine répertoire)",
        )
    }
}
