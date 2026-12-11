// forge-lsp — preuves SESSION du chantier E (re-parse incrémentale —
// docs/plan-parite-kotlin.md §5-E) : la mutation d'un document connu
// passe par la fenêtre de déclaration, l'oscillation undo/redo retombe
// sur la mémoire des deux derniers reparse (E3), et les requêtes
// (diagnostics) servent l'arbre recollé SANS faux négatif ni fantôme.
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.api.SeverityKotlin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Le chantier E côté SESSION : une session NUE (le régime dégradé est le
 * terrain des familles par syntaxe — imports, inutilisé), les mutations
 * par [SessionLanguageKotlinDocuments.modifier] qui passent par la
 * re-parse fenêtrée, et les diagnostics qui doivent rester EXACTS.
 */
class ChantierESessionReparseTest {

    /** Session NUE (sans classpath — comme le chantier B2). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        return engine.createSession() as SessionLanguageKotlinDocuments
    }

    // ------------------------------------------------------------------
    // La fenêtre de déclaration — l'arbre recollé sert les requêtes.
    // ------------------------------------------------------------------

    /**
     * Une frappe dans la DEUXIÈME déclaration (la fenêtre) laisse les
     * diagnostics de la PREMIÈRE intacts : l'arbre reporté ne perd pas
     * un fait (l'import inutilisé de la première déclaration survit à
     * l'édition de la seconde — preuve par syntaxe, régime dégradé).
     */
    @Test
    fun `window - editing one declaration keeps the other declarations' diagnostics`() {
        val session = session()
        try {
            val source =
                "import a.b.Never\n\n" +
                    "fun one(): Int {\n    val cache = 42\n    return 0\n}\n\n" +
                    "fun two(x: Int): Int {\n    return x\n}\n"
            val uri = "file:///window.kt"
            session.open(uri, source)
            assertEquals(
                1,
                session.diagnostics(uri).count { it.code == CodeDiagnosticKotlin.IMPORT_INUTILISE },
                "the unused import is flagged before the edit",
            )

            // La frappe : un caractère DANS la deuxième déclaration.
            val body = source.indexOf("return x")
            val edited = source.substring(0, body) + "x + 1 // " + source.substring(body)
            session.modifier(uri, edited)

            val after = session.diagnostics(uri)
            assertEquals(
                1,
                after.count { it.code == CodeDiagnosticKotlin.IMPORT_INUTILISE },
                "the carried-over first declaration keeps its unused import",
            )
            assertEquals(
                1,
                after.count { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL },
                "the untouched local of the FIRST declaration is still flagged (carried tree)",
            )
        } finally {
            session.close()
        }
    }

    /**
     * Une frappe DANS la déclaration qui porte le diagnostic : la fenêtre
     * re-parse CETTE déclaration — corriger le code fait disparaître le
     * diagnostic (l'arbre recollé n'est pas un arbre fantôme).
     */
    @Test
    fun `window - editing the flagged declaration updates its diagnostics`() {
        val session = session()
        try {
            val source = "fun demo(): Int {\n    val cache = 42\n    return 0\n}\n"
            val uri = "file:///flagged.kt"
            session.open(uri, source)
            assertEquals(
                1,
                session.diagnostics(uri).count { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL },
                "the unused local is flagged before the fix",
            )

            // Le correctif manuscrit : la locale devient référencée.
            val retour = source.indexOf("return 0")
            val fixed = source.substring(0, retour) + "return cache" + source.substring(retour + "return 0".length)
            session.modifier(uri, fixed)

            assertTrue(
                session.diagnostics(uri).none { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL },
                "the windowed reparse sees the fix — the diagnostic disappears",
            )
        } finally {
            session.close()
        }
    }

    /**
     * La fenêtre peut être la LISTE D'IMPORTS : une frappe DANS une
     * directive d'import (l'enfant IMPORT_LIST de la racine) re-parse la
     * région des imports — le diagnostic suit le texte.
     */
    @Test
    fun `window - editing inside the import list is windowed too`() {
        val session = session()
        try {
            val source =
                "import a.b.First\nimport a.b.Never\nimport a.b.Last\n\nfun one(): Int = 1\n"
            val uri = "file:///imports.kt"
            session.open(uri, source)
            assertEquals(
                3,
                session.diagnostics(uri).count { it.code == CodeDiagnosticKotlin.IMPORT_INUTILISE },
                "the three unused imports are flagged",
            )

            // La frappe AU MILIEU de la liste (l'édit reste strictement
            // DANS l'étendue de l'enfant IMPORT_LIST — la fenêtre tient).
            val edited = source.replace("Never", "Nevah")
            session.modifier(uri, edited)
            val diagnostics = session.diagnostics(uri)
            val unused = diagnostics.filter { it.code == CodeDiagnosticKotlin.IMPORT_INUTILISE }
            assertEquals(3, unused.size, "the imports are still unused after the in-line edit")
            val nevah = unused.first { edited.substring(it.range.start, it.range.end).contains("Nevah") }
            assertEquals("import a.b.Nevah", edited.substring(nevah.range.start, nevah.range.end))
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // La mémoire des deux derniers reparse (E3) — l'oscillation.
    // ------------------------------------------------------------------

    /**
     * L'oscillation undo/redo : A → B → A → B — les états répétés ne
     * re-parsent RIEN (la mémoire ressert l'arbre), et les diagnostics
     * restent EXACTS à chaque pas (la preuve que l'arbre mémoïsé est
     * l'arbre juste, pas une relique).
     */
    @Test
    fun `memo - the undo oscillation serves the memoized tree exactly`() {
        val session = session()
        try {
            val textA = "fun demo(): Int {\n    val cache = 42\n    return 0\n}\n"
            val textB = "fun demo(): Int {\n    val cache = 42\n    return 1\n}\n"
            val uri = "file:///memo.kt"

            session.open(uri, textA)
            val diagnosticsA1 = session.diagnostics(uri).count { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL }
            assertEquals(1, diagnosticsA1, "A flags its unused local")

            session.modifier(uri, textB)
            assertEquals(
                1,
                session.diagnostics(uri).count { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL },
                "B still flags the unused local",
            )

            // L'UNDO : retour à A — l'arbre mémoïsé resservi.
            session.modifier(uri, textA)
            val afterUndo = session.diagnostics(uri)
            assertEquals(
                1,
                afterUndo.count { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL },
                "the undo returns the memoized A diagnostics",
            )
            val local = afterUndo.first { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL }
            assertEquals(
                textA.indexOf("cache"),
                local.range.start,
                "the memoized tree carries the EXACT offsets of A",
            )

            // Le REDO : retour à B — encore la mémoire.
            session.modifier(uri, textB)
            assertEquals(
                1,
                session.diagnostics(uri).count { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL },
                "the redo returns the memoized B diagnostics",
            )
        } finally {
            session.close()
        }
    }

    /**
     * Le texte INTACT ne re-parse rien : la mutation au même contenu
     * ressert le document courant (les diagnostics sont stables, la
     * session reste cohérente).
     */
    @Test
    fun `memo - an identical text is a no-op`() {
        val session = session()
        try {
            val source = "import a.b.Never\n\nfun one(): Int = 1\n"
            val uri = "file:///intact.kt"
            session.open(uri, source)
            val before = session.diagnostics(uri)
            session.modifier(uri, source)
            val after = session.diagnostics(uri)
            assertEquals(
                before.map { it.code to it.range.start to it.range.end },
                after.map { it.code to it.range.start to it.range.end },
                "the identical text keeps the exact same diagnostics",
            )
        } finally {
            session.close()
        }
    }

    /**
     * Un script `.kts` : la fenêtre (l'enfant SCRIPT) sert les
     * instructions de premier niveau — les diagnostics du script suivent
     * l'édition.
     */
    @Test
    fun `script - a kts edit is windowed and correct`() {
        val session = session()
        try {
            val source = "val top = 1\n\nfun main() {\n    val lonely = 2\n    println(top)\n}\n"
            val uri = "file:///script.kts"
            session.open(uri, source)
            assertEquals(
                1,
                session.diagnostics(uri).count { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL },
                "the lonely local of the script function is flagged",
            )
            val printed = source.indexOf("println(top)")
            session.modifier(
                uri,
                source.substring(0, printed) +
                    "println(top + lonely)" +
                    source.substring(printed + "println(top)".length),
            )
            assertTrue(
                session.diagnostics(uri).none { it.code == CodeDiagnosticKotlin.UNUSED_LOCAL },
                "the kts windowed reparse sees the reference",
            )
        } finally {
            session.close()
        }
    }
}
