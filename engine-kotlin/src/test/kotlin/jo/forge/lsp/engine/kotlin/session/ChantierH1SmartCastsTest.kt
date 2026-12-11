// forge-lsp — preuves du chantier H1 du plan de parité Kotlin
// (docs/plan-parite-kotlin.md §5-H1) : les SMART CASTS POSITIONNELS arment
// les diagnostics NULL-FAMILY. La complétion membre est nourrie par la
// même machinerie depuis la fiche 046 (le cast prime le type écrit dans
// `typeOfLexpression`) — le chantier H1 referme la boucle CÔTÉ DIAGNOSTICS :
// `typeEcritNonNullConnu` consulte `raffinementAuPoint`, les trois miroirs
// B1 (`kt.redundantNotNull`, `kt.redundantSafeCall`, `kt.uselessElvis`)
// naissent aussi sur une référence dont la non-nullité est PROUVÉE AU
// POINT (garde `!= null`, garde à sortie précoce `== null`, cast `is T`,
// elvis terminal — vague V-A). Preuves négatives : hors de la garde le
// miroir se tait (D3), et le générique nullable sans raffinement reste
// muet (le marqueur `?` de FIN couvre `List<String>?` — l'ancienne garde
// de la base seule le manquait).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Path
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
 * Le chantier H1 : les miroirs de nullabilité lisent le raffinement
 * positionnel. Chaque preuve positive naît à la bonne plage ; chaque
 * preuve négative protège le silence (jamais de faux positif — la
 * discipline D3 du dépôt).
 */
class ChantierH1SmartCastsTest {

    @TempDir
    lateinit var root: Path

    /** Le jar kotlin-stdlib du classpath de test (les extensions y vivent). */
    private fun jarStdlib(): java.io.File =
        java.io.File(
            kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Session branchée sur le stdlib (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(
                EntryClasspathKotlin(KindEntryKotlin.JAR, jarStdlib().path, "vb:stdlib"),
            ),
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
    // Les preuves positives — la garde arme les trois miroirs.
    // ------------------------------------------------------------------

    @Test
    fun `redundant-not-null---inside-a-null-guard,-the-mirror-fires`() {
        val session = session()
        try {
            val source = (
                "fun demo(entree: String?): Int {\n" +
                    "    if (entree == null) return 0\n" +
                    "    return entree!!.length\n" +
                    "}\n"
                )
            session.open("file:///h1-garde.kt", source)
            val prouve = codes(session, "file:///h1-garde.kt", CodeDiagnosticKotlin.ASSERTION_NON_ON_REDONDANTE)
            assertEquals(1, prouve.size, "l'assertion redondante se signe dans la garde : $prouve")
            val diagnostic = prouve.single()
            assertEquals("!!", source.substring(diagnostic.range.start, diagnostic.range.end))
            assertTrue(diagnostic.severity == SeverityKotlin.WARNING, "la sévérité est un AVERTISSEMENT")
        } finally {
            session.close()
        }
    }

    @Test
    fun `redundant-not-null---inside-an-is-cast-branch,-the-cast-type-is-reported`() {
        val session = session()
        try {
            val source = (
                "fun demo(sujet: Any?): Int {\n" +
                    "    if (sujet is String) {\n" +
                    "        return sujet!!.length\n" +
                    "    }\n" +
                    "    return 0\n" +
                    "}\n"
                )
            session.open("file:///h1-cast.kt", source)
            val prouve = codes(session, "file:///h1-cast.kt", CodeDiagnosticKotlin.ASSERTION_NON_ON_REDONDANTE)
            assertEquals(1, prouve.size, "l'assertion redondante se signe dans la branche du cast : $prouve")
            val diagnostic = prouve.single()
            // Le type PROUVÉ rendu au message est celui du CAST.
            assertTrue(
                diagnostic.message.contains("String"),
                "le message porte le type prouvé du cast : ${diagnostic.message}",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `redundant-safe-call---inside-a-null-guard,-the-mirror-fires`() {
        val session = session()
        try {
            val source = (
                "fun demo(entree: String?): Int {\n" +
                    "    if (entree != null) {\n" +
                    "        return entree?.length ?: 0\n" +
                    "    }\n" +
                    "    return 0\n" +
                    "}\n"
                )
            session.open("file:///h1-sure.kt", source)
            val prouve = codes(session, "file:///h1-sure.kt", CodeDiagnosticKotlin.APPEL_SUR_REDONDANT)
            assertEquals(1, prouve.size, "l'appel sûr redondant se signe dans la garde : $prouve")
            val diagnostic = prouve.single()
            assertEquals("?.", source.substring(diagnostic.range.start, diagnostic.range.end))
        } finally {
            session.close()
        }
    }

    @Test
    fun `useless-elvis---inside-a-null-guard,-the-mirror-fires`() {
        val session = session()
        try {
            val source = (
                "fun demo(entree: String?): String {\n" +
                    "    if (entree != null) {\n" +
                    "        return entree ?: \"(vide)\"\n" +
                    "    }\n" +
                    "    return \"(vide)\"\n" +
                    "}\n"
                )
            session.open("file:///h1-elvis.kt", source)
            val prouve = codes(session, "file:///h1-elvis.kt", CodeDiagnosticKotlin.ELVIS_INUTILE)
            assertEquals(1, prouve.size, "l'elvis inutile se signe dans la garde : $prouve")
            val diagnostic = prouve.single()
            assertEquals("?:", source.substring(diagnostic.range.start, diagnostic.range.end))
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Les preuves négatives — le silence reste la règle sans preuve.
    // ------------------------------------------------------------------

    @Test
    fun `redundant-not-null---outside-the-guard,-the-mirror-stays-silent`() {
        val session = session()
        try {
            val source = (
                "fun demo(entree: String?): Int {\n" +
                    "    if (entree != null) {\n" +
                    "        return entree.length\n" +
                    "    }\n" +
                    "    return entree!!.length\n" +
                    "}\n"
                )
            session.open("file:///h1-hors.kt", source)
            val prouve = codes(session, "file:///h1-hors.kt", CodeDiagnosticKotlin.ASSERTION_NON_ON_REDONDANTE)
            assertEquals(0, prouve.size, "hors de la garde le nullable reste légitime : $prouve")
        } finally {
            session.close()
        }
    }

    @Test
    fun `redundant-not-null---a-nullable-generic-without-refinement-stays-silent`() {
        val session = session()
        try {
            val source = (
                "fun demo(): Int {\n" +
                    "    val liste: List<String>? = null\n" +
                    "    return liste!!.size\n" +
                    "}\n"
                )
            session.open("file:///h1-generique.kt", source)
            val prouve = codes(session, "file:///h1-generique.kt", CodeDiagnosticKotlin.ASSERTION_NON_ON_REDONDANTE)
            assertEquals(0, prouve.size, "un générique nullable sans garde reste légitime : $prouve")
        } finally {
            session.close()
        }
    }
}
