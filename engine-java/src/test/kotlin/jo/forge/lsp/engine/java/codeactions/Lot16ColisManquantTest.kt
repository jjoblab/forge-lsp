package jo.forge.lsp.engine.java.codeactions

import jo.forge.lsp.engine.java.JavaEngine
import jo.forge.lsp.engine.java.diagnostics.Diagnostic
import jo.forge.lsp.engine.java.diagnostics.TextRange
import jo.forge.lsp.engine.java.diagnostics.Severity
import jo.forge.lsp.engine.java.IndexNames
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/**
 * Lot L16 — LE COLIS MANQUANT : l'import ÉCRIT qui ne résout dans AUCUN
 * candidat du classpath devient un correcteur de DÉPENDANCE
 * (`quickfix.dependency`) — le plan [ModCommande.Dependance] porte le
 * nom qualifié, l'HÔTE l'exécute (le moteur reste lecture seule, D5).
 *
 * Les trois preuves du contrat :
 *  - l'import INTRUVABLE sans candidat → l'action existe, sans édits ;
 *  - l'import introuvable AVEC candidats → l'action n'existe PAS
 *    (l'import est le bon correctif, l'artefact est déjà là) ;
 *  - le type NU non résolu (pas un import) → l'action n'existe PAS
 *    (un nom nu est souvent une coquille : le colis ne se propose pas).
 */
class Lot16ColisManquantTest {

    private companion object {

        lateinit var SERVICE_SANS_INDEX: ServiceActionsCode

        lateinit var SERVICE_AVEC_INDEX: ServiceActionsCode

        /** Index factice PRÊT : la bibliothèque factice y vit, rien d'autre. */
        private class IndexFactice : IndexNames {
            override fun isPret(): Boolean = true

            override fun addObserverPret(observer: () -> Unit) {
                observer()
            }

            override fun jarOf(fqcn: String): String? = null

            override fun namesPerPrefix(prefix: String, limit: Int): List<String> = emptyList()

            override fun fqnsForSimpleName(name: String): List<String> =
                if (name == "VersionJava") listOf("jo.forge.ecjart.compat.VersionJava") else emptyList()

            override fun isPkg(pkg: String): Boolean = false

            override fun subPkgsDirects(pkg: String): List<String> = emptyList()

            override fun typesInPkg(pkg: String): List<String> = emptyList()

            override fun membersStatic(fqcn: String): List<String> = emptyList()
        }

        fun offsetOf(source: String, word: String, occurrence: Int = 0): Int {
            var position = -1
            repeat(occurrence + 1) { position = source.indexOf(word, position + 1) }
            return position
        }

        fun diagnostic(
            id: Long,
            arguments: List<String>,
            start: Int,
            end: Int,
        ): Diagnostic = Diagnostic(
            severity = Severity.ERROR,
            message = "synthétique",
            range = TextRange(start, end),
            code = id.toString(),
            arguments = arguments,
        )

        @BeforeAll
        @JvmStatic
        fun beforeAll() {
            SERVICE_SANS_INDEX = ServiceActionsCode()
            SERVICE_AVEC_INDEX = ServiceActionsCode(
                JavaEngine(emptyList(), emptyList(), null, "17", null, IndexFactice()),
            )
        }
    }

    // ---- 1. l'import introuvable sans candidat → le colis -------------- //

    @Test
    fun `l import introuvable sans candidat devient le colis`() {
        val source = """
            package demo;

            import retrofit2.Response;

            class A { }
        """.trimIndent()
        val start = offsetOf(source, "import retrofit2.Response;")
        // ImportNotFound=268435846, l'argument porte le FQCN écrit.
        val diagnostic = diagnostic(268435846L, listOf("retrofit2.Response"), start, start + 7)
        val actions = SERVICE_SANS_INDEX.actions("A.java", source, diagnostic)
        val colis = actions.filter { it.kind == "quickfix.dependency" }
        assertEquals(1, colis.size, "une action quickfix.dependency")
        val commande = colis[0].commande as ModCommande.Dependance
        assertEquals("retrofit2.Response", commande.fqcn, "le nom qualifié écrit voyage")
        assertTrue(
            colis[0].title.contains("retrofit2.Response"),
            "le titre dit l'artefact manquant : « ${colis[0].title} »",
        )
        assertEquals(0, colis[0].edits.size, "le colis ne porte AUCUN édit (le build est à l'hôte)")
    }

    // ---- 2. l'import introuvable AVEC candidat → pas de colis ---------- //

    @Test
    fun `l import introuvable avec candidat ne propose pas le colis`() {
        val source = """
            package demo;

            import jo.forge.ecjart.compat.VersionJava;

            class A { }
        """.trimIndent()
        val start = offsetOf(source, "import jo.forge.ecjart.compat.VersionJava;")
        val diagnostic = diagnostic(268435846L, listOf("jo.forge.ecjart.compat.VersionJava"), start, start + 7)
        val actions = SERVICE_AVEC_INDEX.actions("A.java", source, diagnostic)
        // l'index connaît la cible : le correctif d'IMPORT vit (ou rien si
        // le nom résout), le colis JAMAIS (l'artefact est déjà au classpath)
        assertNull(
            actions.firstOrNull { it.kind == "quickfix.dependency" },
            "pas de colis quand le classpath connaît la cible",
        )
    }

    // ---- 3. le type NU non résolu → pas de colis ------------------------ //

    @Test
    fun `le type nu non résolu ne propose pas le colis`() {
        val source = """
            package demo;

            class A { VersionJava v; }
        """.trimIndent()
        val start = offsetOf(source, "VersionJava")
        // UndefinedType=16777218 : un nom NU, pas une directive d'import.
        val diagnostic = diagnostic(16777218L, listOf("VersionJava"), start, start + 11)
        val actions = SERVICE_SANS_INDEX.actions("A.java", source, diagnostic)
        assertNull(
            actions.firstOrNull { it.kind == "quickfix.dependency" },
            "un nom nu n'est pas un colis (souvent une coquille)",
        )
    }

    // ---- 4. la forme préfixée du code se lit aussi ---------------------- //

    @Test
    fun `la forme préfixée du code import introuvable se lit`() {
        val source = """
            package demo;

            import okhttp3.OkHttpClient;

            class A { }
        """.trimIndent()
        val start = offsetOf(source, "import okhttp3.OkHttpClient;")
        val diagnostic = Diagnostic(
            severity = Severity.ERROR,
            message = "synthétique",
            range = TextRange(start, start + 7),
            code = "ecj:268435846",
            arguments = listOf("okhttp3.OkHttpClient"),
        )
        val actions = SERVICE_SANS_INDEX.actions("A.java", source, diagnostic)
        val colis = actions.firstOrNull { it.kind == "quickfix.dependency" }
        assertNotNull(colis, "la forme « ecj:268435846 » se lit comme l'import introuvable")
        assertEquals("okhttp3.OkHttpClient", (colis.commande as ModCommande.Dependance).fqcn)
    }
}
