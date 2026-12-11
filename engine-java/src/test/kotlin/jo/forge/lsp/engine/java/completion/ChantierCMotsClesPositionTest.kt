package jo.forge.lsp.engine.java.completion

import jo.forge.lsp.engine.java.JavaEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Preuves du chantier C du plan de parité Java (docs/plan-parite-java.md
 * §5-C) : les MOTS-CLÉS PAR POSITION — le positif ET le négatif (la
 * discipline d'acceptation du plan : `brea|` dans une boucle propose
 * `break`, hors boucle se TAIT ; `publ|` en corps de classe propose
 * `public` et jamais `break`).
 *
 * C1 TOP LEVEL existe déjà (v1.1.6 — ResultsDeviceV116Test) ; ce harnais
 * verrouille C2 (corps de classe) et C3 (code + portes des sauts).
 */
class ChantierCMotsClesPositionTest {

    private companion object {

        /** Moteur léger (mots-clés = pure grammaire, stdlib du jrt suffit). */
        val ENGINE: JavaEngine by lazy { JavaEngine(roots = emptyList(), jars = emptyList()) }

        /** Complète `source` au marqueur « ¦ ». */
        fun completer(source: String): ResponseCompletion {
            val text = source.replace("¦", "")
            val offset = source.indexOf("¦")
            return ENGINE.completer("/Main.java", text, offset)
        }

        /** Les libellés rendus (diagnostic des messages d'échec). */
        fun ResponseCompletion.labels(): List<String> = items.map { it.label }
    }

    // ------------------------------------------------------------------ //
    // C3 — CODE : les instructions, portes des sauts
    // ------------------------------------------------------------------ //

    @Test
    fun `brea dans une boucle propose break`() {
        val source = """
            public class Main {
                void travail(int[] valeurs) {
                    for (int v : valeurs) {
                        brea¦
                    }
                }
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue("break" in labels, "`brea|` DANS un for-each propose « break » : $labels")
    }

    @Test
    fun `brea hors boucle se tait`() {
        val source = """
            public class Main {
                void travail() {
                    brea¦
                }
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue(
            "break" !in labels,
            "`brea|` HORS boucle ne propose JAMAIS « break » (le jeu uniforme l'offrait) : $labels",
        )
    }

    @Test
    fun `contin dans une boucle propose continue`() {
        val source = """
            public class Main {
                void travail(int n) {
                    while (n > 0) {
                        contin¦
                    }
                }
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue("continue" in labels, "`contin|` DANS un while propose « continue » : $labels")
    }

    @Test
    fun `break dans un switch sans boucle - continue se tait`() {
        val source = """
            public class Main {
                int travail(int n) {
                    switch (n) {
                        case 1:
                            brea¦
                        default:
                            return 0;
                    }
                }
            }
        """.trimIndent()
        val labelsBreak = completer(source).labels()
        assertTrue("break" in labelsBreak, "`brea|` DANS un switch propose « break » : $labelsBreak")
        val sourceContinue = source.replace("brea¦", "contin¦")
        val labelsContinue = completer(sourceContinue).labels()
        assertTrue(
            "continue" !in labelsContinue,
            "`contin|` dans un switch SANS boucle englobante se TAIT (le continue vise la boucle, pas le switch) : $labelsContinue",
        )
    }

    @Test
    fun `break dans un switch DANS une boucle - continue vit`() {
        val source = """
            public class Main {
                int travail(int[] valeurs) {
                    for (int v : valeurs) {
                        switch (v) {
                            case 1:
                                contin¦
                            default:
                                break;
                        }
                    }
                    return 0;
                }
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue(
            "continue" in labels,
            "`contin|` dans un switch ENTOURÉ d'une boucle propose « continue » (il vise la boucle) : $labels",
        )
    }

    @Test
    fun `le lambda est une frontiere - break dans lambda hors boucle se tait`() {
        val source = """
            import java.util.List;

            public class Main {
                void travail(List<String> noms) {
                    noms.forEach(n -> {
                        brea¦
                    });
                }
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue(
            "break" !in labels,
            "`brea|` dans un LAMBDA sans boucle propre se TAIT (le break d'un lambda ne vise jamais la boucle englobante) : $labels",
        )
    }

    // ------------------------------------------------------------------ //
    // C3 — CODE : le jeu de base (instructions usuelles)
    // ------------------------------------------------------------------ //

    @Test
    fun `le code propose if return new`() {
        val source = """
            public class Main {
                void travail() {
                    re¦
                }
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue("return" in labels, "`re|` en corps de méthode propose « return » : $labels")
        val sourceNew = """
            public class Main {
                void travail() {
                    Object o = n¦
                }
            }
        """.trimIndent()
        assertTrue("new" in completer(sourceNew).labels(), "`n|` en code propose « new »")
    }

    // ------------------------------------------------------------------ //
    // C2 — CORPS DE CLASSE : modificateurs et déclarations
    // ------------------------------------------------------------------ //

    @Test
    fun `publ en corps de classe propose public et jamais break`() {
        val source = """
            public class Main {
                publ¦
            }
        """.trimIndent()
        val response = completer(source)
        val labels = response.labels()
        assertTrue("public" in labels, "`publ|` en corps de classe propose « public » : $labels")
        assertTrue(
            "break" !in labels && "continue" !in labels && "return" !in labels,
            "les instructions de CODE ne paraissent JAMAIS en corps de classe : $labels",
        )
    }

    @Test
    fun `class en corps de classe propose la declaration imbriquee`() {
        val source = """
            public class Main {
                cla¦
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue("class" in labels, "`cla|` en corps de classe propose « class » (imbriquée) : $labels")
    }

    @Test
    fun `void en corps de classe se propose`() {
        val source = """
            public class Main {
                voi¦
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue("void" in labels, "`voi|` en corps de classe propose « void » : $labels")
    }

    // ------------------------------------------------------------------ //
    // La NON-RÉGRESSION : les golden du régime NOM (les mots-clés y vivent)
    // ------------------------------------------------------------------ //

    @Test
    fun `le regime nom garde les mots-cles de code`() {
        // Le régime NOM (l'inventaire + les types + les mots-clés) garde
        // le jeu CODE — la complétion de nom sur `f|` propose `for`/`final`
        // en corps de méthode, jamais `class` de déclaration de TYPE.
        val source = """
            public class Main {
                void travail() {
                    fi¦
                }
            }
        """.trimIndent()
        val labels = completer(source).labels()
        assertTrue("final" in labels, "`fi|` en code propose « final » : $labels")
        assertTrue("finally" in labels, "`fi|` en code propose « finally » : $labels")
    }
}
