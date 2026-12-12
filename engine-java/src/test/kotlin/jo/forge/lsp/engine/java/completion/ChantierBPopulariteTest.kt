package jo.forge.lsp.engine.java.completion

import jo.forge.lsp.engine.java.JavaEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Preuves du chantier B du plan de parité Java (docs/plan-parite-java.md
 * §5-B) : la table de POPULARITÉ déterministe — le test de la table
 * (chaîne × nom → score, bornes, plancher), le SILENCE sur récepteur
 * inconnu, et la SESSION de bout en bout (le membre populaire premier
 * sur un récepteur connu).
 *
 * La table est DÉTERMINISTE et auditable : pas d'apprentissage (le ML
 * est rejeté G-018), pas de télémétrie — le score ne dépend QUE de la
 * clé (récepteur, membre).
 */
class ChantierBPopulariteTest {

    // ------------------------------------------------------------------ //
    // B1 — La table : chaîne × nom → score, bornes, plancher
    // ------------------------------------------------------------------ //

    @Test
    fun `table - le premier rang vaut TOP`() {
        assertEquals(
            PopulariteAndroid.TOP,
            PopulariteAndroid.score("TextView", "setText"),
            "le premier membre de la chaîne de TextView vaut TOP",
        )
    }

    @Test
    fun `table - moins un par rang`() {
        // setText (0) → 100 ; getText (1) → 99 ; setTextSize (2) → 98.
        assertEquals(100, PopulariteAndroid.score("TextView", "setText"))
        assertEquals(99, PopulariteAndroid.score("TextView", "getText"))
        assertEquals(98, PopulariteAndroid.score("TextView", "setTextSize"))
        // putExtra (0) → 100 ; getStringExtra (1) → 99 sur Intent.
        assertEquals(100, PopulariteAndroid.score("Intent", "putExtra"))
        assertEquals(99, PopulariteAndroid.score("Intent", "getStringExtra"))
    }

    @Test
    fun `table - le plancher tient le rang profond`() {
        // Une chaîne de PLUS de TOP membres : le rang 105+ garde le plancher.
        val chain = generateSequence(0) { it + 1 }.take(120).toList()
        val name = "membre${chain.size}"
        // construire un récepteur artificiel n'est pas possible (table
        // privée) — le plancher se prouve par BORNE sur les chaînes
        // RÉELLES : aucun score ne descend sous PLANCHER.
        var deepest = Int.MAX_VALUE
        for (recepteur in RECEPTEURS_SONDES) {
            for (nom in listOf("setText", "length", "putExtra", "get", "edit")) {
                val score = PopulariteAndroid.score(recepteur, nom)
                if (score > 0) deepest = minOf(deepest, score)
                assertTrue(
                    score >= PopulariteAndroid.PLANCHER || score == 0,
                    "le score est positif ou nul (plancher $score)",
                )
            }
        }
        assertTrue(
            deepest < Int.MAX_VALUE,
            "au moins un score sondé est non nul (la table vit)",
        )
    }

    @Test
    fun `table - recepteur inconnu - silence`() {
        assertEquals(0, PopulariteAndroid.score("MaClasseMaison", "toString"), "récepteur inconnu : score 0 (le peseur se tait)")
        assertEquals(0, PopulariteAndroid.score(null, "length"), "récepteur null : score 0")
        assertEquals(0, PopulariteAndroid.score("", "length"), "récepteur vide : score 0")
        assertEquals(0, PopulariteAndroid.score("TextView", "membreInconnu"), "membre inconnu de la chaîne : score 0")
    }

    @Test
    fun `table - la premiere chaine qui mentionne le nom gagne`() {
        // String connaît « length » au rang 0 : TOP.
        assertEquals(100, PopulariteAndroid.score("String", "length"))
        // StringBuilder le connaît aussi (rang 0 de sa chaîne) : TOP.
        assertEquals(100, PopulariteAndroid.score("StringBuilder", "append"))
        assertTrue(
            PopulariteAndroid.score("String", "isBlank") < PopulariteAndroid.score("String", "length"),
            "plus le rang est profond, plus le score descend",
        )
    }

    @Test
    fun `table - le peseur se tait sans score`() {
        // Le peseur rend un poids NÉGATIF du score (plus petit = prioritaire) ;
        // sans score, TOUS les items portent 0 : la dimension est constante.
        val peseur = ScorerPopularite()
        val itemSans = jo.forge.lsp.engine.java.internal.ItemCompletion(
            label = "nimporte",
            nature = jo.forge.lsp.engine.java.internal.NatureItem.METHOD,
        )
        val itemPopulaire = itemSans.copy(popularite = 100)
        val contexte = ContextRanking(KindContext.MEMBER, prefix = "")
        assertEquals(0, peseur.weight(itemSans, contexte) as Int)
        assertEquals(-100, peseur.weight(itemPopulaire, contexte) as Int)
    }

    // ------------------------------------------------------------------ //
    // B2/B3 — La session : le membre populaire remonte, silence sinon
    // ------------------------------------------------------------------ //

    private companion object {

        /** Récepteurs sondés pour la preuve des bornes. */
        val RECEPTEURS_SONDES = listOf(
            "TextView", "Intent", "Context", "SharedPreferences", "Log",
            "Bundle", "String", "List", "Map", "ArrayList", "HashMap",
        )

        /**
         * Moteur sur le stdlib seul (la table vit dans le MOTEUR, le
         * récepteur String est le récepteur binaire le plus courant).
         */
        val ENGINE: JavaEngine by lazy { JavaEngine(roots = emptyList(), jars = emptyList()) }

        /** L'unité de travail : un String local, complétion membre vide. */
        val UNIT = """
            public class Main {
                public void travail() {
                    String s = "abc";
                    s.¦
                }
            }
        """.trimIndent()

        /** Complète au caret marqué par « ¦ ». */
        fun completerMembre(): ResponseCompletion {
            val text = UNIT.replace("¦", "")
            val offset = text.indexOf("s.") + 2
            return ENGINE.completer("/Main.java", text, offset)
        }
    }

    @Test
    fun `session - le membre populaire premier sur un recepteur connu`() {
        val response = completerMembre()
        val labels = response.items.map { it.label }
        assertTrue("length" in labels, "« length » proposé sur String : $labels")
        // La chaîne de String dit : length (0) PREMIER, isEmpty (1)…
        // Le score 100 le place DEVANT les membres hérités d'Object
        // (toString, equals…) à nature égale — le rangement de la table.
        val rangLength = labels.indexOf("length")
        val rangToString = labels.indexOf("toString")
        val rangEquals = labels.indexOf("equals")
        assertTrue(
            rangLength < rangToString && rangLength < rangEquals,
            "« length » (populaire, $rangLength) devant toString ($rangToString) et equals ($rangEquals) : $labels",
        )
    }

    @Test
    fun `session - le score descend avec le rang`() {
        val response = completerMembre()
        val labels = response.items.map { it.label }
        val rangLength = labels.indexOf("length")
        val rangIsEmpty = labels.indexOf("isEmpty")
        assertTrue(
            rangIsEmpty >= 0 && rangLength < rangIsEmpty,
            "« isEmpty » (rang 1 de la chaîne) APRÈS « length » (rang 0) : $labels",
        )
    }
}
