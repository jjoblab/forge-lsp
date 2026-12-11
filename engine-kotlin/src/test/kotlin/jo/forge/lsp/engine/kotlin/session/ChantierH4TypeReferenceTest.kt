// forge-lsp — preuves du chantier H4 du plan de parité Kotlin
// (docs/plan-parite-kotlin.md §5-H4) : TYPE_REFERENCE EST UN GENRE À
// PART. Une POSITION DE TYPE n'attend qu'un type — le type écrit d'une
// déclaration (`val x: Str|`), le paramètre (`fun f(p: Use|`), le type
// de retour, l'entrée d'une liste de supertypes (`class C : Bas|`), un
// argument de générique (`Array<Lis|`) — le régime propose DES TYPES
// SEULES : jamais de locales, jamais d'appelables, jamais de
// mots-clés. Les preuves négatives protègent les positions d'EXPRESSION
// (l'initialiseur `val x = tru|` reste le régime de nom — le jeu
// d'expression y vit).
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
 * Le chantier H4 : la classification TYPE_REFERENCE et son régime, sur
 * la session de bout en bout (le VRAI pipeline — classification, régime,
 * arrangement).
 */
class ChantierH4TypeReferenceTest {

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
        val copy = Files.createTempFile(root, "h4-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "h4:stdlib")),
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
    // Les positions de type — le genre TYPE_REFERENCE, types seuls.
    // ------------------------------------------------------------------

    @Test
    fun `type-position - a written type proposes types only`() {
        val session = session()
        try {
            val source = "val compte = 1\nfun total() { }\nval t: Str = \"\"\n"
            val proposals = proposals(
                session, "file:///h4-ecrit.kt", source, "val t: Str",
                KindContextKotlin.TYPE_REFERENCE,
            )
            val labels = proposals.map { it.label }
            assertTrue("String" in labels, "String se propose au préfixe Str : $labels")
            // Une position de type ne propose NI locale NI appelable NI
            // mot-clé.
            assertTrue("compte" !in labels, "la locale compte ne se propose pas : $labels")
            assertTrue("total" !in labels, "l'appelable total ne se propose pas : $labels")
            assertTrue(
                proposals.none { it.nature == NatureProposalKotlin.WORD_KEY },
                "aucun mot-clé ne se propose : ${proposals.map { it.label }}",
            )
            assertTrue(
                proposals.all {
                    it.nature == NatureProposalKotlin.CLASSE ||
                        it.nature == NatureProposalKotlin.INTERFACE
                },
                "toutes les propositions sont des types : ${proposals.map { it.label }}",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-position - a parameter type and a return type are type positions`() {
        val session = session()
        try {
            val source = "fun f(p: In): Boolean { return true }\n"
            val param = proposals(
                session, "file:///h4-param.kt", source, "fun f(p: In",
                KindContextKotlin.TYPE_REFERENCE,
            )
            assertTrue("Int" in param.map { it.label }, "Int se propose au paramètre : ${param.map { it.label }}")

            val retour = proposals(
                session, "file:///h4-retour.kt", source, "): Boole",
                KindContextKotlin.TYPE_REFERENCE,
            )
            assertTrue(
                "Boolean" in retour.map { it.label },
                "Boolean se propose au type de retour : ${retour.map { it.label }}",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-position - a supertype entry and a generic argument are type positions`() {
        val session = session()
        try {
            val supertype = proposals(
                session, "file:///h4-super.kt", "class C : Runna { }\n", "class C : Runna",
                KindContextKotlin.TYPE_REFERENCE,
            )
            assertTrue(
                "Runnable" in supertype.map { it.label },
                "Runnable se propose à l'entrée de supertype : ${supertype.map { it.label }}",
            )

            val generique = proposals(
                session, "file:///h4-generique.kt", "val l: Array<Lis = TODO()\n", "Array<Lis",
                KindContextKotlin.TYPE_REFERENCE,
            )
            assertTrue(
                "List" in generique.map { it.label },
                "List se propose en argument de générique : ${generique.map { it.label }}",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-position - just after the colon, the empty type is a type position`() {
        val session = session()
        try {
            // La référence de type VIDE vit dans l'arbre (récupération
            // d'erreur, zéro de large) — la position EST une position de
            // type, le catalogue KP8 s'y borne (préfixe vide).
            val proposals = proposals(
                session, "file:///h4-vide.kt", "val v:  = 1\n", "val v: ",
                KindContextKotlin.TYPE_REFERENCE,
            )
            val labels = proposals.map { it.label }
            assertTrue("Int" in labels, "le catalogue KP8 vit à préfixe vide : $labels")
            assertTrue(
                proposals.none { it.nature == NatureProposalKotlin.WORD_KEY },
                "aucun mot-clé à préfixe vide : $labels",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-position - a project type proposes by simple name with its nature`() {
        val session = session()
        try {
            val source = "interface Panneau { fun dessiner() }\nval p: Pannea = TODO()\n"
            val proposals = proposals(
                session, "file:///h4-projet.kt", source, "val p: Pannea",
                KindContextKotlin.TYPE_REFERENCE,
            )
            val panneau = proposals.firstOrNull { it.label == "Panneau" }
            assertTrue(panneau != null, "le type du projet Panneau se propose : ${proposals.map { it.label }}")
            assertEquals(NatureProposalKotlin.INTERFACE, panneau!!.nature, "la nature est lue du modèle")
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Les preuves négatives — les positions d'expression restent NOM.
    // ------------------------------------------------------------------

    @Test
    fun `expression-position - an initializer stays the name regime`() {
        val session = session()
        try {
            // L'initialiseur après `=` est une position d'EXPRESSION :
            // le jeu d'expression y vit (le régime de nom demeure).
            val proposals = proposals(
                session, "file:///h4-init.kt", "val x = tru\n", "val x = tru",
                KindContextKotlin.NAME,
            )
            assertTrue(
                "true" in proposals.map { it.label },
                "le mot-clé true vit dans l'initialiseur : ${proposals.map { it.label }}",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `expression-position - a call argument stays the name regime`() {
        val session = session()
        try {
            val source = "fun appel(x: Int) { }\nfun demo() { appel(nu) }\n"
            val proposals = proposals(
                session, "file:///h4-arg.kt", source, "appel(nu",
                KindContextKotlin.NAME,
            )
            assertTrue(
                "null" in proposals.map { it.label },
                "le mot-clé null vit dans l'argument d'appel : ${proposals.map { it.label }}",
            )
        } finally {
            session.close()
        }
    }
}
