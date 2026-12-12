package jo.forge.lsp.engine.java.inlay

import jo.forge.lsp.engine.java.JavaEngine
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Fiche 002 — ChainedLambdaHintsTest (étage N3) : deux familles d'inlay
 * hints (parité `JdtInlayHintService` du projet tiers de référence) :
 *  - les CHAÎNING hints — sur un chaînage fluent multi-ligne, le type du
 *    récepteur (l'appel de la ligne précédente) est affiché à la fin de SA
 *    ligne, libellé = nom court SANS deux-points, padding gauche ;
 *    AUCUN hint pour le premier maillon (récepteur constructeur) ni sur
 *    une seule ligne ;
 *  - les hints de TYPE des paramètres lambda IMPLICITES — « : Type »
 *    collé à la fin du nom, SANS padding ; rien pour un paramètre typé.
 *
 * Le cycle LSP complet du domaine (initialize/initialized + didOpen) est
 * porté par le serveur de l'étage N8 ; le harnais verrouille le contrat du
 * MOTEUR (libellés, genres, paddings, ancres en ligne/colonne par le
 * repère du harnais).
 *
 * Anomalie de nommage du domaine consignée au cahier (fichier
 * `EcjChainedLambdaHintsTest.java`, classe interne
 * `JdtChainedLambdaHintsTest`) : la réécriture NOMME la classe d'après le
 * CONTRAT, sans préfixe Ecj/Jdt.
 */
class Fiche002ChainedLambdaHintsTest {

    private companion object {

        /** Moteur partagé (jrt paresseux, racines/jars vides — conformité 17). */
        val ENGINE: JavaEngine by lazy { JavaEngine(roots = emptyList(), jars = emptyList()) }

        /** Chemin logique du document du domaine (file:///Demo.java). */
        const val PATH = "/Demo.java"

        /** Ligne (0-based) et colonne (0-based) d'un offset. */
        fun position(source: String, offset: Int): Pair<Int, Int> {
            var results = 0
            for (i in 0 until offset) {
                if (source[i] == '\n') results++
            }
            val startLine = source.lastIndexOf('\n', offset - 1) + 1
            return results to (offset - startLine)
        }
    }

    @Test
    fun multiLineChain_emitsReceiverTypeAtEachBoundary() {
        // Chaînage multi-ligne : StringBuilder("a") puis .append("b") /
        // .append("c") / .toString() chacun sur sa propre ligne. Exactement
        // 2 hints « StringBuilder » aux frontières .append("c")←.append("b")
        // et .toString()←.append("c") — ancres (3,24) et (4,24), fins de
        // ligne du récepteur. Le maillon .append("b") (récepteur
        // constructeur) ne reçoit PAS de hint.
        val source = """
            class Demo {
                void run() {
                    String r = new StringBuilder("a")
                        .append("b")
                        .append("c")
                        .toString();
                }
            }
        """.trimIndent()
        val indices = ENGINE.inlayHints(PATH, source)
        val chaining = indices.filter { it.label == "StringBuilder" }
        assertEquals(2, chaining.size, "exactement 2 hints de chaînage : $indices")
        val ancres = chaining.map { position(source, it.offset) }.toSet()
        assertEquals(setOf(3 to 24, 4 to 24), ancres, "ancres en fin de ligne du récepteur : $ancres")
        assertTrue(chaining.all { it.kind == KindIndex.TYPE }, "kind Type")
        assertTrue(chaining.all { it.paddingLeft }, "paddingLeft = TRUE")
        assertTrue(chaining.none { it.paddingDroit }, "paddingRight ≠ TRUE")
        // Aucun autre indice ne pollue la fixture (aucun var, aucun appel
        // de méthode source à arguments — StringBuilder est binaire).
        // CHANTIER H2 (plan de parité Java) : depuis les sources attachées,
        // les appels BINAIRES reçoivent AUSSI leurs hints de paramètres
        // (VRAIS noms) — le golden éprouve les hints de CHAÎNAGE purs.
        val chainage = indices.filter { it.kind == KindIndex.TYPE }
        assertEquals(2, chainage.size, "la fixture porte les 2 hints de chaînage : $indices")
        for (parametre in indices.filter { it.kind == KindIndex.PARAMETER }) {
            assertTrue(!parametre.label.startsWith("arg"), "jamais de faux nom : ${parametre.label}")
        }
    }

    @Test
    fun sameLineChain_emitsNoChainingHint() {
        // Même chaînage sur UNE seule ligne : aucun hint de chaînage (un
        // hint monoligne ne serait que du bruit visuel).
        val source = """
            class Demo {
                void run() {
                    String r = new StringBuilder("a").append("b").append("c").toString();
                }
            }
        """.trimIndent()
        val indices = ENGINE.inlayHints(PATH, source)
        assertEquals(0, indices.count { it.label == "StringBuilder" }, "0 hint de chaînage monoligne")
    }

    @Test
    fun implicitLambdaParam_emitsTypeHint() {
        // « list.forEach(x -> …) » sur une List<String> : exactement 1 hint
        // « : String », kind Type, SANS padding gauche NI droit (collé au
        // nom), ancré (4,22) — fin du paramètre x.
        val source = """
            import java.util.List;

            class Demo {
                void run(List<String> list) {
                    list.forEach(x -> System.out.println(x));
                }
            }
        """.trimIndent()
        val indices = ENGINE.inlayHints(PATH, source)
        assertEquals(1, indices.size, "exactement 1 hint : $indices")
        val hint = indices[0]
        assertEquals(": String", hint.label)
        assertEquals(KindIndex.TYPE, hint.kind)
        assertEquals(4 to 22, position(source, hint.offset), "ancre (4,22) — fin du paramètre x")
        assertTrue(!hint.paddingLeft && !hint.paddingDroit, "collé au nom, sans padding")
    }

    @Test
    fun typedLambdaParam_emitsNoHint() {
        // « list.forEach((String x) -> …) » — paramètre typé
        // explicitement : aucun hint (le type est déjà visible).
        val source = """
            import java.util.List;

            class Demo {
                void run(List<String> list) {
                    list.forEach((String x) -> System.out.println(x));
                }
            }
        """.trimIndent()
        assertEquals(0, ENGINE.inlayHints(PATH, source).size, "0 hint pour un paramètre typé")
    }

    @Test
    fun twoImplicitLambdaParams_bothHinted() {
        // « BiConsumer<String, Integer> c = (a, b) -> … » — un hint « : String »
        // (paramètre a) ET un hint « : Integer » (paramètre b).
        val source = """
            import java.util.function.BiConsumer;

            class Demo {
                void run() {
                    BiConsumer<String, Integer> c = (a, b) -> System.out.println(a + b);
                }
            }
        """.trimIndent()
        val indices = ENGINE.inlayHints(PATH, source)
        val labels = indices.map { it.label }.toSet()
        assertEquals(setOf(": String", ": Integer"), labels, "un hint par paramètre implicite : $indices")
        assertEquals(2, indices.size, "exactement 2 hints")
    }
}
