// forge-lsp — preuves de la famille INUTILISÉ (chantier B2 du plan de
// parité Kotlin — docs/plan-parite-kotlin.md §5-B2) : `kt.unusedLocal`,
// `kt.unusedParameter`, `kt.unusedPrivate` — chaque code porte ses
// preuves POSITIVES (le code naît à la bonne plage — le jeton NOM),
// NÉGATIVES (il SE TAIT sur la forme légitime — la discipline « jamais
// de faux positif ») et ses CORRECTIFS. La famille est PAR SYNTAXE
// SEULE : toute la suite tourne SANS classpath — la preuve vivante que
// le régime dégradé la sert (comme les imports).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.api.SeverityKotlin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Le chantier B2 : les trois familles de l'inutilisé, sur une session
 * NUE (aucun classpath posé — le guichet d'index reste muet : les
 * diagnostics de la famille arrivent quand même, la dégradation
 * honnête s'y prouve).
 */
class ChantierB2UnusedTest {

    /** Session NUE (sans classpath : le régime dégradé est le terrain de la preuve). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        return engine.createSession() as SessionLanguageKotlinDocuments
    }

    /** Les diagnostics du code demandé sur le document ouvert. */
    private fun codes(session: SessionLanguageKotlinDocuments, uri: String, code: CodeDiagnosticKotlin) =
        session.diagnostics(uri).filter { it.code == code }

    // ------------------------------------------------------------------
    // kt.unusedLocal — le val/var local jamais référencé dans son bloc.
    // ------------------------------------------------------------------

    @Test
    fun `local - a never-referenced val in a block is flagged on its name`() {
        val session = session()
        try {
            val source = "fun demo(): Int {\n    val cache = 42\n    return 0\n}\n"
            session.open("file:///local.kt", source)
            val found = codes(session, "file:///local.kt", CodeDiagnosticKotlin.UNUSED_LOCAL)
            assertEquals(1, found.size, "the never-referenced local is flagged : $found")
            val diagnostic = found.single()
            assertEquals("cache", source.substring(diagnostic.range.start, diagnostic.range.end))
            assertTrue(diagnostic.severity == SeverityKotlin.WARNING, "severity is a WARNING")
        } finally {
            session.close()
        }
    }

    @Test
    fun `local - a referenced val stays silent`() {
        val session = session()
        try {
            val source = "fun demo(): Int {\n    val cache = 42\n    return cache\n}\n"
            session.open("file:///local-ok.kt", source)
            assertTrue(
                codes(session, "file:///local-ok.kt", CodeDiagnosticKotlin.UNUSED_LOCAL).isEmpty(),
                "a referenced local is never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `local - a string template usage counts as a reference`() {
        val session = session()
        try {
            val source = "fun demo(): String {\n    val cache = 42\n    return \"v=\$cache\"\n}\n"
            session.open("file:///local-template.kt", source)
            assertTrue(
                codes(session, "file:///local-template.kt", CodeDiagnosticKotlin.UNUSED_LOCAL).isEmpty(),
                "a template usage (\$cache) counts as a reference",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `local - a capturing lambda usage counts as a reference`() {
        val session = session()
        try {
            val source = (
                "fun demo(): Int {\n" +
                    "    val cache = 42\n" +
                    "    return listOf(1).map { cache }.first()\n" +
                    "}\n"
                )
            session.open("file:///local-lambda.kt", source)
            assertTrue(
                codes(session, "file:///local-lambda.kt", CodeDiagnosticKotlin.UNUSED_LOCAL).isEmpty(),
                "a capturing lambda usage counts as a reference",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `local - underscore names and destructuring stay silent`() {
        val session = session()
        try {
            val source = (
                "fun demo(p: Pair<Int, Int>): Int {\n" +
                    "    val _ = 1\n" +
                    "    val _unused = 2\n" +
                    "    val (a, b) = p\n" +
                    "    return a + b\n" +
                    "}\n"
                )
            session.open("file:///local-silent.kt", source)
            assertTrue(
                codes(session, "file:///local-silent.kt", CodeDiagnosticKotlin.UNUSED_LOCAL).isEmpty(),
                "underscore names (intent) and destructuring entries are never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `local - a broken sibling block does not mute a clean one`() {
        val session = session()
        try {
            // The SECOND function block is broken (missing brace) — the
            // FIRST block is clean, its local is still flagged.
            val source = (
                "fun demo(): Int {\n" +
                    "    val cache = 42\n" +
                    "    return 0\n" +
                    "}\n" +
                    "fun broken() {\n" +
                    "    val y = 1\n"
                )
            session.open("file:///local-mixte.kt", source)
            val found = codes(session, "file:///local-mixte.kt", CodeDiagnosticKotlin.UNUSED_LOCAL)
            assertEquals(1, found.size, "only the CLEAN block reports its local : $found")
            assertEquals("cache", source.substring(found.single().range.start, found.single().range.end))
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // kt.unusedParameter — le paramètre que son contexte ne lit jamais.
    // ------------------------------------------------------------------

    @Test
    fun `parameter - a named function parameter never read is flagged`() {
        val session = session()
        try {
            val source = "fun demo(count: Int) {\n    println(\"go\")\n}\n"
            session.open("file:///param.kt", source)
            val found = codes(session, "file:///param.kt", CodeDiagnosticKotlin.UNUSED_PARAMETER)
            assertEquals(1, found.size, "the never-read parameter is flagged : $found")
            assertEquals("count", source.substring(found.single().range.start, found.single().range.end))
        } finally {
            session.close()
        }
    }

    @Test
    fun `parameter - a read parameter stays silent`() {
        val session = session()
        try {
            val source = "fun demo(count: Int) {\n    println(count)\n}\n"
            session.open("file:///param-ok.kt", source)
            assertTrue(
                codes(session, "file:///param-ok.kt", CodeDiagnosticKotlin.UNUSED_PARAMETER).isEmpty(),
                "a read parameter is never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `parameter - a sibling default value counts as a usage`() {
        val session = session()
        try {
            // `base` is only used in `default`'s DEFAULT VALUE — a usage
            // (the reference reads the sibling defaults) ; `unused` never.
            val source = "fun demo(base: Int, unused: Int, default: Int = base): Int = default\n"
            session.open("file:///param-default.kt", source)
            val found = codes(session, "file:///param-default.kt", CodeDiagnosticKotlin.UNUSED_PARAMETER)
            assertEquals(1, found.size, "only the never-read parameter is flagged : $found")
            assertEquals("unused", source.substring(found.single().range.start, found.single().range.end))
        } finally {
            session.close()
        }
    }

    @Test
    fun `parameter - contractual signatures stay silent`() {
        val session = session()
        try {
            val source = (
                "interface I { fun m(u: Int) { println(u) } }\n" +
                    "abstract class A { abstract fun n(v: Int) }\n" +
                    "class C : I {\n" +
                    "    override fun m(u: Int) { }\n" +
                    "}\n" +
                    "fun main(args: Array<String>) { }\n"
                )
            session.open("file:///param-contract.kt", source)
            assertTrue(
                codes(session, "file:///param-contract.kt", CodeDiagnosticKotlin.UNUSED_PARAMETER).isEmpty(),
                "override / abstract / interface members / main are contractual — never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `parameter - an explicit lambda parameter never read is flagged`() {
        val session = session()
        try {
            val source = "fun demo(): Int = listOf(1).map { element -> 2 }.first()\n"
            session.open("file:///param-lambda.kt", source)
            val found = codes(session, "file:///param-lambda.kt", CodeDiagnosticKotlin.UNUSED_PARAMETER)
            assertEquals(1, found.size, "the never-read lambda parameter is flagged : $found")
            assertEquals("element", source.substring(found.single().range.start, found.single().range.end))
        } finally {
            session.close()
        }
    }

    @Test
    fun `parameter - implicit it and destructuring entries stay silent`() {
        val session = session()
        try {
            val source = (
                "fun demo(): Int {\n" +
                    "    val a = listOf(1).map { it + 1 }.first()\n" +
                    "    val b = listOf(1 to 2).sumOf { (x, y) -> x + y }\n" +
                    "    return a + b\n" +
                    "}\n"
                )
            session.open("file:///param-it.kt", source)
            assertTrue(
                codes(session, "file:///param-it.kt", CodeDiagnosticKotlin.UNUSED_PARAMETER).isEmpty(),
                "implicit it (no parameter node) and destructuring entries are never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `parameter - a local function parameter is flagged`() {
        val session = session()
        try {
            val source = (
                "fun demo(): Int {\n" +
                    "    fun local(unread: Int) = 1\n" +
                    "    return local(2)\n" +
                    "}\n"
                )
            session.open("file:///param-local.kt", source)
            val found = codes(session, "file:///param-local.kt", CodeDiagnosticKotlin.UNUSED_PARAMETER)
            assertEquals(1, found.size, "the local function's unread parameter is flagged : $found")
            assertEquals("unread", source.substring(found.single().range.start, found.single().range.end))
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // kt.unusedPrivate — le privé jamais référencé dans le fichier.
    // ------------------------------------------------------------------

    @Test
    fun `private - a never-referenced private top-level function and property are flagged`() {
        val session = session()
        try {
            val source = (
                "private fun helper() = 1\n" +
                    "private val cache = 2\n" +
                    "fun publicApi() = 3\n"
                )
            session.open("file:///priv.kt", source)
            val found = codes(session, "file:///priv.kt", CodeDiagnosticKotlin.UNUSED_PRIVATE)
            assertEquals(2, found.size, "the private function AND property are flagged : $found")
            val names = found.map { source.substring(it.range.start, it.range.end) }
            assertEquals(listOf("helper", "cache"), names, "both name tokens are flagged in document order")
        } finally {
            session.close()
        }
    }

    @Test
    fun `private - a referenced private stays silent`() {
        val session = session()
        try {
            val source = (
                "private val cache = 2\n" +
                    "private fun helper() = cache\n" +
                    "val exposed = helper() + cache\n"
                )
            session.open("file:///priv-ok.kt", source)
            assertTrue(
                codes(session, "file:///priv-ok.kt", CodeDiagnosticKotlin.UNUSED_PRIVATE).isEmpty(),
                "referenced privates are never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `private - an unused private class member is flagged`() {
        val session = session()
        try {
            val source = (
                "class C {\n" +
                    "    private val internal = 1\n" +
                    "    fun api() = 2\n" +
                    "}\n"
                )
            session.open("file:///priv-member.kt", source)
            val found = codes(session, "file:///priv-member.kt", CodeDiagnosticKotlin.UNUSED_PRIVATE)
            assertEquals(1, found.size, "the unused private member is flagged : $found")
            assertEquals("internal", source.substring(found.single().range.start, found.single().range.end))
        } finally {
            session.close()
        }
    }

    @Test
    fun `private - public declarations and private classes stay silent`() {
        val session = session()
        try {
            // A public val (API surface) and a private CLASS (usages can
            // be qualified) are NOT covered by the family.
            val source = (
                "val publicState = 1\n" +
                    "private class Holder\n"
                )
            session.open("file:///priv-silent.kt", source)
            assertTrue(
                codes(session, "file:///priv-silent.kt", CodeDiagnosticKotlin.UNUSED_PRIVATE).isEmpty(),
                "public declarations and private classes are never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `private - an operator convention usage stays silent`() {
        val session = session()
        try {
            // `plus` is called via `+` — the call site never names it :
            // the family stays silent on operators.
            val source = (
                "private operator fun Int.plus2(other: Int) = this + other\n" +
                    "val use = 1 + 2\n"
                )
            session.open("file:///priv-operator.kt", source)
            assertTrue(
                codes(session, "file:///priv-operator.kt", CodeDiagnosticKotlin.UNUSED_PRIVATE).isEmpty(),
                "private operators are never flagged (their call sites do not name them)",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `private - a broken file suspends the whole private family`() {
        val session = session()
        try {
            val source = (
                "private val cache = 1\n" +
                    "fun broken( {\n"
                )
            session.open("file:///priv-casse.kt", source)
            assertTrue(
                codes(session, "file:///priv-casse.kt", CodeDiagnosticKotlin.UNUSED_PRIVATE).isEmpty(),
                "a parse error anywhere suspends the file-wide private family (lost references)",
            )
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Les CORRECTIFS TEXTE (miroirs exacts des preuves).
    // ------------------------------------------------------------------

    @Test
    fun `quickfix - removing a pure local removes its whole line`() {
        val session = session()
        try {
            val source = "fun demo(): Int {\n    val cache = 42\n    return 0\n}\n"
            session.open("file:///fixe-local.kt", source)
            val fix = session.quickfixesText("file:///fixe-local.kt")
                .first { it.title.startsWith("Retirer la variable") }
            assertEquals("    val cache = 42\n", source.substring(fix.range.start, fix.range.end))
            assertEquals("", fix.text, "the replacement is EMPTY (line-granular removal)")
        } finally {
            session.close()
        }
    }

    @Test
    fun `quickfix - removing a local with a call initializer keeps the initializer`() {
        val session = session()
        try {
            val source = "fun demo(list: MutableList<Int>): Int {\n    val head = list.removeAt(0)\n    return 0\n}\n"
            session.open("file:///fixe-effet.kt", source)
            val fix = session.quickfixesText("file:///fixe-effet.kt")
                .first { it.title.startsWith("Retirer la variable") }
            assertEquals("val head = list.removeAt(0)", source.substring(fix.range.start, fix.range.end))
            assertEquals("list.removeAt(0)", fix.text, "the CALL initializer survives as a statement")
        } finally {
            session.close()
        }
    }

    @Test
    fun `quickfix - renaming a lambda parameter to underscore`() {
        val session = session()
        try {
            val source = "fun demo(): Int = listOf(1).map { element -> 2 }.first()\n"
            session.open("file:///fixe-param.kt", source)
            val fix = session.quickfixesText("file:///fixe-param.kt")
                .first { it.title.startsWith("Renommer le paramètre") }
            assertEquals("element", source.substring(fix.range.start, fix.range.end))
            assertEquals("_", fix.text, "the replacement is the underscore convention")
        } finally {
            session.close()
        }
    }

    @Test
    fun `quickfix - removing a private takes its KDoc along`() {
        val session = session()
        try {
            val source = (
                "/**\n" +
                    " * L'aide interne.\n" +
                    " */\n" +
                    "private fun helper() = 1\n" +
                    "fun api() = 2\n"
                )
            session.open("file:///fixe-priv.kt", source)
            val fix = session.quickfixesText("file:///fixe-priv.kt")
                .first { it.title.startsWith("Retirer la fonction privée") }
            assertEquals(
                "/**\n * L'aide interne.\n */\nprivate fun helper() = 1\n",
                source.substring(fix.range.start, fix.range.end),
                "the KDoc goes with the declaration (line-granular removal)",
            )
            assertEquals("", fix.text)
        } finally {
            session.close()
        }
    }
}
