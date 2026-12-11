// forge-lsp — preuves de la famille GÉNÉRIQUES (chantier B5 du plan de
// parité Kotlin — docs/plan-parite-kotlin.md §5-B5) :
// `kt.typeArgumentCount` (l'arité des arguments de type d'un appel NU —
// `f<Int>(…)`, `Boite<String, Int>(…)`) contre les témoins PROPRES du
// document courant (fonctions de premier niveau, classe du projet).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.api.SeverityKotlin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier B5 : l'arité des arguments de type sur une session
 * branchée stdlib (la preuve vit dans la passe typée par région).
 */
class ChantierB5GeneriquesTest {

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
        val copy = Files.createTempFile(root, "b5-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "b5:stdlib")),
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

    /** Les diagnostics du code demandé sur le document ouvert. */
    private fun codes(session: SessionLanguageKotlinDocuments, uri: String, code: CodeDiagnosticKotlin) =
        session.diagnostics(uri).filter { it.code == code }

    @Test
    fun `type-arity - a class call with the wrong type argument count is flagged`() {
        val session = session()
        try {
            val source = (
                "class Boite<T>(val contenu: T)\n" +
                    "fun demo(): Int {\n" +
                    "    val b = Boite<String, Int>(1)\n" +
                    "    return b.contenu\n" +
                    "}\n"
                )
            session.open("file:///classe.kt", source)
            val found = codes(session, "file:///classe.kt", CodeDiagnosticKotlin.TYPE_ARGUMENT_COUNT)
            assertEquals(1, found.size, "the wrong type arity is flagged : $found")
            assertTrue(found.single().message.contains("1"), "the message carries the expected count")
            assertTrue(found.single().severity == SeverityKotlin.ERROR, "severity is an ERROR")
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-arity - the matching class call stays silent`() {
        val session = session()
        try {
            val source = (
                "class Boite<T>(val contenu: T)\n" +
                    "fun demo(): Int {\n" +
                    "    val b = Boite<Int>(1)\n" +
                    "    return b.contenu\n" +
                    "}\n"
                )
            session.open("file:///classe-ok.kt", source)
            assertTrue(
                codes(session, "file:///classe-ok.kt", CodeDiagnosticKotlin.TYPE_ARGUMENT_COUNT).isEmpty(),
                "the matching type arity is never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-arity - a generic function call with the wrong count is flagged`() {
        val session = session()
        try {
            val source = (
                "fun <A> id(a: A): A = a\n" +
                    "fun demo(): Int {\n" +
                    "    return id<Int, Int>(1)\n" +
                    "}\n"
                )
            session.open("file:///fonction.kt", source)
            val found = codes(session, "file:///fonction.kt", CodeDiagnosticKotlin.TYPE_ARGUMENT_COUNT)
            assertEquals(1, found.size, "the wrong function type arity is flagged : $found")
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-arity - type arguments on a non-generic witness are flagged`() {
        val session = session()
        try {
            val source = (
                "fun somme(a: Int, b: Int): Int = a + b\n" +
                    "fun demo(): Int = somme<Int>(1, 2)\n"
                )
            session.open("file:///non-generique.kt", source)
            val found = codes(session, "file:///non-generique.kt", CodeDiagnosticKotlin.TYPE_ARGUMENT_COUNT)
            assertEquals(1, found.size, "type arguments on a non-generic witness are flagged : $found")
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-arity - without witness the call stays silent`() {
        val session = session()
        try {
            // `inconnu` resolves NOWHERE : no witness, no proof (D3).
            val source = "fun demo(): Int = inconnu<String>(1)\n"
            session.open("file:///sans-temoin.kt", source)
            assertTrue(
                codes(session, "file:///sans-temoin.kt", CodeDiagnosticKotlin.TYPE_ARGUMENT_COUNT).isEmpty(),
                "without a witness the type arity stays silent",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `type-arity - a homonymous member function stays silent`() {
        val session = session()
        try {
            // `aide` is a MEMBER — its type arity belongs to the class
            // members (the first-level witness is not reliable) : silence.
            val source = (
                "class C {\n" +
                    "    fun <T> aide(t: T): T = t\n" +
                    "    fun demo(): Int = aide<Int, Int>(1)\n" +
                    "}\n"
                )
            session.open("file:///membre.kt", source)
            assertTrue(
                codes(session, "file:///membre.kt", CodeDiagnosticKotlin.TYPE_ARGUMENT_COUNT).isEmpty(),
                "a homonymous member function mutes the first-level witness",
            )
        } finally {
            session.close()
        }
    }
}
