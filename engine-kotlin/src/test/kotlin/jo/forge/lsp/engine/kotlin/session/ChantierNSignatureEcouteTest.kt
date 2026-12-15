// forge-lsp — preuves du CHANTIER N du plan de parité Kotlin : la
// SIGNATURE qui écoute (docs/plan-parite-kotlin.md §5-N). Les PLAGES de
// paramètres voyagent avec chaque candidate (la forme `[start, end]` du
// protocole — le client surligne le paramètre ACTIF sans re-découper la
// ligne) ; la signature ACTIVE écoute les ARGUMENTS NOMMÉS écrits (les
// surcharges qui ne portent pas les noms s'écartent, le littéral de
// chaîne tranche les types, la plus complète l'emporte — la facture
// Compose de la référence) ; l'APPEL OUVERT de récupération ne compte
// plus les virgules des chaînes ni des appels imbriqués.
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier N — les plages de paramètres, la signature active nommée
 * et l'appel ouvert robuste, sur la session de bout en bout (le stdlib
 * réel : `println` porte DEUX surcharges, `println()` et
 * `println(message: Any?)`).
 */
class ChantierNSignatureEcouteTest {

    /** La racine temporaire de la copie du jar. */
    @TempDir
    lateinit var root: Path

    /** Le jar kotlin-stdlib du classpath de test (jar physique). */
    private fun jarStdlib(): java.io.File =
        java.io.File(
            kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Une copie isolée du jar (le classpath de test reste intact). */
    private fun copieStdlib(): java.io.File {
        val copie = Files.createTempFile(root, "n1-stdlib", ".jar").toFile()
        copie.writeBytes(jarStdlib().readBytes())
        return copie
    }

    /** Session branchée sur le stdlib (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copieStdlib().path, "n1:stdlib")),
            rootsSources = emptyList(),
        )
        engine.definirClasspath(classpath)
        val session = engine.createSession() as SessionLanguageKotlinDocuments
        session.definirClasspath(classpath)
        attendreCouvert(session)
        return session
    }

    /** Attend (sondage borné) que le guichet serve le snapshot publié. */
    private fun attendreCouvert(session: SessionLanguageKotlinDocuments, seconds: Long = 120) {
        val limit = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < limit) {
            if (session.indexSiPret() != null) return
            Thread.sleep(10)
        }
        throw AssertionError("la passe du moteur n'a pas publié (guichet toujours muet)")
    }

    @Test
    fun `plages-parametres---chaque-parametre-porte-ses-decalages`() {
        val session = session()
        try {
            // `println(` : la candidate `println(message: Any?)` porte la
            // PLAGE de son paramètre DANS l'étiquette — le client y lit
            // l'étiquette LSP `[start, end]` sans re-découper la ligne.
            val source = "fun demo() { println( }\n"
            val uri = "file:///n1-plages.kt"
            session.open(uri, source)
            val offset = source.indexOf("ln( ") + 3
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide devait vivre à l'ouvrante ouverte")
            val candidate = aide.signatures[aide.signatureActive]
            assertTrue(
                candidate.parameters.isNotEmpty(),
                "la candidate active porte des paramètres",
            )
            assertEquals(
                candidate.parameters.size,
                candidate.parameterSpans.size,
                "chaque paramètre porte sa plage",
            )
            for ((index, span) in candidate.parameterSpans.withIndex()) {
                assertEquals(
                    candidate.parameters[index],
                    candidate.label.substring(span.first, span.second),
                    "la plage $index découpe EXACTEMENT son paramètre",
                )
            }
        } finally {
            session.close()
        }
    }

    @Test
    fun `signature-active-nommee---le-nom-ecrit-ecarte-les-autres-surcharges`() {
        val session = session()
        try {
            // `println(message = …` : la surcharge SANS paramètre ne porte
            // pas le nom écrit — la candidate ACTIVE est celle qui le
            // porte (l'arité seule aurait pu désigner l'autre).
            val source = "fun demo() { println(message = \"x\" }\n"
            val uri = "file:///n1-nommee.kt"
            session.open(uri, source)
            val offset = source.indexOf("= ") + 2
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide devait vivre dans l'appel nommé")
            val candidate = aide.signatures[aide.signatureActive]
            assertTrue(
                candidate.parameters.isNotEmpty(),
                "la candidate active porte le nom écrit : ${candidate.label}",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `appel-ouvert---la-virgule-d-une-chaine-ne-compte-pas`() {
        val session = session()
        try {
            // `println("a, b", …` : la virgule DANS le littéral ne
            // décale pas la place — le paramètre actif demeure le
            // PREMIER (l'argument en cours de frappe le remplit).
            val source = "fun demo() { println(\"a, b\" }\n"
            val uri = "file:///n1-chaine.kt"
            session.open(uri, source)
            val offset = source.indexOf("b\" ") + 2
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide devait vivre dans l'appel ouvert")
            assertEquals(0, aide.parameterActive, "la virgule du littéral ne compte pas")
        } finally {
            session.close()
        }
    }

    @Test
    fun `appel-ouvert---l-appel-niche-gagne`() {
        val session = session()
        try {
            // `println(maxOf(1, …` : le caret vit dans l'appel NICHÉ —
            // c'est LUI que la signature sert (le miroir de la chaîne
            // des ancêtres : le plus profond gagne, jamais l'externe).
            val source = "fun demo() { println(maxOf(1, }\n"
            val uri = "file:///n1-niche.kt"
            session.open(uri, source)
            val offset = source.indexOf("1, ") + 3
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide devait vivre dans l'appel niché")
            assertTrue(
                aide.signatures[aide.signatureActive].label.startsWith("maxOf"),
                "l'appel NICHÉ gagne : ${aide.signatures[aide.signatureActive].label}",
            )
        } finally {
            session.close()
        }
    }
}
