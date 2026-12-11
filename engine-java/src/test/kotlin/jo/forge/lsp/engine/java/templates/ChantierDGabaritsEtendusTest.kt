package jo.forge.lsp.engine.java.templates

import jo.forge.lsp.engine.java.JavaEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Preuves du chantier D du plan de parité Java (docs/plan-parite-java.md
 * §5-D) : les gabarits élargis — la famille MODIFICATEURS (psf) en
 * position de MEMBRE de corps de classe, la famille ANDROID (log*, logt,
 * Toast) et les IMPRESSIONS DE MÉTHODE (soutm, soutp) en position
 * d'instruction, les postfixes de la référence.
 *
 * LA DISCIPLINE D'ACCEPTATION du plan : le catalogue testé PAR PLACE —
 * chaque gabarit proposé dans SA place, JAMAIS proposé hors de sa place
 * (l'anti-pollution réciproque : psf jamais en instruction, sout jamais
 * en corps de classe).
 */
class ChantierDGabaritsEtendusTest {

    private companion object {

        /** Moteur léger (les gabarits sont de la COLLE texte + AST). */
        val ENGINE: JavaEngine by lazy { JavaEngine(roots = emptyList(), jars = emptyList()) }

        /** Complète `source` au marqueur « ¦ ». */
        fun completer(source: String): jo.forge.lsp.engine.java.completion.ResponseCompletion {
            val text = source.replace("¦", "")
            val offset = source.indexOf("¦")
            return ENGINE.completer("/Main.java", text, offset)
        }

        /** Les libellés rendus. */
        fun jo.forge.lsp.engine.java.completion.ResponseCompletion.labels(): List<String> =
            items.map { it.label }
    }

    // ------------------------------------------------------------------ //
    // D1 — Modificateurs : PAR PLACE (corps de classe OUI, code NON)
    // ------------------------------------------------------------------ //

    @Test
    fun `psf en corps de classe propose la famille modificateurs`() {
        val response = completer(
            """
            public class Main {
                psf¦
            }
            """.trimIndent(),
        )
        val labels = response.labels()
        assertTrue("psf" in labels, "`psf|` en corps de classe propose « psf » : $labels")
        assertTrue("psfi" in labels, "`psf|` propose « psfi » : $labels")
        assertTrue("psfs" in labels, "`psf|` propose « psfs » : $labels")
    }

    @Test
    fun `psf en position d'instruction ne propose RIEN de la famille`() {
        val response = completer(
            """
            public class Main {
                void travail() {
                    psf¦
                }
            }
            """.trimIndent(),
        )
        val labels = response.labels()
        assertTrue(
            "psf" !in labels && "psfi" !in labels && "psfs" !in labels && "prsf" !in labels,
            "les modificateurs ne paraissent JAMAIS en position d'instruction : $labels",
        )
    }

    @Test
    fun `l-extraction de psf est un champ static final`() {
        val items = TemplatesLive.itemsFor("psf", PositionTemplate.MEMBER, null)
        assertEquals("public static final \$0", items.first().template.extracted)
    }

    // ------------------------------------------------------------------ //
    // D2 — Android : log*, Toast (instruction) ; logt (MEMBRE)
    // ------------------------------------------------------------------ //

    @Test
    fun `log au prefixe propose la famille de logs`() {
        val response = completer(
            """
            public class Main {
                void travail() {
                    log¦
                }
            }
            """.trimIndent(),
        )
        val labels = response.labels()
        assertTrue("logd" in labels, "`log|` propose « logd » : $labels")
        assertTrue("logi" in labels, "`log|` propose « logi » : $labels")
        assertTrue("logw" in labels, "`log|` propose « logw » : $labels")
        assertTrue("loge" in labels, "`log|` propose « loge » : $labels")
    }

    @Test
    fun `logd porte son import d additions`() {
        val response = completer(
            """
            public class Main {
                void travail() {
                    logd¦
                }
            }
            """.trimIndent(),
        )
        val item = response.items.firstOrNull { it.label == "logd" }
        assertTrue(item != null, "« logd » proposé")
        assertTrue(
            item!!.editsAdditional.any { it.text.contains("import android.util.Log;") },
            "« logd » porte l'édition d'import de Log : ${item.editsAdditional}",
        )
    }

    @Test
    fun `logt en corps de classe propose le champ TAG coupe a 23`() {
        val response = completer(
            """
            public class MainActivity extends android.app.Activity {
                logt¦
            }
            """.trimIndent(),
        )
        val item = response.items.firstOrNull { it.label == "logt" }
        assertTrue(item != null, "`logt|` en corps de classe propose « logt » : ${response.labels()}")
        // Le TAG = nom de la classe englobante, TOUT SIMPLE ici (11 < 23).
        assertTrue(
            item!!.textInsertion!!.contains("String TAG = \"MainActivity\""),
            "le TAG est le nom de la classe : ${item.textInsertion}",
        )
        val long = completer(
            """
            public class UneActiviteAvecUnNomTreg extends android.app.Activity {
                logt¦
            }
            """.trimIndent(),
        ).items.firstOrNull { it.label == "logt" }
        assertTrue(long != null, "« logt » proposé sur classe longue")
        assertTrue(
            long!!.textInsertion!!.contains("\"UneActiviteAvecUnNomTre\""),
            "le TAG LONG est COUPÉ à 23 : ${long.textInsertion}",
        )
    }

    @Test
    fun `logt en instruction se tait`() {
        val response = completer(
            """
            public class Main {
                void travail() {
                    logt¦
                }
            }
            """.trimIndent(),
        )
        assertTrue(
            "logt" !in response.labels(),
            "« logt » (champ) ne paraît JAMAIS en position d'instruction : ${response.labels()}",
        )
    }

    @Test
    fun `Toast propose l-import de Toast`() {
        val response = completer(
            """
            public class Main {
                void travail() {
                    Toast¦
                }
            }
            """.trimIndent(),
        )
        val item = response.items.firstOrNull { it.label == "Toast" && it.extracted }
        assertTrue(item != null, "`Toast|` propose le gabarit Toast : ${response.labels()}")
        assertTrue(
            item!!.editsAdditional.any { it.text.contains("import android.widget.Toast;") },
            "« Toast » porte l'édition d'import : ${item.editsAdditional}",
        )
    }

    // ------------------------------------------------------------------ //
    // D3 — Impressions de méthode : soutm, soutp (dynamiques)
    // ------------------------------------------------------------------ //

    @Test
    fun `soutm ecrit le nom de la methode courante`() {
        val response = completer(
            """
            public class Main {
                void saluer(String nom, int age) {
                    soutm¦
                }
            }
            """.trimIndent(),
        )
        val item = response.items.firstOrNull { it.label == "soutm" }
        assertTrue(item != null, "`soutm|` propose « soutm » : ${response.labels()}")
        assertTrue(
            item!!.textInsertion!!.contains("\"saluer\""),
            "« soutm » écrit le nom de la méthode courante : ${item.textInsertion}",
        )
    }

    @Test
    fun `soutp ecrit les parametres de la methode courante`() {
        val response = completer(
            """
            public class Main {
                void saluer(String nom, int age) {
                    soutp¦
                }
            }
            """.trimIndent(),
        )
        val item = response.items.firstOrNull { it.label == "soutp" }
        assertTrue(item != null, "`soutp|` propose « soutp » : ${response.labels()}")
        val texte = item!!.textInsertion!!
        assertTrue(texte.contains("\"nom = \" + nom"), "soutp concatène le paramètre nom : $texte")
        assertTrue(texte.contains("\"age = \" + age"), "soutp concatène le paramètre age : $texte")
    }

    // ------------------------------------------------------------------ //
    // D4 — Contrôles : whilet, itli, ritar
    // ------------------------------------------------------------------ //

    @Test
    fun `whilet en instruction propose while true`() {
        val response = completer(
            """
            public class Main {
                void travail() {
                    whilet¦
                }
            }
            """.trimIndent(),
        )
        val item = response.items.firstOrNull { it.label == "whilet" }
        assertTrue(item != null, "`whilet|` propose « whilet » : ${response.labels()}")
        assertTrue(item!!.textInsertion!!.startsWith("while (true)"), "whilet = while (true) : ${item.textInsertion}")
    }

    // ------------------------------------------------------------------ //
    // D5 — Postfixes de la référence
    // ------------------------------------------------------------------ //

    @Test
    fun `postfixe par parenthese toute valeur`() {
        val items = TemplatesPostfixes.itemsFor("valeur.par", 7, "par", null)
        assertEquals(1, items.size, "« par » sans type résolu → proposée (toute valeur)")
        assertTrue(items[0].extracted.startsWith("(valeur)"), "par = (valeur) : ${items[0].extracted}")
    }

    @Test
    fun `postfixe not exige un booleen`() {
        assertTrue(TemplatesPostfixes.itemsFor("drapeau.not", 8, "not", "boolean").isNotEmpty(), "not sur boolean → proposée")
        assertTrue(
            TemplatesPostfixes.itemsFor("texte.not", 7, "not", "java.lang.String").isEmpty(),
            "not sur String → NON proposée (garde typée)",
        )
    }

    @Test
    fun `postfixe instanceof exige une reference`() {
        assertTrue(
            TemplatesPostfixes.itemsFor("objet.instanceof", 6, "instanceof", "java.lang.Object").isNotEmpty(),
            "instanceof sur référence → proposée",
        )
        assertTrue(
            TemplatesPostfixes.itemsFor("nombre.instanceof", 8, "instanceof", "int").isEmpty(),
            "instanceof sur primitif → NON proposée",
        )
    }

    @Test
    fun `postfixe new exige un type connu`() {
        val items = TemplatesPostfixes.itemsFor("type.new", 5, "new", "com.exemple.Type")
        assertEquals(1, items.size, "new sur type connu → proposée")
        assertTrue(items[0].extracted.startsWith("new ${'$'}{1:Type}"), "new Type() : ${items[0].extracted}")
        assertTrue(
            TemplatesPostfixes.itemsFor("x.new", 2, "new", null).isEmpty(),
            "new sans type résolu → NON proposée (rien à instancier)",
        )
    }

    @Test
    fun `postfixe stream porte son import`() {
        val items = TemplatesPostfixes.itemsFor("liste.stream", 6, "stream", "java.util.List")
        assertEquals(1, items.size, "stream sur référence → proposée")
        assertTrue(
            items[0].edits.any { it.text.contains("import java.util.stream") },
            "stream porte l'édition d'import : ${items[0].edits}",
        )
    }

    @Test
    fun `postfixe else propose la branche contraire d-un booleen`() {
        val items = TemplatesPostfixes.itemsFor("drapeau.else", 8, "else", "boolean")
        assertEquals(1, items.size, "else sur boolean → proposée")
        assertTrue(items[0].extracted.startsWith("if (!drapeau)"), "else = if (!…) : ${items[0].extracted}")
    }
}
