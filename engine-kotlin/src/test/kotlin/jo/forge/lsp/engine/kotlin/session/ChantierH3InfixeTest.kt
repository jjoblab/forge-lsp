// forge-lsp — preuves du chantier H3 du plan de parité Kotlin
// (docs/plan-parite-kotlin.md §5-H3) : COMPLÉTION INFIXE À UN OPÉRATEUR
// BINAIRE. Le caret vit dans le SEGMENT OPÉRATEUR d'une expression
// binaire NOMMÉE (`1 u|`, `b av|` — l'opération écrite est un
// IDENTIFIEUR, jamais un signe) : la position attend un OPÉRATEUR —
// les EXTENSIONS INFIXES du récepteur TYPÉ seules (projet puis
// classpath) et les MOTS-CLÉS binaires du langage (`in`, `is`, `as`).
// Les preuves négatives protègent les positions voisines : un SIGNE
// (`+`) n'est pas une position infixe (l'opérande droite y retombe au
// régime de nom), une extension NON infixée ne se propose jamais, un
// récepteur non typable rend une liste vide honnête (D3).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindContextKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.api.NatureProposalKotlin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier H3 : la classification INFIX et son régime, sur la session
 * de bout en bout (le VRAI pipeline — classification, régime,
 * arrangement).
 */
class ChantierH3InfixeTest {

    /** La racine temporaire de la copie du jar. */
    @TempDir
    lateinit var root: java.nio.file.Path

    /** Le jar kotlin-stdlib du classpath de test (jar physique). */
    private fun jarStdlib(): java.io.File =
        java.io.File(
            kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Session branchée sur le stdlib (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val copy = Files.createTempFile(root, "h3-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "h3:stdlib")),
            rootsSources = emptyList(),
        )
        engine.definirClasspath(classpath)
        val session = engine.createSession() as SessionLanguageKotlinDocuments
        session.definirClasspath(classpath)
        val limit = System.currentTimeMillis() + 90_000
        while (System.currentTimeMillis() < limit) {
            if (session.indexSiPret() != null) return session
            Thread.sleep(10)
        }
        throw AssertionError("la passe du moteur n'a pas publié (guichet toujours muet)")
    }

    /**
     * Les propositions au point d'ancre — le genre attendu se PROUVE
     * (la réponse rend le genre du contexte).
     */
    private fun proposals(
        session: SessionLanguageKotlinDocuments,
        uri: String,
        source: String,
        anchor: String,
        expected: KindContextKotlin,
    ): List<jo.forge.lsp.engine.kotlin.api.ProposalKotlin> {
        session.open(uri, source)
        val point = source.indexOf(anchor) + anchor.length
        val response = session.completionArrangee(uri, point)
        assertEquals(expected, response.kind, "le genre du contexte attendu")
        return response.proposals
    }

    // ------------------------------------------------------------------
    // Les positions d'opérateur — le genre INFIX, extensions seules.
    // ------------------------------------------------------------------

    @Test
    fun `operator-position - an Int receiver proposes the stdlib infix extensions`() {
        val session = session()
        try {
            val source = "val a = 1 u"
            val proposals = proposals(
                session, "file:///h3-stdlib-un.kt", source, "1 u",
                KindContextKotlin.INFIX,
            )
            val labels = proposals.map { it.label }
            assertTrue("until" in labels, "l'extension infixée until se propose : $labels")
            // Les infixées MEMBRES (`shl`) et génériques (`to`) ne se
            // proposent PAS : la position d'opérateur écrit attend un
            // IDENTIFIEUR, l'index ne porte que les EXTENSIONS à FQCN.
            assertTrue("shl" !in labels, "l'infixée membre shl ne se propose pas : $labels")
            assertTrue("to" !in labels, "l'infixée générique to ne se propose pas : $labels")
            assertTrue(
                proposals.all { it.nature == NatureProposalKotlin.FUNCTION },
                "toutes les propositions sont des fonctions : $labels",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `operator-position - the typed operator re-proposes itself`() {
        val session = session()
        try {
            // La binaire TRONQUÉE (opérande droite manquante, nœud
            // d'erreur ZÉRO DE LARGE) : le segment opérateur s'étend à
            // la fin de la binaire — le mot déjà écrit se re-propose.
            // (Le caret vit juste APRÈS l'opérateur : un BLANC le
            // succède mais la binaire ne l'englobe pas — l'opérande
            // droite s'y tape.)
            val source = "val d = 1 until"
            val proposals = proposals(
                session, "file:///h3-trailing.kt", source, "1 until",
                KindContextKotlin.INFIX,
            )
            val labels = proposals.map { it.label }
            assertEquals(listOf("until"), labels, "le préfixe until re-propose until seul")
        } finally {
            session.close()
        }
    }

    @Test
    fun `operator-position - the binary keywords complete an expression`() {
        val session = session()
        try {
            val i = proposals(
                session, "file:///h3-mot-i.kt", "val a = 1 i", "1 i",
                KindContextKotlin.INFIX,
            )
            val labelsI = i.map { it.label }
            assertTrue("in" in labelsI, "le mot-clé in se propose : $labelsI")
            assertTrue("is" in labelsI, "le mot-clé is se propose : $labelsI")
            assertTrue("as" !in labelsI, "le mot-clé as ne colle pas au préfixe i : $labelsI")
            assertTrue("until" !in labelsI, "l'extension until ne colle pas au préfixe i : $labelsI")

            val a = proposals(
                session, "file:///h3-mot-a.kt", "val a = 1 a", "1 a",
                KindContextKotlin.INFIX,
            )
            assertTrue("as" in a.map { it.label }, "le mot-clé as se propose au préfixe a")
        } finally {
            session.close()
        }
    }

    @Test
    fun `operator-position - the infix functions rank before the keywords`() {
        val session = session()
        try {
            // Le caret AVANT l'opérateur écrit (préfixe VIDE) : l'espace
            // complet du récepteur Int — les EXTENSIONS (nature
            // fonction) devant les MOTS-CLÉS binaires, la nature
            // départage (peseur de nature du genre INFIX).
            val source = "val a = 1 shl 2"
            val point = source.indexOf("shl")
            session.open("file:///h3-classement.kt", source)
            val response = session.completionArrangee("file:///h3-classement.kt", point)
            assertEquals(KindContextKotlin.INFIX, response.kind, "le genre du contexte attendu")
            val labels = response.proposals.map { it.label }
            val natures = response.proposals.map { it.nature }
            assertEquals(
                setOf("until", "downTo", "in", "is", "as"),
                labels.toSet(),
                "l'espace complet du récepteur Int : $labels",
            )
            assertTrue(
                natures.take(2).all { it == NatureProposalKotlin.FUNCTION },
                "les extensions infixes devant : $labels",
            )
            assertTrue(
                natures.drop(2).all { it == NatureProposalKotlin.WORD_KEY },
                "les mots-clés binaires derrière : $labels",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `operator-position - a project type proposes only its written infix extension`() {
        val session = session()
        try {
            val source =
                "class Bouteille(val volume: Int)\n" +
                    "infix fun Bouteille.avec(autre: Bouteille): Bouteille = " +
                    "Bouteille(volume + autre.volume)\n" +
                    "fun Bouteille.plaine(): Int = volume\n" +
                    "val b = Bouteille(1)\n" +
                    "val mel = b av"
            val proposals = proposals(
                session, "file:///h3-projet.kt", source, "b av",
                KindContextKotlin.INFIX,
            )
            val labels = proposals.map { it.label }
            assertEquals(listOf("avec"), labels, "l'extension infixée du projet seule : $labels")
            // Une extension NON infixée ne se propose jamais à la
            // position d'opérateur : le point d'appel exige `infix`.
            assertTrue("plaine" !in labels, "l'extension non infixée plaine ne se propose pas")
            // La position n'attend pas un type ni une locale.
            assertTrue("Bouteille" !in labels, "le type ne se propose pas : $labels")
        } finally {
            session.close()
        }
    }

    @Test
    fun `operator-position - a String receiver is honestly silent`() {
        val session = session()
        try {
            // `kotlin.String` ne porte AUCUNE extension infixée dans
            // le stdlib : la liste est vide, honnête (D3) — le genre
            // reste INFIX (le fait de grammaire ne dépend pas du
            // récepteur).
            val proposals = proposals(
                session, "file:///h3-texte.kt", "val s = \"abc\" u", "\"abc\" u",
                KindContextKotlin.INFIX,
            )
            assertTrue(proposals.isEmpty(), "un récepteur sans extension infixée rend vide : ${proposals.map { it.label }}")
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Les positions voisines — les preuves négatives du segment.
    // ------------------------------------------------------------------

    @Test
    fun `sign-position - a sign operator is never an infix position`() {
        val session = session()
        try {
            // L'opération `+` est un SIGNE, pas un identifieur : la
            // position n'est pas INFIX (l'opérande droite attend une
            // EXPRESSION — le régime de nom la sert).
            val proposals = proposals(
                session, "file:///h3-signe.kt", "val s = 1 + ", "1 + ",
                KindContextKotlin.NAME,
            )
            assertTrue(proposals.isNotEmpty(), "le régime de nom sert l'opérande droite")
        } finally {
            session.close()
        }
    }

    @Test
    fun `right-operand - a complete operator falls back to names`() {
        val session = session()
        try {
            // L'opérande DROITE écrite ferme le segment : le caret après
            // elle vit en position d'EXPRESSION (régime de nom).
            val proposals = proposals(
                session, "file:///h3-droite.kt", "val z = 1 shl 2", "1 shl 2",
                KindContextKotlin.NAME,
            )
            assertTrue(proposals.isNotEmpty(), "le régime de nom sert la suite de l'expression")
        } finally {
            session.close()
        }
    }

    @Test
    fun `untyped receiver - the regime is honest without a typed receiver`() {
        val session = session()
        try {
            // Le récepteur NON RÉSOLU ne type rien : la liste est vide,
            // honnête (D3) — le genre reste INFIX.
            val proposals = proposals(
                session, "file:///h3-inconnu.kt", "val u = inconnu av", "inconnu av",
                KindContextKotlin.INFIX,
            )
            assertTrue(proposals.isEmpty(), "un récepteur non typable rend vide : ${proposals.map { it.label }}")
        } finally {
            session.close()
        }
    }
}
