// forge-lsp — preuves de la famille FLUX DE CONTRÔLE (chantier B4 du
// plan de parité Kotlin — docs/plan-parite-kotlin.md §5-B4) :
// `kt.uninitializedVariable` (la locale lue avant sa déclaration — la
// portée hisse le nom, seule l'initialisation est positionnelle) et
// `kt.breakOrContinueOutsideLoop` (le saut nu sans boucle englobante —
// la profondeur se réinitialise aux frontières lambda et fonction
// locale). Chaque code porte sa preuve POSITIVE (la bonne plage), sa
// preuve NÉGATIVE (le silence sur la forme légitime) et ses bornes
// conservatrices (membre homonyme, paramètre, saut étiqueté).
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
 * Le chantier B4 : les deux familles de flux de contrôle sur une session
 * branchée stdlib (la passe vit dans la garde sémantique par déclaration).
 */
class ChantierB4FluxTest {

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
        val copy = Files.createTempFile(root, "b4-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "b4:stdlib")),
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

    // ------------------------------------------------------------------
    // kt.uninitializedVariable — la locale lue avant sa déclaration.
    // ------------------------------------------------------------------

    @Test
    fun `uninitialized - a reference before the declaration is flagged`() {
        val session = session()
        try {
            val source = (
                "fun demo(): Int {\n" +
                    "    val total = cache + 1\n" +
                    "    val cache = 40\n" +
                    "    return total\n" +
                    "}\n"
                )
            session.open("file:///avant.kt", source)
            val found = codes(session, "file:///avant.kt", CodeDiagnosticKotlin.VARIABLE_NOT_INITIALIZED)
            assertEquals(1, found.size, "the reference before the declaration is flagged : $found")
            assertEquals(
                "cache",
                source.substring(found.single().range.start, found.single().range.end),
            )
            assertTrue(found.single().severity == SeverityKotlin.ERROR, "severity is an ERROR")
        } finally {
            session.close()
        }
    }

    @Test
    fun `uninitialized - a reference after the declaration stays silent`() {
        val session = session()
        try {
            val source = (
                "fun demo(): Int {\n" +
                    "    val cache = 40\n" +
                    "    return cache + 1\n" +
                    "}\n"
                )
            session.open("file:///apres.kt", source)
            assertTrue(
                codes(session, "file:///apres.kt", CodeDiagnosticKotlin.VARIABLE_NOT_INITIALIZED).isEmpty(),
                "a reference after the declaration is never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `uninitialized - a capturing lambda before the declaration is flagged`() {
        val session = session()
        try {
            // The lambda is DEFINED before `x` exists — Kotlin rejects
            // the capture before initialization.
            val source = (
                "fun demo(): Int {\n" +
                    "    val lecture = { valeur }\n" +
                    "    val valeur = 1\n" +
                    "    return lecture()\n" +
                    "}\n"
                )
            session.open("file:///capture.kt", source)
            val found = codes(session, "file:///capture.kt", CodeDiagnosticKotlin.VARIABLE_NOT_INITIALIZED)
            assertEquals(1, found.size, "the capturing lambda before the declaration is flagged : $found")
        } finally {
            session.close()
        }
    }

    @Test
    fun `uninitialized - a homonymous class member stays silent`() {
        val session = session()
        try {
            // `etat` is ALSO a class member — the reference could bind
            // the member (shadowing is the compiler's call) : silence.
            val source = (
                "class Demo {\n" +
                    "    private val etat = 0\n" +
                    "    fun calcule(): Int {\n" +
                    "        val total = etat + 1\n" +
                    "        val etat = 2\n" +
                    "        return total + etat\n" +
                    "    }\n" +
                    "}\n"
                )
            session.open("file:///membre.kt", source)
            assertTrue(
                codes(session, "file:///membre.kt", CodeDiagnosticKotlin.VARIABLE_NOT_INITIALIZED).isEmpty(),
                "a homonymous class member keeps the reference legitimate",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `uninitialized - a same-name earlier declaration silences`() {
        val session = session()
        try {
            // The FIRST `cache` is already declared when the reference
            // appears : it binds the declared one — silence.
            val source = (
                "fun demo(): Int {\n" +
                    "    val cache = 1\n" +
                    "    val total = cache + 1\n" +
                    "    if (total > 1) {\n" +
                    "        val cache = 2\n" +
                    "        return cache\n" +
                    "    }\n" +
                    "    return total\n" +
                    "}\n"
                )
            session.open("file:///ombre.kt", source)
            assertTrue(
                codes(session, "file:///ombre.kt", CodeDiagnosticKotlin.VARIABLE_NOT_INITIALIZED).isEmpty(),
                "an earlier same-name declaration provides the binding",
            )
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // kt.breakOrContinueOutsideLoop — le saut sans boucle.
    // ------------------------------------------------------------------

    @Test
    fun `jump - a bare break and continue outside any loop are flagged`() {
        val session = session()
        try {
            val source = (
                "fun demo(): Int {\n" +
                    "    break\n" +
                    "    continue\n" +
                    "    return 0\n" +
                    "}\n"
                )
            session.open("file:///nu.kt", source)
            val found = codes(session, "file:///nu.kt", CodeDiagnosticKotlin.JUMP_OUTSIDE_LOOP)
            assertEquals(2, found.size, "both bare jumps are flagged : $found")
            val words = found.map { source.substring(it.range.start, it.range.end) }
            assertEquals(listOf("break", "continue"), words)
            assertTrue(found.all { it.severity == SeverityKotlin.ERROR }, "severity is an ERROR")
        } finally {
            session.close()
        }
    }

    @Test
    fun `jump - a break inside while, for and do-while stays silent`() {
        val session = session()
        try {
            val source = (
                "fun demo(list: List<Int>): Int {\n" +
                    "    while (true) {\n" +
                    "        break\n" +
                    "    }\n" +
                    "    for (x in list) {\n" +
                    "        continue\n" +
                    "    }\n" +
                    "    do {\n" +
                    "        break\n" +
                    "    } while (false)\n" +
                    "    return 0\n" +
                    "}\n"
                )
            session.open("file:///boucles.kt", source)
            assertTrue(
                codes(session, "file:///boucles.kt", CodeDiagnosticKotlin.JUMP_OUTSIDE_LOOP).isEmpty(),
                "jumps inside their loops are never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `jump - a break inside a lambda inside a loop is flagged`() {
        val session = session()
        try {
            // The lambda boundary does NOT transmit the jump : the break
            // inside the lambda is OUTSIDE the loop for it.
            val source = (
                "fun demo(list: List<Int>): Int {\n" +
                    "    for (x in list) {\n" +
                    "        list.forEach {\n" +
                    "            if (it > 1) break\n" +
                    "        }\n" +
                    "    }\n" +
                    "    return 0\n" +
                    "}\n"
                )
            session.open("file:///lambda.kt", source)
            val found = codes(session, "file:///lambda.kt", CodeDiagnosticKotlin.JUMP_OUTSIDE_LOOP)
            assertEquals(1, found.size, "the break inside the lambda is outside the loop : $found")
        } finally {
            session.close()
        }
    }

    @Test
    fun `jump - a labeled break targeting a labeled block stays silent`() {
        val session = session()
        try {
            // `run bloc@{ … break@bloc }` is a LEGAL labeled-block jump —
            // even with NO loop around (the label alone makes it legal).
            val source = (
                "fun demo(): Int {\n" +
                    "    run bloc@{\n" +
                    "        if (true) break@bloc\n" +
                    "    }\n" +
                    "    return 0\n" +
                    "}\n"
                )
            session.open("file:///etiquette.kt", source)
            assertTrue(
                codes(session, "file:///etiquette.kt", CodeDiagnosticKotlin.JUMP_OUTSIDE_LOOP).isEmpty(),
                "labeled jumps can target labeled blocks — never flagged",
            )
        } finally {
            session.close()
        }
    }
}
