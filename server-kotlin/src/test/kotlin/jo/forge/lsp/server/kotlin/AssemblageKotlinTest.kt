package jo.forge.lsp.server.kotlin

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.TextDocumentSyncKind
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.engine.kotlin.adapter.EngineKotlin
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import jo.forge.lsp.testing.LspTestHarness
import jo.forge.lsp.testing.ScriptedModelSource

/**
 * Les tests d'ASSEMBLAGE du serveur Kotlin (lot L6, étage 1) :
 * ForgeLspServer (lsp-core, routage ADR 0007) + EngineKotlin (moteur +
 * grammaire vendorée + adaptateur) branchés au vrai filage JSON-RPC du
 * harnais — la matrice de capacités honnête (annoncées = servies,
 * participation à la sauvegarde fusionnée), les diagnostics publiés, la
 * complétion membre servie par le protocole, et le scénario PROPRE à
 * forge-lsp : le modèle nourrit les racines sources (le scan inter-fichiers
 * résout le type d'un AUTRE fichier du module).
 */
class AssemblageKotlinTest {

    private lateinit var harnais: LspTestHarness

    @AfterTest
    fun apres() {
        if (::harnais.isInitialized) harnais.close()
    }

    /** Un harnais assemblé avec le moteur Kotlin et le modèle [modele]. */
    private fun assembler(modele: WorkspaceModel?): LspTestHarness {
        val source = ScriptedModelSource(
            LoadedModel(modele, emptyList(), "test", degraded = modele == null)
        )
        harnais = LspTestHarness(source, engines = listOf(EngineKotlin()))
        harnais.initialize()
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
            DidOpenTextDocumentParams(TextDocumentItem(uri, "kotlin", 1, texte))
        )
    }

    /**
     * La fixture projet : un espace de travail temporaire avec UN module
     * Kotlin JVM dont le répertoire porte deux sources (la classe Boite et
     * son consommateur) — le modèle nourrit les racines du scan.
     */
    private class FixtureProjet {
        val racine: Path = Files.createTempDirectory("assemblage-kotlin")
        val module: Path = racine.resolve("app")

        init {
            Files.createDirectories(module.resolve("src/main/kotlin"))
            Files.writeString(
                module.resolve("src/main/kotlin/Boite.kt"),
                "package demo\n\nclass Boite {\n    val contenu: Int = 1\n}\n",
            )
        }

        val consommateur: Path = module.resolve("src/main/kotlin/Consommateur.kt")

        fun modele(): WorkspaceModel = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = module.toString(),
                    kind = ModuleKind.KOTLIN_JVM,
                    sourceSets = listOf(
                        SourceSetEntry(
                            name = "main",
                            kotlinRoots = listOf(module.resolve("src/main/kotlin").toString()),
                        ),
                    ),
                ),
            ),
        )
    }

    // ------------------------------------------------------------------ //
    // Capacités (ADR 0007 : la contribution du moteur fusionne)
    // ------------------------------------------------------------------ //

    @Test
    fun `initialize declare les capacites du moteur kotlin`() {
        val harnais = assembler(null)
        val capacites = harnais.server.initialize(org.eclipse.lsp4j.InitializeParams())
            .get(10, TimeUnit.SECONDS).capabilities
        assertNotNull(capacites.completionProvider, "completionProvider contribué")
        assertTrue(capacites.hoverProvider.getLeft(), "hover servi")
        assertTrue(capacites.signatureHelpProvider != null, "signatureHelp servi")
        assertTrue(capacites.definitionProvider.getLeft(), "definitions servies")
        assertTrue(capacites.referencesProvider.getLeft(), "references servies")
        assertTrue(capacites.documentHighlightProvider.getLeft(), "documentHighlight servi")
        assertTrue(capacites.documentSymbolProvider.getLeft(), "documentSymbol servi")
        assertTrue(capacites.foldingRangeProvider.getLeft(), "foldingRange servi")
        assertTrue(capacites.documentFormattingProvider.getLeft(), "formatting servi")
        assertTrue(capacites.documentRangeFormattingProvider.getLeft(), "rangeFormatting servi")
        assertTrue(capacites.documentOnTypeFormattingProvider != null, "onTypeFormatting servi")
        assertTrue(capacites.renameProvider.getRight().prepareProvider, "rename préparé servi")
        assertNotNull(capacites.codeActionProvider, "codeAction servi")
        assertNotNull(capacites.semanticTokensProvider, "semanticTokens servi")
        assertNotNull(capacites.codeLensProvider, "codeLens servi")
        assertNotNull(capacites.inlayHintProvider, "inlayHint servi")
        assertNotNull(capacites.callHierarchyProvider, "callHierarchy servi")
        assertNotNull(capacites.typeHierarchyProvider, "typeHierarchy servi")
        assertTrue(capacites.colorProvider.getLeft(), "documentColor servi")
        assertTrue(capacites.selectionRangeProvider.getLeft(), "selectionRange servi")
        assertTrue(capacites.linkedEditingRangeProvider.getLeft(), "linkedEditingRange servi")
    }

    /**
     * La PARTICIPATION À LA SAUVEGARDE traverse la fusion (ADR 0009) : le
     * genre reste Incremental (le serveur est maître), mais les options du
     * moteur — save includeText, willSaveWaitUntil (organize imports) —
     * sont annoncées.
     */
    @Test
    fun `les options de sauvegarde du moteur traversent la fusion`() {
        val harnais = assembler(null)
        val capacites = harnais.server.initialize(org.eclipse.lsp4j.InitializeParams())
            .get(10, TimeUnit.SECONDS).capabilities
        val options = capacites.textDocumentSync.getRight()
        assertNotNull(options, "la sync annoncée porte les OPTIONS du moteur")
        assertEquals(TextDocumentSyncKind.Incremental, options.change, "le genre reste Incremental (serveur maître)")
        assertTrue(options.willSaveWaitUntil, "willSaveWaitUntil annoncé (organize imports)")
        assertTrue(options.save?.getRight()?.includeText == true, "save includeText annoncé")
    }

    /** Les capacités NON servies ne sont PAS annoncées (aucune fantôme). */
    @Test
    fun `les capacites non servies restent silencieuses`() {
        val harnais = assembler(null)
        val capacites = harnais.server.initialize(org.eclipse.lsp4j.InitializeParams())
            .get(10, TimeUnit.SECONDS).capabilities
        assertNull(capacites.monikerProvider, "moniker non annoncé")
        assertNull(capacites.inlineValueProvider, "inlineValue non annoncé")
        assertNull(capacites.diagnosticProvider, "diagnostic pull non annoncé (le push est le chemin)")
    }

    // ------------------------------------------------------------------ //
    // Documents : diagnostics publiés, complétion servie
    // ------------------------------------------------------------------ //

    @Test
    fun `un when non exhaustif publie ses diagnostics`() {
        // Le moteur Kotlin exige un nourrissage (une passe) avant de
        // servir : le scénario vit AVEC le modèle — la déclaration enum
        // est un fichier du module, la publication suit la passe
        // (LIVE-REPUBLISH à l'issue, le poll honnête couvre la fenêtre).
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        val source = (
            "package demo\n" +
                "\n" +
                "enum class Couleur { ROUGE, VERT, BLEU }\n" +
                "\n" +
                "fun nom(c: Couleur): String {\n" +
                "    return when (c) {\n" +
                "        Couleur.ROUGE -> \"r\"\n" +
                "        Couleur.VERT -> \"v\"\n" +
                "    }\n" +
                "}\n"
            )
        val fichier = fixture.module.resolve("src/main/kotlin/Couleur.kt")
        Files.writeString(fichier, source)
        val uri = fichier.toUri().toString()
        ouvrir(uri, source)
        val echeance = System.currentTimeMillis() + 60_000
        var diags: List<org.eclipse.lsp4j.Diagnostic> = emptyList()
        while (System.currentTimeMillis() < echeance) {
            diags = harnais.client.diagnostics
                .filter { it.uri == uri }
                .lastOrNull()?.diagnostics ?: emptyList()
            if (diags.isNotEmpty()) break
            Thread.sleep(200)
        }
        assertTrue(
            diags.isNotEmpty(),
            "le when non exhaustif est signalé : ${diags.map { it.message }}",
        )
    }

    @Test
    fun `la completion membre d'une classe du fichier passe par le protocole`() {
        // Le guichet du moteur s'ouvre à l'issue de la passe (nourrissage
        // par le modèle) : poll honnête jusqu'à ce que la complétion serve.
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        val source = (
            "class Modele {\n" +
                "    val nom: String = \"a\"\n" +
                "    fun afficher() { }\n" +
                "    fun demo() {\n" +
                "        val m = Modele()\n" +
                "        m.\n" +
                "    }\n" +
                "}\n"
            )
        val fichier = fixture.module.resolve("src/main/kotlin/Modele.kt")
        Files.writeString(fichier, source)
        val uri = fichier.toUri().toString()
        ouvrir(uri, source)
        val ancre = source.indexOf("m.") + 2
        val ligne = source.substring(0, ancre).count { it == '\n' }
        val colonne = ancre - source.lastIndexOf('\n', ancre - 1) - 1
        val echeance = System.currentTimeMillis() + 60_000
        var labels = emptyList<String>()
        while (System.currentTimeMillis() < echeance) {
            labels = harnais.proxy.textDocumentService
                .completion(CompletionParams(TextDocumentIdentifier(uri), Position(ligne, colonne)))
                .get(10, TimeUnit.SECONDS).getRight()?.items?.map { it.label } ?: emptyList()
            if ("nom" in labels) break
            Thread.sleep(200)
        }
        assertTrue("nom" in labels, "la propriété déclarée se propose : $labels")
        assertTrue("afficher" in labels, "la méthode déclarée se propose : $labels")
    }

    // ------------------------------------------------------------------ //
    // Le modèle nourrit le moteur (le scénario PROPRE à forge-lsp)
    // ------------------------------------------------------------------ //

    /**
     * Le modèle nourrit les RACINES : le type `Boite` déclaré dans UN
     * AUTRE fichier du module (sur disque, fermé) résout par le SCAN — la
     * complétion membre propose `contenu` (inter-fichiers, la palette
     * d'espace du moteur).
     */
    @Test
    fun `le modele nourrit le scan — le type d'un autre fichier resolve`() {
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        val source = (
            "package demo\n" +
                "\n" +
                "fun demo(b: Boite): Int {\n" +
                "    return b.\n" +
                "}\n"
            )
        val uri = fixture.consommateur.toUri().toString()
        Files.writeString(fixture.consommateur, source)
        ouvrir(uri, source)
        val ancre = source.indexOf("b.") + 2
        val ligne = source.substring(0, ancre).count { it == '\n' }
        val colonne = ancre - source.lastIndexOf('\n', ancre - 1) - 1
        // Le scan est ASYNCHRONE (fil dédié du moteur) : poll honnête
        // jusqu'à ce que la palette d'espace connaisse Boite.
        val echeance = System.currentTimeMillis() + 60_000
        var labels = emptyList<String>()
        while (System.currentTimeMillis() < echeance) {
            labels = harnais.proxy.textDocumentService
                .completion(CompletionParams(TextDocumentIdentifier(uri), Position(ligne, colonne)))
                .get(10, TimeUnit.SECONDS).getRight()?.items?.map { it.label } ?: emptyList()
            if ("contenu" in labels) break
            Thread.sleep(200)
        }
        assertTrue(
            "contenu" in labels,
            "le membre de la classe d'un AUTRE fichier du module se propose : $labels",
        )
    }

    // ------------------------------------------------------------------ //
    // Lot L15 — le pont des éditeurs embarqués : le goto par le protocole
    // (le chemin exact de l'aller-à de Pigma)
    // ------------------------------------------------------------------ //

    /**
     * Le GOTO traverse le protocole : la définition du type d'un AUTRE
     * fichier du module (le scan nourri par le modèle) mène au FICHIER
     * QUI DÉCLARE — le chemin exact de `setCodeNavigator` / l'ampoule
     * « Aller à la définition » de Pigma.
     */
    @Test
    fun `le goto traverse le protocole - la definition mene au fichier qui declare`() {
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        val source = (
            "package demo\n" +
                "\n" +
                "fun demo(b: Boite): Int {\n" +
                "    return b.contenu\n" +
                "}\n"
            )
        val uri = fixture.consommateur.toUri().toString()
        Files.writeString(fixture.consommateur, source)
        ouvrir(uri, source)
        // L'ancre : le « Boite » du paramètre (ligne 2, colonne 11).
        val ancre = source.indexOf("Boite")
        val ligne = source.substring(0, ancre).count { it == '\n' }
        val colonne = ancre - source.lastIndexOf('\n', ancre - 1) - 1
        // Le scan inter-fichiers est ASYNCHRONE (fil dédié) : poll honnête
        // jusqu'à ce que la définition réponde.
        val echeance = System.currentTimeMillis() + 60_000
        var cible: org.eclipse.lsp4j.Location? = null
        while (System.currentTimeMillis() < echeance) {
            val reponse = harnais.proxy.textDocumentService.definition(
                org.eclipse.lsp4j.DefinitionParams(TextDocumentIdentifier(uri), Position(ligne, colonne))
            ).get(15, TimeUnit.SECONDS)
            cible = reponse?.left?.firstOrNull()
            if (cible != null) break
            Thread.sleep(200)
        }
        assertNotNull(cible, "la définition répond par le protocole")
        assertEquals(
            fixture.module.resolve("src/main/kotlin/Boite.kt").toUri().toString(),
            cible.uri,
            "le goto mène au FICHIER qui déclare (Boite.kt)",
        )
    }
}
