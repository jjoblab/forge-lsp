// forge-lsp — preuves du CHANTIER Q au BANC D'ADAPTATEUR : le
// `labelDetails.description` du protocole porte le FQN DU PROPRIÉTAIRE
// sous le nom des membres (`Arrangement` sous `End`), la FEUILLE du
// binaire en badge (`Horizontal`, jamais `Arrangement$Horizontal`) ; le
// CHANTIER A (l'auto-import du `Modifier` du classpath) y éprouve sa
// CHAÎNE ENTIÈRE au protocole : la complétion pose `data.import`, le
// RESOLVE rend l'additionalTextEdit qui insère la directive — et ne la
// rend PLUS quand l'import y figure déjà (le garde anti-doublon de la
// boucle). Code NEUF jjoblab (banc d'adaptateur).
package jo.forge.lsp.engine.kotlin.adapter

import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.session.KotlinLanguageEngineCore
import jo.forge.lsp.engine.kotlin.session.SessionLanguageKotlinDocuments
import jo.forge.lsp.engine.kotlin.session.ToolsJarFixture
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * Chantier Q — LA RANGÉE À DEUX LIGNES DES MEMBRES + la chaîne
 * d'AUTO-IMPORT du chantier A au protocole : `labelDetails.description`
 * porte l'ORIGINE sous le nom (le FQN du PROPRIÉTAIRE déclarant d'un
 * membre — le terrain : « En tapant `Arrangement.` End, Start… devrait
 * aussi afficher le fqn comme [l'éditeur de référence] »).
 */
class ChantierQRangeeMembresTest {

    /** La racine temporaire du jar de fixture. */
    @TempDir
    lateinit var racine: java.nio.file.Path

    /** Le jar kotlin-stdlib du classpath de test. */
    private fun jarStdlib(): java.io.File = java.io.File(
        kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
            .codeSource.location.toURI(),
    )

    /**
     * Le jar de fixture du chantier Q : l'objet `exo.layout.Arrangement`
     * (End/Start de type binaire `Arrangement$Horizontal`, spacedBy, les
     * imbriquées Horizontal/Vertical) et la classe `exo.ui.Modifier` —
     * le terrain exact du retour de l'auto-import.
     */
    private fun jarFixture(): java.io.File =
        ToolsJarFixture.Batisseur()
            .classe(
                "exo.layout.Arrangement", null,
                ToolsJarFixture.fieldStatic("INSTANCE", "Lexo/layout/Arrangement;"),
                ToolsJarFixture.field("End", "Lexo/layout/Arrangement\$Horizontal;"),
                ToolsJarFixture.field("Start", "Lexo/layout/Arrangement\$Horizontal;"),
                ToolsJarFixture.method("spacedBy", "(I)Lexo/layout/Dp;"),
            )
            .classe("exo.layout.Arrangement\$Horizontal", null)
            .classe("exo.layout.Arrangement\$Vertical", null)
            .classe("exo.layout.Dp", null)
            .classe("exo.ui.Modifier", null)
            .write(racine, "fixture-chantier-q.jar")

    private fun monter(): ServiceDocumentsKotlin {
        val moteur = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(jarStdlib(), jarFixture()).mapIndexed { rang, jar ->
                EntryClasspathKotlin(KindEntryKotlin.JAR, jar.path, "q:$rang:${jar.name}")
            },
            rootsSources = emptyList(),
        )
        moteur.definirClasspath(classpath)
        val adaptateur = ServiceDocumentsKotlin(KotlinLanguageEngineService.unique)
        adaptateur.installer()
        (adaptateur.sessionLive() as SessionLanguageKotlinDocuments)
            .definirClasspath(classpath)
        val session = adaptateur.sessionLive() as SessionLanguageKotlinDocuments
        val limite = System.currentTimeMillis() + 120_000
        while (session.indexSiPret() == null) {
            if (System.currentTimeMillis() > limite) {
                throw AssertionError("la passe du moteur n'a pas publié (guichet toujours muet)")
            }
            Thread.sleep(10)
        }
        return adaptateur
    }

    /** La position LSP d'un offset du source. */
    private fun position(source: String, offset: Int): Position {
        var ligne = 0
        var debutLigne = 0
        for (at in 0 until offset) {
            if (source[at] == '\n') {
                ligne++
                debutLigne = at + 1
            }
        }
        return Position(ligne, offset - debutLigne)
    }

    @Test
    fun `les-membres-portent-le-fqn-du-proprietaire-en-description`() {
        val adaptateur = monter()
        try {
            val source = listOf(
                "import exo.layout.Arrangement",
                "",
                "fun demo() {",
                "  Arrangement.",
                "}",
                "",
            ).joinToString("\n")
            val uri = "file:///q-membres.kt"
            adaptateur.didOpen(
                DidOpenTextDocumentParams(TextDocumentItem(uri, "kotlin", 1, source)),
            )
            val caret = source.indexOf("Arrangement.") + "Arrangement.".length
            val items = adaptateur.completion(
                CompletionParams(TextDocumentIdentifier(uri), position(source, caret)),
            ).get()!!.right.items

            // `End` : le FQN du PROPRIÉTAIRE sous le nom, la FEUILLE du
            // binaire en forme à droite (jamais `Arrangement$Horizontal`).
            val end = items.firstOrNull { it.label == "End" }
            assertNotNull(end, "`End` vit dans la liste : ${items.take(10).map { it.label }}")
            assertEquals(
                "exo.layout.Arrangement",
                end.labelDetails?.description,
                "le FQN du propriétaire vit SOUS le nom",
            )
            assertEquals(
                "Horizontal",
                end.labelDetails?.detail,
                "la FEUILLE du binaire vit en forme à droite",
            )
            assertEquals("Horizontal", end.detail, "le champ detail historique demeure en miroir")

            // `spacedBy` : le même propriétaire déclarant.
            val spacedBy = items.firstOrNull { it.label == "spacedBy" }
            assertNotNull(spacedBy, "`spacedBy` vit dans la liste")
            assertEquals(
                "exo.layout.Arrangement",
                spacedBy.labelDetails?.description,
                "le FQN du propriétaire vit sous `spacedBy`",
            )

            // `Horizontal` (l'IMBRIQUÉE du conteneur) : le parent DÉCLARE.
            val horizontal = items.firstOrNull { it.label == "Horizontal" }
            assertNotNull(horizontal, "`Horizontal` vit dans la liste")
            assertEquals(
                "exo.layout.Arrangement",
                horizontal.labelDetails?.description,
                "le FQN du conteneur vit sous l'imbriquée",
            )
        } finally {
            adaptateur.fermer()
        }
    }

    @Test
    fun `modifier---le-resolve-rend-ledition-dimport-qui-insere-la-directive`() {
        val adaptateur = monter()
        try {
            // Le terrain du retour : « l'import n'est pas ajouté [à la
            // sélection de Modifier] ». La chaîne ENTIÈRE au protocole :
            // la complétion pose `data.import`, le RESOLVE rend
            // l'additionalTextEdit qui insère `import exo.ui.Modifier`
            // APRÈS la directive de package.
            val source = listOf(
                "package demo",
                "",
                "fun demo() {",
                "  val m = Modi",
                "}",
                "",
            ).joinToString("\n")
            val uri = "file:///q-modifier.kt"
            adaptateur.didOpen(
                DidOpenTextDocumentParams(TextDocumentItem(uri, "kotlin", 1, source)),
            )
            val caret = source.indexOf("Modi") + "Modi".length
            val items = adaptateur.completion(
                CompletionParams(TextDocumentIdentifier(uri), position(source, caret)),
            ).get()!!.right.items

            val modifier = items.firstOrNull { it.label == "Modifier" }
            assertNotNull(modifier, "`Modifier` vit dans la liste : ${items.take(10).map { it.label }}")
            // L'ORIGINE sous le nom (le FQCN d'import EST l'origine d'un
            // type du classpath) puis le BILLET du resolve.
            assertEquals(
                "exo.ui.Modifier",
                modifier.labelDetails?.description,
                "l'origine vit sous le nom",
            )
            val data = modifier.data
            assertTrue(
                data is Map<*, *> && data["import"] == "exo.ui.Modifier",
                "le billet data.import voyage avec le candidat : $data",
            )

            // LE RESOLVE : l'édition additionnelle insère la directive à
            // la ligne suivant le package (l'offset 13 du source).
            val resolu = adaptateur.resolveCompletionItem(modifier).get()!!
            val edition = resolu.additionalTextEdits
            assertNotNull(edition, "le resolve rend l'édition d'import")
            assertEquals(1, edition.size, "une seule édition : $edition")
            assertEquals("import exo.ui.Modifier\n", edition[0].newText, "le texte de la directive")
            assertEquals(Position(1, 0), edition[0].range.start, "l'insertion vit à la ligne suivant le package")
            assertEquals(Position(1, 0), edition[0].range.end, "l'insertion est ponctuelle")
        } finally {
            adaptateur.fermer()
        }
    }

    @Test
    fun `modifier---le-resolve-ne-rend-pas-de-doublon-quand-limport-y-figure`() {
        val adaptateur = monter()
        try {
            // LE GARDE ANTI-BOUCLE : le client qui appliquerait l'édition
            // PUIS re-résoudrait (une re-entrée quelconque) ne doit JAMAIS
            // recevoir une SECONDE édition — `déjà importé` rend null.
            val source = listOf(
                "package demo",
                "",
                "import exo.ui.Modifier",
                "",
                "fun demo() {",
                "  val m = Modi",
                "}",
                "",
            ).joinToString("\n")
            val uri = "file:///q-modifier-doublon.kt"
            adaptateur.didOpen(
                DidOpenTextDocumentParams(TextDocumentItem(uri, "kotlin", 1, source)),
            )
            val caret = source.indexOf("Modi") + "Modi".length
            val items = adaptateur.completion(
                CompletionParams(TextDocumentIdentifier(uri), position(source, caret)),
            ).get()!!.right.items
            val modifier = items.firstOrNull { it.label == "Modifier" && it.sortText == "0" }
            assertNotNull(modifier, "`Modifier` (en portée) vit dans la liste : ${items.take(10).map { it.label }}")

            val resolu = adaptateur.resolveCompletionItem(modifier).get()!!
            assertNull(
                resolu.additionalTextEdits,
                "déjà importé : le resolve ne rend AUCUNE édition (le garde anti-doublon)",
            )
        } finally {
            adaptateur.fermer()
        }
    }

    @Test
    fun `modifier---ledition-suivait-le-texte-vivant-du-didchange`() {
        val adaptateur = monter()
        try {
            // LA FRAÎCHEUR : le resolve lit l'INSTANTANÉ VIVANT — une
            // frappe de plus entre la complétion et le resolve (le didChange
            // part, la réponse du resolve suit) doit trouver l'insertion à
            // SA place dans le texte NEUF, jamais dans celui d'avant.
            val source = listOf(
                "package demo",
                "",
                "fun demo() {",
                "  val m = Modi",
                "}",
                "",
            ).joinToString("\n")
            val uri = "file:///q-modifier-fraicheur.kt"
            adaptateur.didOpen(
                DidOpenTextDocumentParams(TextDocumentItem(uri, "kotlin", 1, source)),
            )
            val caret = source.indexOf("Modi") + "Modi".length
            val items = adaptateur.completion(
                CompletionParams(TextDocumentIdentifier(uri), position(source, caret)),
            ).get()!!.right.items
            val modifier = items.firstOrNull { it.label == "Modifier" }
            assertNotNull(modifier, "`Modifier` vit dans la liste")

            // Le texte BOUGE entre la complétion et le resolve : une ligne
            // d'import d'AUTRE ORIGINE s'insère en tête (le client applique
            // une autre pose) — l'édition du resolve doit s'y insérer
            // APRÈS le dernier import du texte NEUF.
            val texteNeuf = listOf(
                "package demo",
                "",
                "import exo.layout.Dp",
                "",
                "fun demo() {",
                "  val m = Modi",
                "}",
                "",
            ).joinToString("\n")
            adaptateur.didChange(
                DidChangeTextDocumentParams(
                    VersionedTextDocumentIdentifier(uri, 2),
                    listOf(TextDocumentContentChangeEvent(texteNeuf)),
                ),
            )
            val resolu = adaptateur.resolveCompletionItem(modifier).get()!!
            val edition = resolu.additionalTextEdits
            assertNotNull(edition, "le resolve rend l'édition sur le texte NEUF")
            assertEquals(1, edition.size, "une seule édition : $edition")
            // La fin de `import exo.layout.Dp` vit à la ligne 2, char 19 —
            // l'insertion du NEUF suit le DERNIER import.
            assertEquals(
                Position(3, 0),
                edition[0].range.start,
                "l'insertion suit le dernier import du texte NEUF",
            )
            assertEquals("import exo.ui.Modifier\n", edition[0].newText)
        } finally {
            adaptateur.fermer()
        }
    }
}
