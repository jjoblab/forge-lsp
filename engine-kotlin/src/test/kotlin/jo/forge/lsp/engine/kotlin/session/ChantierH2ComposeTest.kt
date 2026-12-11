// forge-lsp — preuves du chantier H2 du plan de parité Kotlin
// (docs/plan-parite-kotlin.md §5-H2) : le CONTEXTE COMPOSE — le
// diagnostic `kt.composableInvocation` (l'appel d'une `@Composable`
// PROUVÉE hors fonction composable — le corps DIRECT de la porteuse,
// une frontière de LAMBDA coupe la preuve) et le BOOST DE RANGEMENT (les
// candidates composites du document montent dans un contexte composable).
// L'annotation se prouve par IMPORT EXACT du runtime — un `@Composable`
// d'un autre paquet n'est pas le plugin Compose (silence, D3).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindContextKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.api.SeverityKotlin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier H2 : le contexte Compose, sur la session de bout en bout
 * (le VRAI pipeline — passe sémantique, complétion, arrangement).
 */
class ChantierH2ComposeTest {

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
        val copy = Files.createTempFile(root, "h2-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "h2:stdlib")),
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

    // ------------------------------------------------------------------
    // kt.composableInvocation — le diagnostic.
    // ------------------------------------------------------------------

    @Test
    fun `composable-invocation - outside a composable context the call is flagged`() {
        val session = session()
        try {
            val source = (
                "import androidx.compose.runtime.Composable\n" +
                    "@Composable\n" +
                    "fun Ecran() { }\n" +
                    "fun demo() { Ecran() }\n"
                )
            session.open("file:///h2-hors.kt", source)
            val prouve = session.diagnostics("file:///h2-hors.kt")
                .filter { it.code == CodeDiagnosticKotlin.COMPOSABLE_INVOCATION }
            assertEquals(1, prouve.size, "l'appel composable hors contexte se signe : $prouve")
            val diagnostic = prouve.single()
            assertEquals("Ecran", source.substring(diagnostic.range.start, diagnostic.range.end))
            assertEquals(SeverityKotlin.ERROR, diagnostic.severity, "la sévérité est une ERREUR")
        } finally {
            session.close()
        }
    }

    @Test
    fun `composable-invocation - inside a composable context the call stays silent`() {
        val session = session()
        try {
            val source = (
                "import androidx.compose.runtime.Composable\n" +
                    "@Composable\n" +
                    "fun Ecran() { }\n" +
                    "@Composable\n" +
                    "fun Hote() { Ecran() }\n"
                )
            session.open("file:///h2-dans.kt", source)
            val prouve = session.diagnostics("file:///h2-dans.kt")
                .filter { it.code == CodeDiagnosticKotlin.COMPOSABLE_INVOCATION }
            assertEquals(0, prouve.size, "le contexte composable tient l'appel : $prouve")
        } finally {
            session.close()
        }
    }

    @Test
    fun `composable-invocation - a lambda boundary keeps the proof silent`() {
        val session = session()
        try {
            // Le geste `setContent { Ecran() }` : le trailing lambda est
            // composable par INFÉRENCE du type attendu — jamais un fait
            // d'arbre. La preuve se tait au-delà de la frontière (D3).
            val source = (
                "import androidx.compose.runtime.Composable\n" +
                    "@Composable\n" +
                    "fun Ecran() { }\n" +
                    "fun demo() { setContent { Ecran() } }\n"
                )
            session.open("file:///h2-lambda.kt", source)
            val prouve = session.diagnostics("file:///h2-lambda.kt")
                .filter { it.code == CodeDiagnosticKotlin.COMPOSABLE_INVOCATION }
            assertEquals(0, prouve.size, "la frontière de lambda coupe la preuve : $prouve")
        } finally {
            session.close()
        }
    }

    @Test
    fun `composable-invocation - a foreign composable import stays silent`() {
        val session = session()
        try {
            // `demo.Composable` n'est PAS le runtime : l'annotation écrite
            // résout par import exact — un homonyme d'un autre paquet ne
            // prouve RIEN (D3).
            val source = (
                "import demo.Composable\n" +
                    "@Composable\n" +
                    "fun Ecran() { }\n" +
                    "fun demo() { Ecran() }\n"
                )
            session.open("file:///h2-etranger.kt", source)
            val prouve = session.diagnostics("file:///h2-etranger.kt")
                .filter { it.code == CodeDiagnosticKotlin.COMPOSABLE_INVOCATION }
            assertEquals(0, prouve.size, "l'homonyme étranger ne prouve rien : $prouve")
        } finally {
            session.close()
        }
    }

    @Test
    fun `composable-invocation - a non composable overload keeps the proof silent`() {
        val session = session()
        try {
            val source = (
                "import androidx.compose.runtime.Composable\n" +
                    "@Composable\n" +
                    "fun Ecran() { }\n" +
                    "fun Ecran(niveau: Int) { }\n" +
                    "fun demo() { Ecran() }\n"
                )
            session.open("file:///h2-surcharge.kt", source)
            val prouve = session.diagnostics("file:///h2-surcharge.kt")
                .filter { it.code == CodeDiagnosticKotlin.COMPOSABLE_INVOCATION }
            assertEquals(0, prouve.size, "une surcharge non composable rend la preuve muette : $prouve")
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Le boost de rangement — les composites montent.
    // ------------------------------------------------------------------

    @Test
    fun `ranking - in a composable context the composable candidate comes first`() {
        val session = session()
        try {
            val source = (
                "import androidx.compose.runtime.Composable\n" +
                    "@Composable\n" +
                    "fun Colonne() { }\n" +
                    "fun Colis() { }\n" +
                    "@Composable\n" +
                    "fun Hote() { val x = Col }\n"
                )
            val uri = "file:///h2-boost.kt"
            session.open(uri, source)
            val move = source.indexOf("Col ") + "Col".length
            val response = session.completionArrangee(uri, move)
            assertEquals(KindContextKotlin.NAME, response.kind, "le contexte est le régime de nom")
            val labels = response.proposals.map { it.label }
            assertTrue("Colonne" in labels && "Colis" in labels, "les deux candidates vivent : $labels")
            assertTrue(
                labels.indexOf("Colonne") < labels.indexOf("Colis"),
                "la composable Colonne DEVANT la non-composite Colis : $labels",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `ranking - outside a composable context no boost applies`() {
        val session = session()
        try {
            val source = (
                "import androidx.compose.runtime.Composable\n" +
                    "@Composable\n" +
                    "fun Colonne() { }\n" +
                    "fun Colis() { }\n" +
                    "fun demo() { val x = Col }\n"
                )
            val uri = "file:///h2-hors-boost.kt"
            session.open(uri, source)
            val move = source.indexOf("Col ") + "Col".length
            val response = session.completionArrangee(uri, move)
            assertEquals(KindContextKotlin.NAME, response.kind, "le contexte est le régime de nom")
            val labels = response.proposals.map { it.label }
            assertTrue("Colonne" in labels && "Colis" in labels, "les deux candidates vivent : $labels")
            // Hors contexte composable le peseur se TAIT (poids constant)
            // — l'ordre reste celui d'avant (ici alphabétique, à égalité
            // de correspondance : Colis DEVANT Colonne par la longueur).
            assertTrue(
                labels.indexOf("Colis") < labels.indexOf("Colonne"),
                "hors contexte le boost ne s'applique pas (Colis plus court devant) : $labels",
            )
        } finally {
            session.close()
        }
    }
}
