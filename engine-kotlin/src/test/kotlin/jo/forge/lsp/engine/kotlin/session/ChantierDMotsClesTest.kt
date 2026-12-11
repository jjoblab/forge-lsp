// forge-lsp — preuves du chantier D du plan de parité Kotlin
// (docs/plan-parite-kotlin.md §5-D) : les MOTS-CLÉS PAR POSITION — la
// grammaire seule décide des jeux, l'arbre dit la position (racine,
// membre de classe, instruction, expression), le préfixe filtre. Fini
// le régime uniforme qui proposait `companion` dans un corps de
// fonction et `return` à la racine.
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KindContextKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier D : les quatre positions et leurs jeux, sur la session de
 * bout en bout (le VRAI pipeline — classification, régime de nom,
 * arrangement).
 */
class ChantierDMotsClesTest {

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
        val copy = Files.createTempFile(root, "d-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "d:stdlib")),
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

    /** Les libellés proposés au point. */
    private fun labels(session: SessionLanguageKotlinDocuments, uri: String, source: String, anchor: String): List<String> {
        session.open(uri, source)
        val point = source.indexOf(anchor) + anchor.length
        val response = session.completionArrangee(uri, point)
        assertEquals(KindContextKotlin.NAME, response.kind, "le contexte est le régime de nom")
        return response.proposals.map { it.label }
    }

    @Test
    fun `top-level - cl proposes class, return stays silent`() {
        val session = session()
        try {
            val source = "fun demo() { }\ncl\n"
            val labels = labels(session, "file:///d-racine.kt", source, "cl")
            assertTrue("class" in labels, "class se propose à la racine au préfixe cl : $labels")
            assertTrue("return" !in labels, "return est ILLEGAL à la racine : $labels")
        } finally {
            session.close()
        }
    }

    @Test
    fun `class body - co proposes companion, return stays silent`() {
        val session = session()
        try {
            val source = "class Vue {\n    val titre = \"a\"\n    co\n}\n"
            val labels = labels(session, "file:///d-membre.kt", source, "co")
            assertTrue("companion" in labels, "companion se propose en corps de classe : $labels")
            assertTrue("return" !in labels, "return est ILLEGAL en corps de classe : $labels")
        } finally {
            session.close()
        }
    }

    @Test
    fun `statement - ret proposes return, companion stays silent`() {
        val session = session()
        try {
            val source = "fun demo() {\n    ret\n}\n"
            val labels = labels(session, "file:///d-instruction.kt", source, "ret")
            assertTrue("return" in labels, "return se propose en corps de fonction : $labels")
            assertTrue("companion" !in labels, "companion est ILLEGAL en corps de fonction : $labels")
        } finally {
            session.close()
        }
    }

    @Test
    fun `expression - an initializer proposes true, not val`() {
        val session = session()
        try {
            val source = "fun demo() {\n    val drapeau = tr\n}\n"
            val labels = labels(session, "file:///d-expression.kt", source, "tr")
            assertTrue("true" in labels, "true se propose en initialisateur : $labels")
            assertTrue("val" !in labels, "val n'est PAS une expression (l'initialisateur s'attend à une valeur) : $labels")
        } finally {
            session.close()
        }
    }

    @Test
    fun `expression - call arguments are an expression position`() {
        val session = session()
        try {
            val source = "fun appel(x: Int) { }\nfun demo() { appel(nu\n}\n"
            val labels = labels(session, "file:///d-argument.kt", source, "nu")
            assertTrue("null" in labels, "null se propose en argument d'appel : $labels")
            assertTrue("class" !in labels, "class n'est PAS une expression : $labels")
        } finally {
            session.close()
        }
    }

    @Test
    fun `loop - break and continue live only inside the loop`() {
        val session = session()
        try {
            val inside = labels(
                session, "file:///d-boucle.kt",
                "fun demo(list: List<Int>) {\n    for (x in list) {\n        br\n    }\n}\n",
                "br",
            )
            assertTrue("break" in inside, "break se propose DANS la boucle : $inside")

            val outside = labels(
                session, "file:///d-hors.kt",
                "fun demo() {\n    br\n}\n",
                "br",
            )
            assertTrue("break" !in outside, "break est ILLEGAL hors boucle : $outside")
        } finally {
            session.close()
        }
    }

    @Test
    fun `loop - a lambda inside the loop does not inherit the jumps`() {
        val session = session()
        try {
            // Un littéral de LAMBDA initialisant une locale DANS la boucle :
            // la frontière du lambda s'interpose — le jeu omet les sauts.
            val source = (
                "fun demo(list: List<Int>) {\n" +
                    "    for (x in list) {\n" +
                    "        val action = { br\n" +
                    "    }\n" +
                    "}\n"
                )
            val labels = labels(session, "file:///d-lambda.kt", source, "br")
            assertTrue(
                "break" !in labels,
                "le break d'un LAMBDA ne vise jamais la boucle englobante — le jeu l'omet : $labels",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `script - the kts top block carries the top-level game`() {
        val session = session()
        try {
            // En mode SCRIPT, le bloc de premier niveau porte les
            // DÉCLARATIONS : cl y propose class, return y est muet.
            val source = "val a = 1\ncl\n"
            session.open("file:///d-script.kts", source)
            val point = source.indexOf("cl") + 2
            val response = session.completionArrangee("file:///d-script.kts", point)
            assertEquals(KindContextKotlin.NAME, response.kind, "le contexte est le régime de nom")
            val labels = response.proposals.map { it.label }
            assertTrue("class" in labels, "class se propose au premier niveau d'un script : $labels")
            assertTrue("return" !in labels, "return est ILLEGAL au premier niveau d'un script : $labels")
        } finally {
            session.close()
        }
    }
}
