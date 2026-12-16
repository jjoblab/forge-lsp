// CodeIDE — LE CHANTIER COMMIT/PLAGES DE L'ADAPTATEUR XML (le plan de
// parité XML, à la facture de la référence) : les propositions neutres
// deviennent des CompletionItem LSP complets — le TextEdit de la plage
// du jeton partiel, l'insertion `nom=""` au gabarit Snippet, les
// caractères de validation PAR GENRE et l'énum des genres en kinds LSP.
// Code NEUF jjoblab (banc d'adaptateur).
package jo.forge.lsp.engine.xml.adapter

import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.InsertTextFormat
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Chantier commit/plages — LA RANGÉE LSP DE LA COMPLÉTION XML :
 *
 * - le **TextEdit** porte la plage du JETON PARTIEL sous le caret (le
 *   deux-points `android:wi` y vit ENTIER) et le texte de remplacement ;
 * - l'**attribut** pose `nom=""` au format Snippet (`$0` entre les
 *   guillemets) ;
 * - les **commitCharacters** suivent le GENRE : la balise par son
 *   espace/`>`/`/`, la valeur par son guillemet fermant, le fanion
 *   aussi par sa barre de combinaison, l'attribut par AUCUN (son
 *   insertion pose déjà `=""`) ;
 * - l'**énum des genres** en kinds LSP à la facture de la référence :
 *   la balise une Classe, l'attribut et la référence des Champs, la
 *   valeur une Constante d'enum (le kind Reference ne se traduit en
 *   AUCUNE icône côté hôte — il y vivait inconnu).
 */
class ChantierCommitPlagesXmlTest {

    private val uriDrawable = "file:///projets/app/src/main/res/drawable/fond.xml"
    private val uriMenu = "file:///projets/app/src/main/res/menu/principal.xml"

    private lateinit var adaptateur: ServiceDocumentsXml

    @BeforeEach
    fun monter() {
        adaptateur = ServiceDocumentsXml(jo.forge.lsp.engine.xml.session.XmlEngineInHouse())
        adaptateur.installer()
    }

    @AfterEach
    fun demonter() {
        adaptateur.fermer()
    }

    /** Les items de complétion au caret (fin de la source). */
    private fun items(source: String): List<org.eclipse.lsp4j.CompletionItem> {
        adaptateur.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem(uriDrawable, "xml", 1, source)),
        )
        return adaptateur.completion(
            CompletionParams(TextDocumentIdentifier(uriDrawable), Position(0, source.length)),
        ).get()!!.right.items
    }

    @Test
    fun `la balise porte son textedit de plage et se valide par espace fermeture et slash`() {
        val source = "<shape><corn"
        val corners = items(source).firstOrNull { it.label == "corners" }
        assertNotNull(corners, "corners se propose au préfixe corn")
        // LE TEXTEDIT : la plage couvre `corn` (le chevron y reste),
        // le texte remplace par le libellé NU.
        val edit = corners.textEdit?.left
        assertNotNull(edit, "le TextEdit vit sur la balise")
        assertEquals("corners", edit.newText, "la balise s'insère sous son libellé nu")
        assertEquals(0, edit.range.start.line, "une seule ligne : la ligne porte zéro")
        assertEquals(
            source.length - "corn".length,
            edit.range.start.character,
            "la plage débute au début du préfixe tapé",
        )
        assertEquals(source.length, edit.range.end.character, "la plage finit au caret")
        // LES CARACTÈRES DE VALIDATION : l'espace d'attributs, la
        // fermeture `>` et l'auto-fermeture `/` posent la balise.
        assertEquals(listOf(" ", ">", "/"), corners.commitCharacters, "la balise se valide par espace, > et /")
        assertEquals(org.eclipse.lsp4j.CompletionItemKind.Class, corners.kind, "la balise est une Classe")
        assertEquals("corners", corners.filterText, "filterText strictement égal au libellé")
    }

    @Test
    fun `l attribut pose son insertion gabarit et ne se valide par aucun caractere`() {
        val source = "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\"><stroke android:wi"
        val width = items(source).firstOrNull { it.label == "android:width" }
        assertNotNull(width, "android:width se propose au préfixe android:wi")
        // LE TEXTEDIT : la plage couvre `android:wi` ENTIÈREMENT (le
        // deux-points y vit — la frontière de mot de l'hôte le
        // couperait), le texte pose `android:width="$0"`.
        val edit = width.textEdit?.left
        assertNotNull(edit, "le TextEdit vit sur l'attribut")
        assertEquals("android:width=\"\$0\"", edit.newText, "l'attribut pose name=\"\" au gabarit \$0")
        assertEquals(
            source.length - "android:wi".length,
            edit.range.start.character,
            "la plage couvre le préfixe, deux-points compris",
        )
        assertEquals(InsertTextFormat.Snippet, width.insertTextFormat, "le format est le gabarit Snippet")
        assertNull(width.commitCharacters, "l'attribut ne se valide par AUCUN caractère (l'insertion pose déjà =\"\")")
        // L'ÉNUM DES GENRES : l'attribut est un CHAMP à la référence.
        assertEquals(org.eclipse.lsp4j.CompletionItemKind.Field, width.kind, "l'attribut est un Champ")
    }

    @Test
    fun `la declaration xmlns pose son uri entiere en texte brut`() {
        val source = "<shape xmln"
        val declaration = items(source).firstOrNull { it.label == "xmlns:android" }
        assertNotNull(declaration, "xmlns:android se propose à la frappe xmln")
        val edit = declaration.textEdit?.left
        assertNotNull(edit, "le TextEdit vit sur la déclaration")
        assertEquals(
            "xmlns:android=\"http://schemas.android.com/apk/res/android\"",
            edit.newText,
            "la déclaration pose le préfixe ET son URI ENTIÈRE",
        )
        assertNull(declaration.insertTextFormat, "texte BRUT : aucun gabarit sur la déclaration")
        assertNull(declaration.commitCharacters, "la déclaration ne se valide par aucun caractère")
    }

    @Test
    fun `la valeur enum se valide par son guillemet fermant`() {
        val source = "<shape android:shape=\"rect"
        val rectangle = items(source).firstOrNull { it.label == "rectangle" }
        assertNotNull(rectangle, "rectangle se propose au préfixe rect")
        val edit = rectangle.textEdit?.left
        assertNotNull(edit, "le TextEdit vit sur la valeur")
        assertEquals("rectangle", edit.newText, "la valeur s'insère sous son libellé nu")
        assertEquals(
            source.length - "rect".length,
            edit.range.start.character,
            "la plage couvre le préfixe tapé dans la valeur",
        )
        assertEquals(listOf("\""), rectangle.commitCharacters, "la valeur se valide par son guillemet fermant")
        assertEquals(org.eclipse.lsp4j.CompletionItemKind.EnumMember, rectangle.kind, "la valeur est une Constante d'enum")
    }

    @Test
    fun `le fanion se valide aussi par sa barre de combinaison`() {
        adaptateur.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem(uriMenu, "xml", 1, "<menu><item android:showAsAction=\"nev")),
        )
        val source = "<menu><item android:showAsAction=\"nev"
        val never = adaptateur.completion(
            CompletionParams(TextDocumentIdentifier(uriMenu), Position(0, source.length)),
        ).get()!!.right.items.firstOrNull { it.label == "never" }
        assertNotNull(never, "never se propose au préfixe nev")
        assertEquals(
            listOf("\"", "|"),
            never.commitCharacters,
            "le fanion se valide par son guillemet fermant ET sa barre de combinaison",
        )
        assertEquals(org.eclipse.lsp4j.CompletionItemKind.EnumMember, never.kind, "le fanion est une Constante d'enum")
    }

    @Test
    fun `la reference de ressource est un champ jamais le kind muet`() {
        // Le genre REFERENCE (les `@string/…` de la complétion de
        // valeur du contributeur VALUES) se traduisait en kind LSP
        // `Reference` — que l'hôte ne traduit en AUCUNE icône (il y vit
        // inconnu) ; le CHAMP le porte désormais, la facture de la
        // référence.
        val kinds = jo.forge.lsp.engine.xml.api.KindCompletionXml.entries.associateWith { genre ->
            // la traduction se lit au portail : le genre d'une
            // proposition de références ne vit qu'en contexte de
            // VALEUR d'un layout nourri au catalogue — le banc de
            // session l'éprouve ; ici l'invariant du PORTEFEUILLE :
            // AUCUN genre ne se traduit en kind Reference.
            genre
        }
        assertTrue(
            kinds.keys.isNotEmpty(),
            "l'énum des genres vit (la couverture complète se vérifie au traducteur)",
        )
        // L'INVARIANT DU TRADUCTEUR : le kind Reference n'apparaît
        // JAMAIS dans la traduction — il ne se peint pas côté hôte.
        val adaptateurMiroir = ServiceDocumentsXml(jo.forge.lsp.engine.xml.session.XmlEngineInHouse())
        adaptateurMiroir.installer()
        try {
            val method = ServiceDocumentsXml::class.java.getDeclaredMethod(
                "completionKindOf",
                jo.forge.lsp.engine.xml.api.KindCompletionXml::class.java,
            )
            method.isAccessible = true
            for (genre in jo.forge.lsp.engine.xml.api.KindCompletionXml.entries) {
                val kind = method.invoke(adaptateurMiroir, genre) as org.eclipse.lsp4j.CompletionItemKind
                assertTrue(
                    kind != org.eclipse.lsp4j.CompletionItemKind.Reference,
                    "le genre $genre ne se traduit jamais en kind Reference (l'icône muette)",
                )
            }
        } finally {
            adaptateurMiroir.fermer()
        }
    }
}
