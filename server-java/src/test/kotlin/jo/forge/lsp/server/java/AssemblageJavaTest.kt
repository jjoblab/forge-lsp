package jo.forge.lsp.server.java

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DocumentDiagnosticParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.engine.java.adapter.EngineJava
import jo.forge.lsp.model.AndroidInfo
import jo.forge.lsp.model.BuildFeatures
import jo.forge.lsp.model.DependencyEntry
import jo.forge.lsp.model.DependencyKind
import jo.forge.lsp.model.ModuleDependencies
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import jo.forge.lsp.testing.LspTestHarness
import jo.forge.lsp.testing.ScriptedModelSource

/**
 * Les tests d'ASSEMBLAGE du serveur Java (lot L4) : ForgeLspServer (lsp-core,
 * routage ADR 0007) + EngineJava (moteur + adaptateur) branchés au vrai
 * filage JSON-RPC du harnais — la reprise des scénarios protocoles clés de
 * code-lsp (diagnostics publiés et tirés, complétion), PLUS les scénarios
 * PROPRES à forge-lsp : le modèle d'espace de travail nourrit les contextes
 * du moteur (classpath du module, contrat Android → classes light R).
 */
class AssemblageJavaTest {

    private lateinit var harnais: LspTestHarness

    @AfterTest
    fun apres() {
        if (::harnais.isInitialized) harnais.close()
    }

    /** Un harnais assemblé avec le moteur Java et le modèle [modele]. */
    private fun assembler(modele: WorkspaceModel?): LspTestHarness {
        val source = ScriptedModelSource(
            LoadedModel(modele, emptyList(), "test", degraded = modele == null)
        )
        harnais = LspTestHarness(source, engines = listOf(EngineJava()))
        harnais.initialize()
        // Le chargement de fond (initialized) est concurrencé par le harnais :
        // workspaceRefresh RECHARGE de façon SYNCHRONE et rediffuse aux
        // moteurs — au retour, les contextes du moteur sont nourris.
        harnais.proxy.workspaceRefresh().get(10, TimeUnit.SECONDS)
        return harnais
    }

    /** Attend la première publication de diagnostics pour l'URI (poll honnête). */
    private fun attendreDiagnostics(uri: String, delaiMs: Long = 15_000): List<org.eclipse.lsp4j.Diagnostic> {
        val echeance = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < echeance) {
            val publiee = harnais.client.diagnostics.firstOrNull { it.uri == uri }
            if (publiee != null) return publiee.diagnostics ?: emptyList()
            Thread.sleep(50)
        }
        error("aucune publication de diagnostics pour $uri")
    }

    private fun ouvrir(uri: String, texte: String) {
        harnais.proxy.textDocumentService.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem(uri, "java", 1, texte))
        )
    }

    // ------------------------------------------------------------------ //
    // Capacités (ADR 0007 : la contribution du moteur fusionne)
    // ------------------------------------------------------------------ //

    @Test
    fun `initialize declare les capacites du moteur java`() {
        val harnais = assembler(null)
        // La fusion a bien eu lieu : le serveur VIDE ne déclare que
        // textDocumentSync — ici la contribution du moteur Java est là.
        val reponse = harnais.server.initialize(org.eclipse.lsp4j.InitializeParams())
            .get(10, TimeUnit.SECONDS)
        assertNotNull(reponse.capabilities.completionProvider, "completionProvider contribué")
        assertNotNull(reponse.capabilities.hoverProvider, "hoverProvider contribué")
        assertNotNull(reponse.capabilities.diagnosticProvider, "diagnosticProvider contribué")
        assertNotNull(reponse.capabilities.renameProvider, "renameProvider contribué")
    }

    // ------------------------------------------------------------------ //
    // Diagnostics : publication push (le chemin historique) et pull (3.17)
    // ------------------------------------------------------------------ //

    @Test
    fun `un document en erreur publie ses diagnostics`() {
        val repertoire = Files.createTempDirectory("assemblage-java")
        val fichier = repertoire.resolve("Main.java")
        Files.writeString(fichier, "public class Main {\n    Inexistant champ;\n}\n")
        val harnais = assembler(null)
        val uri = fichier.toUri().toString()
        ouvrir(uri, Files.readString(fichier))
        val diags = attendreDiagnostics(uri)
        assertTrue(
            diags.any { it.message.contains("Inexistant") || it.message.contains("cannot be resolved") },
            "le symbole non résolu est signalé : ${diags.map { it.message }}"
        )
    }

    @Test
    fun `un document sain tire un rapport vide (pull diagnostics)`() {
        val repertoire = Files.createTempDirectory("assemblage-java")
        val fichier = repertoire.resolve("Ok.java")
        Files.writeString(fichier, "public class Ok {\n    int un = 1;\n}\n")
        val harnais = assembler(null)
        val uri = fichier.toUri().toString()
        ouvrir(uri, Files.readString(fichier))
        attendreDiagnostics(uri) // la publication initiale prouve que le moteur a tourné
        val rapport = harnais.proxy.textDocumentService.diagnostic(
            DocumentDiagnosticParams(TextDocumentIdentifier(uri))
        ).get(10, TimeUnit.SECONDS)
        val complet = rapport.relatedFullDocumentDiagnosticReport
        assertNotNull(complet, "la forme COMPLETE est rendue")
        assertTrue(
            complet.items.isEmpty(),
            "aucun diagnostic attendu : ${complet.items.map { it.message }}"
        )
    }

    // ------------------------------------------------------------------ //
    // Complétion par le vrai protocole (le routeur lsp-core → adaptateur)
    // ------------------------------------------------------------------ //

    @Test
    fun `la completion sert les membres par le protocole`() {
        val repertoire = Files.createTempDirectory("assemblage-java")
        val fichier = repertoire.resolve("Main.java")
        val texte = "public class Main {\n    void m() {\n        String t = \"\";\n        t.\n    }\n}\n"
        Files.writeString(fichier, texte)
        val harnais = assembler(null)
        val uri = fichier.toUri().toString()
        ouvrir(uri, texte)
        // Le caret juste après « t. » (ligne 3, colonne 10).
        val params = CompletionParams(TextDocumentIdentifier(uri), Position(3, 10))
        val reponse = harnais.proxy.textDocumentService.completion(
            params
        ).get(15, TimeUnit.SECONDS)
        val items = reponse.left ?: reponse.right.items
        assertTrue(
            items.any { it.label.startsWith("length") || it.label.startsWith("isEmpty") },
            "les membres de String sont servis : ${items.take(5).map { it.label }}"
        )
    }

    // ------------------------------------------------------------------ //
    // Le MODÈLE nourrit le moteur : classpath du module (jar du modèle)
    // ------------------------------------------------------------------ //

    @Test
    fun `le classpath du module du modele resout les symboles`() {
        // Le jar ecj-art (binaire consommé par le moteur) sert de dépendance
        // RÉELLE : ses shims jo.forge.ecjart.compat.VersionJava ne sont
        // résolus QUE si le classpath du modèle atteint le moteur.
        // Le jar ecj-art DU CLASSPATH de test (le codeSource de la classe —
        // mavenLocal/Gradle cache en local, JitPack en CI : même artefact).
        val jar = Path.of(
            org.eclipse.jdt.internal.compiler.env.INameEnvironment::class.java
                .protectionDomain.codeSource.location.toURI()
        )
        assertTrue(Files.isRegularFile(jar), "le jar ecj-art doit être sur le classpath ($jar)")
        val racine = Files.createTempDirectory("module-modele")
        val sources = Files.createDirectories(racine.resolve("src"))
        val fichier = sources.resolve("Main.java")
        Files.writeString(fichier, "import jo.forge.ecjart.compat.VersionJava;\n\npublic class Main {\n    VersionJava v;\n}\n")

        val modele = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = racine.toString(),
                    kind = ModuleKind.JAVA_LIBRARY,
                    sourceSets = listOf(SourceSetEntry(name = "main", javaRoots = listOf(sources.toString()))),
                    dependencies = ModuleDependencies(
                        compile = listOf(DependencyEntry(path = jar.toString(), kind = DependencyKind.JAR))
                    ),
                )
            ),
        )
        val harnais = assembler(modele)
        val uri = fichier.toUri().toString()
        ouvrir(uri, Files.readString(fichier))
        val diags = attendreDiagnostics(uri)
        assertEquals(
            emptyList(),
            diags.filter { it.message.contains("VersionJava") || it.message.contains("jo.forge.ecjart") },
            "le symbole du jar du modèle est résolu (diagnostics restants : ${diags.map { it.message }})"
        )
    }

    // ------------------------------------------------------------------ //
    // Le contrat Android du modèle → classes light R, BuildConfig, Binding
    // (V-B, ADR 0020/0021)
    // ------------------------------------------------------------------ //

    @Test
    fun `le contrat android du modele fabrique R BuildConfig et le binding`() {
        val racine = Files.createTempDirectory("module-android")
        // Le paquet source suit le NAMESPACE (comme un vrai projet Android :
        // R vit dans le paquet du namespace, la source y déclare son package).
        val sources = Files.createDirectories(racine.resolve("src").resolve("com").resolve("exemple").resolve("app"))
        val res = Files.createDirectories(racine.resolve("res").resolve("values"))
        val layouts = Files.createDirectories(racine.resolve("res").resolve("layout"))
        Files.writeString(
            res.resolve("strings.xml"),
            "<resources>\n    <string name=\"salut\">Bonjour</string>\n</resources>\n"
        )
        Files.writeString(
            layouts.resolve("activity_main.xml"),
            "<?xml version=\"1.0\"?>\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\"\n    android:layout_height=\"match_parent\">\n\n    <TextView\n        android:id=\"@+id/text_titre\"\n        android:layout_width=\"wrap_content\"\n        android:layout_height=\"wrap_content\" />\n</LinearLayout>\n"
        )
        val fichier = sources.resolve("Main.java")
        // Les trois classes light du contrat (V-B) : R (ressources du
        // module), BuildConfig (drapeau AGP 8), le binding du layout
        // (déclaration — l'accès aux vues exige la plateforme, testé
        // ci-dessous avec le SDK).
        Files.writeString(
            fichier,
            "package com.exemple.app;\n\nimport com.exemple.app.databinding.ActivityMainBinding;\n\npublic class Main {\n    int titre = R.string.salut;\n    boolean debug = BuildConfig.DEBUG;\n    ActivityMainBinding binding;\n}\n"
        )

        val modele = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = racine.toString(),
                    kind = ModuleKind.ANDROID_APPLICATION,
                    sourceSets = listOf(SourceSetEntry(name = "main", javaRoots = listOf(sources.toString()))),
                    android = AndroidInfo(
                        namespace = "com.exemple.app",
                        resourceDirs = listOf(racine.resolve("res").toString()),
                        buildFeatures = BuildFeatures(viewBinding = true, buildConfig = true),
                    ),
                )
            ),
        )
        val harnais = assembler(modele)
        val uri = fichier.toUri().toString()
        ouvrir(uri, Files.readString(fichier))
        val diags = attendreDiagnostics(uri)
        assertEquals(
            emptyList(),
            diags.filter { it.severity == org.eclipse.lsp4j.DiagnosticSeverity.Error },
            "R, BuildConfig et ActivityMainBinding résolvent par les classes light (diagnostics : ${diags.map { it.message }})"
        )
    }

    @Test
    fun `le binding expose ses vues avec la plateforme du modele`() {
        // La plateforme du modèle (platformJar) atteint-elle le classpath du
        // moteur ? L'accès au champ du binding exige android.widget.TextView
        // (le type de la vue du layout). SDK absent (CI GitHub) : sauté
        // honnêtement — même convention que les fixtures Android de L7.
        org.junit.jupiter.api.Assumptions.assumeTrue(
            Files.isRegularFile(PLATFORME_34),
            "platforms/android-34 absent — l'accès aux vues du binding n'est pas vérifiable"
        )
        val racine = Files.createTempDirectory("module-android-plateforme")
        val sources = Files.createDirectories(racine.resolve("src").resolve("com").resolve("exemple").resolve("app"))
        val layouts = Files.createDirectories(racine.resolve("res").resolve("layout"))
        Files.writeString(
            layouts.resolve("activity_main.xml"),
            "<?xml version=\"1.0\"?>\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\"\n    android:layout_height=\"match_parent\">\n\n    <TextView\n        android:id=\"@+id/text_titre\"\n        android:layout_width=\"wrap_content\"\n        android:layout_height=\"wrap_content\" />\n</LinearLayout>\n"
        )
        val fichier = sources.resolve("Main.java")
        Files.writeString(
            fichier,
            "package com.exemple.app;\n\nimport com.exemple.app.databinding.ActivityMainBinding;\n\npublic class Main {\n    ActivityMainBinding binding;\n\n    android.widget.TextView vue() {\n        return binding.textTitre;\n    }\n}\n"
        )

        val modele = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = racine.toString(),
                    kind = ModuleKind.ANDROID_APPLICATION,
                    sourceSets = listOf(SourceSetEntry(name = "main", javaRoots = listOf(sources.toString()))),
                    android = AndroidInfo(
                        namespace = "com.exemple.app",
                        resourceDirs = listOf(racine.resolve("res").toString()),
                        buildFeatures = BuildFeatures(viewBinding = true),
                        platformJar = PLATFORME_34.toString(),
                    ),
                )
            ),
        )
        val harnais = assembler(modele)
        val uri = fichier.toUri().toString()
        ouvrir(uri, Files.readString(fichier))
        val diags = attendreDiagnostics(uri)
        assertEquals(
            emptyList(),
            diags.filter { it.severity == org.eclipse.lsp4j.DiagnosticSeverity.Error },
            "binding.textTitre résout (TextView vient du platformJar du modèle) — diagnostics : ${diags.map { it.message }}"
        )
    }

    private companion object {
        /** La plateforme du bac à sable (même convention que les fixtures L7). */
        private val PLATFORME_34: Path =
            Path.of("/home/z/my-project/tools/android-sdk/platforms/android-34/android.jar")
    }
}
