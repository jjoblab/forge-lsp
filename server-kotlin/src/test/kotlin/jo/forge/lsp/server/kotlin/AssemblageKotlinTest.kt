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
     * CHANTIER A (plan de parité Kotlin) — les DÉCLENCHEURS annoncés : le
     * `@` des annotations rejoint le point et la parenthèse. Un éditeur qui
     * interroge au caractère déclencheur ouvre l'ensemble des annotations
     * dès le `@` tapé.
     */
    @Test
    fun `les caracteres declencheurs de completion portent le arobase`() {
        val harnais = assembler(null)
        val capacites = harnais.server.initialize(org.eclipse.lsp4j.InitializeParams())
            .get(10, TimeUnit.SECONDS).capabilities
        val declencheurs = capacites.completionProvider.triggerCharacters
        assertNotNull(declencheurs, "triggerCharacters annoncés")
        assertTrue("." in declencheurs, "le point déclenche (membres) : $declencheurs")
        assertTrue("(" in declencheurs, "la parenthèse déclenche (arguments) : $declencheurs")
        assertTrue("@" in declencheurs, "l'arobase déclenche (annotations) : $declencheurs")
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

    /**
     * CHANTIER A (plan de parité Kotlin) — L'HONNÊTETÉ DU PLAFOND au
     * protocole : le régime de NOM plafonne l'affichage (120) ; quand
     * l'espace de candidats le DÉPASSE, le `isIncomplete` de la liste LSP
     * dit VRAI (un client générique doit RE-QUESTIONNER à la frappe
     * suivante au lieu de rétrécir localement une liste qui manquait des
     * candidats). Le miroir : un espace qui TIENT dans le plafond reste
     * « complète ».
     */
    @Test
    fun `la completion plafonnee avoue son incomplete au protocole`() {
        val fixture = FixtureProjet()
        val harnais = assembler(fixture.modele())
        // 150 fonctions de premier niveau : l'espace de NOM (les appelables
        // du projet + les locaux + les mots-clés du repli) dépasse le
        // plafond d'affichage du régime.
        val declarations = (0 until 150).joinToString("\n") {
            "fun fonction%03d(): Int = %d".format(it, it)
        }
        val source = (
            "package demo\n" +
                "\n" +
                "$declarations\n" +
                "\n" +
                "fun demo(): Int {\n" +
                "    \n" +
                "}\n"
            )
        val fichier = fixture.module.resolve("src/main/kotlin/Grand.kt")
        Files.writeString(fichier, source)
        val uri = fichier.toUri().toString()
        ouvrir(uri, source)
        // Le caret au début du corps de demo() : préfixe VIDE (l'univers
        // entier du régime de NOM), sur LA MÊME LIGNE que le corps.
        val ancre = source.indexOf("    \n")
        val ligne = source.substring(0, ancre).count { it == '\n' }
        val colonne = 4
        val echeance = System.currentTimeMillis() + 60_000
        var labels: List<String> = emptyList()
        var incomplete = false
        while (System.currentTimeMillis() < echeance) {
            val liste = harnais.proxy.textDocumentService
                .completion(CompletionParams(TextDocumentIdentifier(uri), Position(ligne, colonne)))
                .get(10, TimeUnit.SECONDS).getRight()
            labels = liste?.items?.map { it.label } ?: emptyList()
            incomplete = liste?.isIncomplete == true
            if ("fonction000" in labels && (incomplete || labels.isNotEmpty())) break
            Thread.sleep(200)
        }
        assertTrue("fonction000" in labels, "les appelables du projet se proposent : ${labels.size} items")
        assertTrue(incomplete, "la liste plafonnée avoue incomplete (l'espace dépasse 120)")

        // Le MIROIR : un espace qui TIENT dans le plafond reste complet —
        // dans UN AUTRE espace de travail (l'univers du régime de NOM se
        // construit à l'échelle du MODULE : le petit fichier partagerait
        // sinon les 150 appelables du grand).
        val fixturePetite = FixtureProjet()
        // Le premier harnais se FERME ici : assembler() replace le champ
        // que @AfterTest ferme (le premier ne doit pas fuir ses fils).
        harnais.close()
        val harnaisPetit = assembler(fixturePetite.modele())
        val petit = (
            "package demo\n" +
                "\n" +
                "fun seule(): Int = 1\n" +
                "\n" +
                "fun demo(): Int {\n" +
                "    se\n" +
                "}\n"
            )
        val fichierPetit = fixturePetite.module.resolve("src/main/kotlin/Petit.kt")
        Files.writeString(fichierPetit, petit)
        val uriPetit = fichierPetit.toUri().toString()
        harnaisPetit.proxy.textDocumentService.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem(uriPetit, "kotlin", 1, petit))
        )
        // Préfixe « se » : l'espace (la locale seules par préfixe + les
        // mots-clés « sealed/super/suspend » + les types « se… ») TIENT
        // dans le plafond — à préfixe VIDE le catalogue (80) + les
        // mots-clés (44) le dépassent déjà à eux seuls.
        val ancrePetit = petit.indexOf("se\n")
        val lignePetit = petit.substring(0, ancrePetit).count { it == '\n' }
        val listePetite = harnaisPetit.proxy.textDocumentService
            .completion(CompletionParams(TextDocumentIdentifier(uriPetit), Position(lignePetit, 6)))
            .get(10, TimeUnit.SECONDS).getRight()
        assertTrue(
            listePetite?.isIncomplete != true,
            "l'espace qui tient dans le plafond reste complet (${listePetite?.items?.size} items)",
        )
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
