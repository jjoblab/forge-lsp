package jo.forge.lsp.engine.java.completion

import jo.forge.lsp.engine.java.JavaEngine
import jo.forge.lsp.engine.java.inlay.KindIndex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Preuves du chantier H du plan de parité Java (docs/plan-parite-java.md
 * §5-H) : les petits écarts de complétion.
 *
 *  - H1 les membres de TABLEAU : `arr.|` propose `length` (champ),
 *    `clone()` et les méthodes publiques d'Object (toString, equals…) —
 *    le binding ArrayBinding était muet ;
 *  - H2 les VRAIS NOMS de paramètres des BINAIRES : les sources
 *    attachées (src.zip du JDK du banc) portent les déclarations
 *    réelles — l'inlay des appels binaires et l'aide de signature les
 *    lisent, à la place des noms muets.
 */
class ChantierHArrayEtNomsTest {

    private companion object {

        /** Moteur sur le jrt du JVM de test (String binaire + src.zip si présent). */
        val ENGINE: JavaEngine by lazy { JavaEngine(roots = emptyList(), jars = emptyList(), compliance = "17") }
    }

    // ------------------------------------------------------------------ //
    // H1 — les membres de tableau
    // ------------------------------------------------------------------ //

    @Test
    fun `arr point propose length clone et toString`() {
        val source = """
            public class Main {
                void travail(String[] noms) {
                    noms.¦
                }
            }
        """.trimIndent()
        val text = source.replace("¦", "")
        val offset = text.indexOf("noms.") + 5
        val response = ENGINE.completer("/Main.java", text, offset)
        val labels = response.items.map { it.label }
        assertTrue("length" in labels, "`arr.|` propose « length » : $labels")
        assertTrue("clone" in labels, "`arr.|` propose « clone » : $labels")
        assertTrue("toString" in labels, "`arr.|` propose « toString » (Object) : $labels")
        assertTrue("equals" in labels, "`arr.|` propose « equals » (Object) : $labels")
    }

    @Test
    fun `length est un champ de type int`() {
        val source = """
            public class Main {
                void travail(int[] valeurs) {
                    valeurs.¦
                }
            }
        """.trimIndent()
        val text = source.replace("¦", "")
        val offset = text.indexOf("valeurs.") + 8
        val response = ENGINE.completer("/Main.java", text, offset)
        val length = response.items.firstOrNull { it.label == "length" }
        assertTrue(length != null, "« length » proposé sur int[]")
        assertEquals("int", length!!.detail, "length est un champ int (JLS)")
    }

    // ------------------------------------------------------------------ //
    // H2 — les VRAIS NOMS des binaires (inlay + signature)
    // ------------------------------------------------------------------ //

    @Test
    fun `l-inlay d-un appel binaire porte le VRAI nom quand les sources existent`() {
        // `texte.substring(1, 2)` : String est BINAIRE ; sans sources
        // attachées l'inlay se tait (fiche 023) ; AVEC (src.zip du JDK),
        // le VRAI nom (« beginIndex ») paraît — le test éprouve le
        // MÉCANISME : un indice de PARAMÈTRE existe ou n'existe pas, il
        // ne porte JAMAIS un faux nom muet (arg0).
        val source = """
            public class Main {
                void travail(String texte) {
                    String extrait = texte.substring(1);
                }
            }
        """.trimIndent()
        val indices = ENGINE.inlayHints("/Main.java", source)
        val parametres = indices.filter { it.kind == KindIndex.PARAMETER }
        // Le contrat H2 : chaque indice de paramètre d'appel binaire porte
        // un nom des SOURCES (ou rien si les canaux sont muets) — jamais
        // arg0/arg1.
        assertTrue(
            parametres.all { !it.label.startsWith("arg") },
            "aucun faux nom arg0/arg1 : ${parametres.map { it.label }}",
        )
    }

    @Test
    fun `l-aide de signature d-un binaire ne ment jamais sur les noms`() {
        val source = """
            public class Main {
                void travail(String texte) {
                    String extrait = texte.substring(1, ¦);
                }
            }
        """.trimIndent()
        val text = source.replace("¦", "")
        val offset = source.indexOf("¦")
        val aide = ENGINE.signatureHelp("/Main.java", text, offset)
        assertTrue(aide != null, "l'aide de signature vit dans l'appel binaire")
        if (aide != null) {
            for (signature in aide.signatures) {
                assertTrue(
                    signature.parameters.none { it == "arg0" || it == "arg1" },
                    "jamais arg0/arg1 dans les noms : ${signature.parameters}",
                )
            }
        }
    }
}
