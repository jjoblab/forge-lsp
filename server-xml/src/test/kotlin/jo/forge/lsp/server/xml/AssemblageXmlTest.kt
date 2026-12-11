package jo.forge.lsp.server.xml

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
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PrepareRenameParams
import org.eclipse.lsp4j.RenameParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.engine.xml.adapter.EngineXml
import jo.forge.lsp.model.ModuleKind
import jo.forge.lsp.model.SourceSetEntry
import jo.forge.lsp.model.WorkspaceModel
import jo.forge.lsp.model.WorkspaceModule
import jo.forge.lsp.testing.LspTestHarness
import jo.forge.lsp.testing.ScriptedModelSource

/**
 * Les tests d'ASSEMBLAGE du serveur XML (lot L5) : ForgeLspServer (lsp-core,
 * routage ADR 0007) + EngineXml (moteur + adaptateur) branchés au vrai
 * filage JSON-RPC du harnais — la reprise des scénarios protocoles clés de
 * code-lsp (matrice de capacités honnête, diagnostics publiés aux plages
 * converties, vidage à la fermeture), PLUS les scénarios PROPRES à
 * forge-lsp : le modèle d'espace de travail nourrit l'index des ressources
 * (références résolues, complétion `@string/`, survol déclarant,
 * renommage borné).
 */
class AssemblageXmlTest {

    private lateinit var harnais: LspTestHarness

    @AfterTest
    fun apres() {
        if (::harnais.isInitialized) harnais.close()
    }

    /** Un harnais assemblé avec le moteur XML et le modèle [modele]. */
    private fun assembler(modele: WorkspaceModel?): LspTestHarness {
        val source = ScriptedModelSource(
            LoadedModel(modele, emptyList(), "test", degraded = modele == null)
        )
        harnais = LspTestHarness(source, engines = listOf(EngineXml()))
        harnais.initialize()
        // Le chargement de fond (initialized) est concurrencé par le harnais :
        // workspaceRefresh RECHARGE de façon SYNCHRONE et rediffuse aux
        // moteurs — au retour, le nourrissage du moteur est EN ROUTE (le
        // passeur travaille en fil de fond, ADR 0211 de code-lsp).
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
            DidOpenTextDocumentParams(TextDocumentItem(uri, "xml", 1, texte))
        )
    }

    /**
     * La fixture projet : un espace de travail temporaire avec UN module
     * Android dont les resourceRoots pointent le `res/` réel (values qui
     * déclare `hello`, layout qui existe) — le modèle nourrit l'index.
     */
    private class FixtureProjet {
        val racine: Path = Files.createTempDirectory("assemblage-xml")
        val res: Path = racine.resolve("app/src/main/res")

        init {
            val values = res.resolve("values")
            Files.createDirectories(values)
            Files.writeString(
                values.resolve("strings.xml"),
                "<resources>\n    <string name=\"hello\">Salut</string>\n</resources>",
            )
            Files.createDirectories(res.resolve("layout"))
            Files.writeString(res.resolve("layout/principal.xml"), "<merge/>")
        }

        val layoutUri: String = res.resolve("layout/ecran.xml").toUri().toString()

        fun modele(): WorkspaceModel = WorkspaceModel(
            schemaVersion = "1.0.0",
            workspaceRoot = racine.toString(),
            modules = listOf(
                WorkspaceModule(
                    id = ":app",
                    dir = racine.resolve("app").toString(),
                    kind = ModuleKind.ANDROID_APPLICATION,
                    sourceSets = listOf(
                        SourceSetEntry(
                            name = "main",
                            resourceRoots = listOf(res.toString()),
                            javaRoots = listOf(racine.resolve("app/src/main/java").toString()),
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
    fun `initialize declare les capacites du moteur xml`() {
        val harnais = assembler(null)
        val reponse = harnais.server.initialize(org.eclipse.lsp4j.InitializeParams())
            .get(10, TimeUnit.SECONDS)
        val capacites = reponse.capabilities
        // La fusion a bien eu lieu : le serveur VIDE ne déclare que
        // textDocumentSync — ici la contribution du moteur XML est là.
        assertNotNull(capacites.completionProvider, "completionProvider contribué")
        assertTrue(capacites.completionProvider.triggerCharacters.isNotEmpty(), "déclencheurs de complétion")
        assertTrue(capacites.hoverProvider.getLeft(), "hover servi")
        assertTrue(capacites.definitionProvider.getLeft(), "definitions servies")
        assertTrue(capacites.referencesProvider.getLeft(), "references servies")
        assertTrue(capacites.documentHighlightProvider.getLeft(), "documentHighlight servi")
        assertTrue(capacites.documentSymbolProvider.getLeft(), "documentSymbol servi")
        assertTrue(capacites.foldingRangeProvider.getLeft(), "foldingRange servi")
        assertTrue(capacites.documentFormattingProvider.getLeft(), "formatting servi")
        assertTrue(capacites.documentRangeFormattingProvider.getLeft(), "rangeFormatting servi")
        assertTrue(capacites.renameProvider.getRight().prepareProvider, "rename préparé servi")
        assertEquals(
            listOf("quickfix"),
            capacites.codeActionProvider.getRight().codeActionKinds,
            "actions de code : quickfix",
        )
        assertTrue(capacites.colorProvider.getLeft(), "documentColor servi")
        assertTrue(capacites.selectionRangeProvider.getLeft(), "selectionRange servi")
        assertTrue(capacites.linkedEditingRangeProvider.getLeft(), "linkedEditingRange servi")
        // Chantier H du plan de parité XML — la coloration SÉMANTIQUE :
        // la légende (namespace, resource ; modificateur declaration)
        // et le mode PLEIN document.
        val jetons = capacites.semanticTokensProvider
        assertNotNull(jetons, "semanticTokens annoncé")
        assertEquals(listOf("namespace", "resource"), jetons.legend.tokenTypes)
        assertEquals(listOf("declaration"), jetons.legend.tokenModifiers)
        assertTrue(jetons.full.isLeft, "semanticTokens/full servi")
    }

    /** Les capacités NON servies ne sont PAS annoncées (aucune fantôme). */
    @Test
    fun `les capacites non servies restent silencieuses`() {
        val harnais = assembler(null)
        val capacites = harnais.server.initialize(org.eclipse.lsp4j.InitializeParams())
            .get(10, TimeUnit.SECONDS).capabilities
        assertNull(capacites.codeLensProvider, "codeLens non annoncé")
        assertNull(capacites.inlayHintProvider, "inlayHint non annoncé")
        assertNull(capacites.signatureHelpProvider, "signatureHelp non annoncé")
        assertNull(capacites.workspaceSymbolProvider, "workspaceSymbol non annoncé")
        assertNull(capacites.callHierarchyProvider, "callHierarchy non annoncé")
        assertNull(capacites.typeHierarchyProvider, "typeHierarchy non annoncé")
    }

    // ------------------------------------------------------------------ //
    // Documents : conversion des plages + publication (le chemin protocole
    // de code-lsp, XmlLanguageServerProtocolTest)
    // ------------------------------------------------------------------ //

    @Test
    fun `un document malforme publie ses diagnostics aux plages converties`() {
        val harnais = assembler(null)
        // Balise ouverte jamais fermée : l'erreur vit sur la balise ouvrante
        // de la LIGNE 0 — le nom `<LinearLayout>` occupe 0:1–0:13.
        val uri = "file:///layout.xml"
        ouvrir(uri, "<LinearLayout>\n  <TextView\n")
        val diags = attendreDiagnostics(uri)
        assertTrue(diags.isNotEmpty(), "le XML malformé produit des diagnostics")
        val premier = diags.first()
        assertEquals(0, premier.range.start.line, "ligne de l'erreur")
        assertEquals(1, premier.range.start.character, "colonne de départ (après « < »)")
        assertEquals(0, premier.range.end.line, "ligne de fin")
        assertEquals(13, premier.range.end.character, "colonne de fin (fin du nom)")
    }

    @Test
    fun `didClose vide les marqueurs du client`() {
        val harnais = assembler(null)
        val uri = "file:///layout.xml"
        ouvrir(uri, "<LinearLayout>\n")
        attendreDiagnostics(uri)
        harnais.proxy.textDocumentService.didClose(
            DidCloseTextDocumentParams(TextDocumentIdentifier(uri))
        )
        harnais.attendre(delaiMs = 5_000, message = "la fermeture publie (vide)") {
            harnais.client.diagnostics.any { it.uri == uri && it.diagnostics?.isEmpty() == true }
        }
    }

    // ------------------------------------------------------------------ //
    // Le modèle nourrit le moteur (les scénarios PROPRES à forge-lsp)
    // ------------------------------------------------------------------ //

    /** Attend que l'index des ressources soit nourri (sonde complétion honnête). */
    private fun attendreIndexNourri(fixture: FixtureProjet, delaiMs: Long = 20_000) {
        val uri = fixture.res.resolve("layout/sonde.xml").toUri().toString()
        ouvrir(uri, "<Button android:text=\"@string/he")
        val echeance = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < echeance) {
            val propositions = harnais.proxy.textDocumentService
                .completion(
                    CompletionParams(TextDocumentIdentifier(uri), Position(0, 32)),
                ).get(5, TimeUnit.SECONDS).getRight()?.items ?: emptyList()
            if (propositions.any { it.label == "@string/hello" }) return
            Thread.sleep(100)
        }
        error("l'index des ressources n'a jamais servi @string/hello (nourrissage absent)")
    }

    @Test
    fun `le modele nourrit l'index — une reference resolue reste silencieuse`() {
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        attendreIndexNourri(fixture)
        // La référence DECLARÉE (values/strings.xml) ne produit AUCUN
        // diagnostic de référence non résolue.
        ouvrir(fixture.layoutUri, "<TextView android:text=\"@string/hello\"/>")
        val diags = attendreDiagnostics(fixture.layoutUri)
        assertTrue(
            diags.none { it.message.contains("hello", ignoreCase = true) },
            "la référence déclarée n'est pas signalée : ${diags.map { it.message }}",
        )
    }

    @Test
    fun `une reference inconnue du modele est signalee`() {
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        attendreIndexNourri(fixture)
        ouvrir(fixture.layoutUri, "<TextView android:text=\"@string/inconnu\"/>")
        val diags = attendreDiagnostics(fixture.layoutUri)
        assertTrue(
            diags.any { it.message.contains("inconnu", ignoreCase = true) },
            "la référence inconnue est signalée : ${diags.map { it.message }}",
        )
    }

    @Test
    fun `la completion sert les noms du projet par le protocole`() {
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        attendreIndexNourri(fixture)
        // `@str` en frappe → les TYPES du projet.
        val uri = fixture.layoutUri
        ouvrir(uri, "<Button android:text=\"@str")
        val types = harnais.proxy.textDocumentService
            .completion(CompletionParams(TextDocumentIdentifier(uri), Position(0, 23)))
            .get(10, TimeUnit.SECONDS).getRight()?.items ?: emptyList()
        assertTrue(types.any { it.label == "@string/" }, "le type @string/ est proposé : ${types.map { it.label }}")
        assertTrue(
            types.any { it.label == "@layout/" },
            "le type @layout/ du projet est proposé : ${types.map { it.label }}",
        )
    }

    @Test
    fun `le survol rend le declarant du projet`() {
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        attendreIndexNourri(fixture)
        val source = "<Button android:text=\"@string/hello\""
        ouvrir(fixture.layoutUri, source)
        val survol = harnais.proxy.textDocumentService
            .hover(HoverParams(TextDocumentIdentifier(fixture.layoutUri), Position(0, 28)))
            .get(10, TimeUnit.SECONDS)
        val contenu = survol?.contents?.getRight()?.value
        assertEquals("string « hello » — projet, strings.xml", contenu, "le déclarant projet est rendu")
    }

    @Test
    fun `le renommage borne passe par le protocole`() {
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        attendreIndexNourri(fixture)
        val source = "<TextView android:text=\"@string/hello\"/>"
        ouvrir(fixture.layoutUri, source)
        // prepareRename : la plage du NOM, le placeholder = nom courant.
        val preparable = harnais.proxy.textDocumentService
            .prepareRename(PrepareRenameParams(TextDocumentIdentifier(fixture.layoutUri), Position(0, 28)))
            .get(10, TimeUnit.SECONDS)
        val plage = preparable?.getSecond()
        assertNotNull(plage, "la référence projet est renommable")
        assertEquals("hello", plage.placeholder, "placeholder = nom courant")
        // rename : la DÉCLARATION (values/strings.xml sur disque) + la
        // référence du document OUVERT (bornage assumé S3).
        val renommage = harnais.proxy.textDocumentService
            .rename(
                RenameParams(
                    TextDocumentIdentifier(fixture.layoutUri),
                    Position(0, 28),
                    "salutations",
                ),
            )
            .get(10, TimeUnit.SECONDS)
        val changes = renommage.changes
        assertNotNull(changes, "un WorkspaceEdit en changes")
        assertTrue(
            changes.keys.any { it.endsWith("strings.xml") },
            "la déclaration values est dans l'édition : ${changes.keys}",
        )
        assertTrue(
            changes.keys.contains(fixture.layoutUri),
            "la référence du document ouvert est dans l'édition : ${changes.keys}",
        )
    }
}
