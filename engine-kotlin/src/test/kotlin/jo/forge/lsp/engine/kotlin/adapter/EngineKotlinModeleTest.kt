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
}
