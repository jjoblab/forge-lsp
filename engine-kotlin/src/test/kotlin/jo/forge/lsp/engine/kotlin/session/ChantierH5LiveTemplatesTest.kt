// forge-lsp — preuves du chantier H5 du plan de parité Kotlin
// (docs/plan-parite-kotlin.md §5-H5) : les MODÈLES VIVANTS — les
// squelettes de frappe de la référence de l'atelier naissent dans le
// régime de nom : `fun` (le squelette de fonction — le modèle OMBRE le
// mot-clé nu), `main` (le point d'entrée au premier niveau), `ifn` et
// `inn` (les gardes de nullité dans les instructions). L'insertion est
// MULTI-LIGNES au format snippet LSP (`$0` marque le caret) — les
// preuves négatives tiennent le jeu de positions (`main` ne vit PAS
// dans un corps, `ifn` ne vit PAS au premier niveau).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindContextKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier H5 : les modèles vivants, sur la session de bout en bout
 * (le VRAI pipeline — classification, régime de nom, arrangement).
 */
class ChantierH5LiveTemplatesTest {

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
        val copy = Files.createTempFile(root, "h5-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "h5:stdlib")),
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

    /** La proposition du libellé demandé au point d'ancre (le régime de nom prouvé). */
    private fun proposalAt(
        session: SessionLanguageKotlinDocuments,
        uri: String,
        source: String,
        anchor: String,
        label: String,
    ): jo.forge.lsp.engine.kotlin.api.ProposalKotlin? {
        session.open(uri, source)
        val point = source.indexOf(anchor) + anchor.length
        val response = session.completionArrangee(uri, point)
        assertEquals(KindContextKotlin.NAME, response.kind, "le contexte est le régime de nom")
        return response.proposals.firstOrNull { it.label == label }
    }

    // ------------------------------------------------------------------
    // Les preuves positives — les squelettes et leur insertion.
    // ------------------------------------------------------------------

    @Test
    fun `fun - the template shadows the bare keyword with the skeleton`() {
        val session = session()
        try {
            val funTemplate = proposalAt(
                session, "file:///h5-fun.kt", "fu\n", "fu", "fun",
            )
            assertNotNull(funTemplate, "le modèle fun se propose au préfixe fu")
            assertEquals(
                "fun ${'$'}0() {\n\n}",
                funTemplate!!.textInsertion,
                "l'insertion est le SQUELETTE multi-lignes au format snippet",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `main - the entry point proposes its skeleton at top level`() {
        val session = session()
        try {
            val main = proposalAt(
                session, "file:///h5-main.kt", "mai\n", "mai", "main",
            )
            assertNotNull(main, "le modèle main se propose au préfixe mai")
            assertEquals(
                "fun main() {\n    ${'$'}0\n}",
                main!!.textInsertion,
                "l'insertion porte le point d'entrée avec le caret au corps",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `ifn and inn - the null guards propose inside a body`() {
        val session = session()
        try {
            val source = "fun demo() {\n    ifn\n}\n"
            val ifn = proposalAt(session, "file:///h5-ifn.kt", source, "    ifn", "ifn")
            assertNotNull(ifn, "le modèle ifn se propose dans un corps")
            assertEquals(
                "if (${'$'}0 == null) {\n\n}",
                ifn!!.textInsertion,
                "l'insertion est la garde de nullité",
            )

            val sourceInn = "fun demo() {\n    inn\n}\n"
            val inn = proposalAt(session, "file:///h5-inn.kt", sourceInn, "    inn", "inn")
            assertNotNull(inn, "le modèle inn se propose dans un corps")
            assertEquals(
                "if (${'$'}0 != null) {\n\n}",
                inn!!.textInsertion,
                "l'insertion est la garde de non-nullité",
            )
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Les preuves négatives — le jeu de positions tient.
    // ------------------------------------------------------------------

    @Test
    fun `main - inside a body the entry point stays silent`() {
        val session = session()
        try {
            val source = "fun demo() {\n    mai\n}\n"
            val main = proposalAt(session, "file:///h5-main-corps.kt", source, "    mai", "main")
            assertNull(main, "main ne vit PAS dans un corps (le jeu de positions tient)")
        } finally {
            session.close()
        }
    }

    @Test
    fun `ifn - at top level the null guard stays silent`() {
        val session = session()
        try {
            val ifn = proposalAt(session, "file:///h5-ifn-racine.kt", "ifn\n", "ifn", "ifn")
            assertNull(ifn, "ifn ne vit PAS au premier niveau (une instruction y est illégale)")
        } finally {
            session.close()
        }
    }

    @Test
    fun `fun - the template keeps its skeleton at a broken prefix`() {
        val session = session()
        try {
            // Le préfixe F ne répond plus au déclencheur fun — le mot-clé
            // nu seul ne se propose pas non plus (l'anti-rebond du
            // préfixe du régime de nom).
            val source = "fun demo() { }\nfuX\n"
            val broken = proposalAt(session, "file:///h5-casse.kt", source, "fuX", "fun")
            assertNull(broken, "le préfixe cassé ne propose pas le modèle fun")
        } finally {
            session.close()
        }
    }
}
