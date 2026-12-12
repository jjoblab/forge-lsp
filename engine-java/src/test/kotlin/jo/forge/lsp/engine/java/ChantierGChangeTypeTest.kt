package jo.forge.lsp.engine.java

import jo.forge.lsp.engine.java.codeactions.ModCommande
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Preuves du chantier G du plan de parité Java (docs/plan-parite-java.md
 * §5-G) : le correctif « changer le type de la variable » — TYPE_MISMATCH
 * ne proposait que le cast ; il propose AUSSI le remplacement du type
 * DÉCLARÉ par le type de l'EXPRESSION (l'argument 0 du diagnostic ecj,
 * jamais le message localisé). Garde : JAMAIS sur `var`.
 */
class ChantierGChangeTypeTest {

    /** Les actions du diagnostic TYPE_MISMATCH sur la source. */
    private fun actions(source: String): List<jo.forge.lsp.engine.java.codeactions.ActionCode> {
        val engine = JavaEngine(roots = emptyList(), jars = emptyList(), compliance = "17")
        val diagnostics = engine.diagnose("/Main.java", source)
            .filter { it.severity == jo.forge.lsp.engine.java.diagnostics.Severity.ERROR }
        val mismatch = diagnostics.firstOrNull {
            it.code?.toLongOrNull() == 16777233L || it.code == "ecj:16777233"
        } ?: return emptyList()
        return engine.actionsCode("/Main.java", source, listOf(mismatch))
    }

    @Test
    fun `le type declare remplace par celui de l-initialiseur`() {
        val source = """
            public class Main {
                void travail() {
                    String s = 42;
                }
            }
        """.trimIndent()
        val actions = actions(source)
        val changeType = actions.firstOrNull { it.kind == "quickfix.changeType" }
        assertNotNull(changeType, "le correctif changeType se propose : ${actions.map { it.kind }}")
        assertTrue(
            changeType!!.title.contains("int"),
            "le titre porte le type de l'expression : ${changeType.title}",
        )
        val edition = (changeType.commande as? ModCommande.EditsText)?.edits
        assertNotNull(edition, "le correctif porte des éditions")
        val remplacement = edition!!.first()
        assertEquals(
            "String",
            source.substring(remplacement.offset, remplacement.offset + remplacement.length),
            "l'édition REMPLACE bien le type déclaré « String »",
        )
        assertEquals("int", remplacement.text, "le texte de remplacement est le type de l'expression")
    }

    @Test
    fun `le cast reste propose aux cotes`() {
        val source = """
            public class Main {
                void travail() {
                    String s = 42;
                }
            }
        """.trimIndent()
        val actions = actions(source)
        assertTrue(
            actions.any { it.kind == "quickfix.cast" },
            "le castreste proposé à côté du changement de type : ${actions.map { it.kind }}",
        )
    }

    @Test
    fun `jamais sur var - le type deduit ne se remplace pas`() {
        val source = """
            public class Main {
                void travail() {
                    var s = 42;
                }
            }
        """.trimIndent()
        // `var s = 42` ne produit AUCUN TypeMismatch (le type est déduit) —
        // mais la GARDE se prouve aussi sur la déclaration elle-même : le
        // correctif, appelé sur un diagnostic SYNTHÉTIQUE de la même plage,
        // se TAIT sur `var`.
        val engine = JavaEngine(roots = emptyList(), jars = emptyList(), compliance = "17")
        engine.diagnose("/Main.java", source) // le cache se remplit
        val synthetique = jo.forge.lsp.engine.java.diagnostics.Diagnostic(
            severity = jo.forge.lsp.engine.java.diagnostics.Severity.ERROR,
            message = "cannot convert from int to String",
            range = jo.forge.lsp.engine.java.diagnostics.TextRange(
                source.indexOf("42"),
                source.indexOf("42") + 2,
            ),
            code = "ecj:16777233",
            arguments = listOf("int", "java.lang.String"),
        )
        val actions = engine.actionsCode("/Main.java", source, listOf(synthetique))
        assertNull(
            actions.firstOrNull { it.kind == "quickfix.changeType" },
            "le correctif changeType se TAIT sur `var` : ${actions.map { it.kind }}",
        )
    }

    @Test
    fun `le type generique de l-expression se pose en nom simple`() {
        val source = """
            import java.util.List;

            public class Main {
                void travail() {
                    String s = java.util.List.of("a");
                }
            }
        """.trimIndent()
        val actions = actions(source)
        val changeType = actions.firstOrNull { it.kind == "quickfix.changeType" }
        assertNotNull(changeType, "le correctif changeType se propose : ${actions.map { it.kind }}")
        val edition = (changeType!!.commande as? ModCommande.EditsText)?.edits
        assertNotNull(edition)
        assertTrue(
            edition!!.first().text.contains("List"),
            "le type de l'expression se pose par son nom simple affichable : ${edition.first().text}",
        )
    }
}
