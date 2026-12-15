// forge-lsp — preuves du CHANTIER P du plan de parité Kotlin : le
// PARAMÈTRE ACTIF EXACT (le retour du terrain : « le popup signature
// doit savoir exactement où je suis même si l'ordre n'est pas celui
// attendu — le caret sur color, le popup pensait que j'étais dans
// modifier »). L'argument NOMMÉ qui porte le caret désigne SON paramètre
// dans la signature élue — l'index ORDINAL (la place dans la liste)
// s'y trompait dès que l'ordre d'écriture différait de l'ordre de la
// déclaration ; la PROCHAINE PLACE (le premier paramètre non servi)
// sert le caret entre deux arguments.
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
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier P — le paramètre actif suit le NOM de l'argument, sur la
 * session de bout en bout (le stdlib réel pour l'appel ouvert, les
 * appelables du projet pour l'appel parsé).
 */
class ChantierPSignatureExacteTest {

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
        val copie = Files.createTempFile(root, "p1-stdlib", ".jar").toFile()
        copie.writeBytes(jarStdlib().readBytes())
        return copie
    }

    /** Session branchée sur le stdlib (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copieStdlib().path, "p1:stdlib")),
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

    /** Le terrain du retour : la fonction À TROIS PARAMÈTRES nommés du projet. */
    private fun terrainTrois(): String =
        """
        fun afficher(texte: String, couleur: String, gras: Boolean) { }
        fun demo() {
          afficher(texte = "x", couleur = "rouge", gras = true)
        }
        """.trimIndent()

    @Test
    fun `parametre-actif---le-caret-sur-un-argument-nomme-surligne-son-parametre`() {
        val session = session()
        try {
            // Le terrain EXACT du retour : le caret DANS la valeur de
            // « couleur = "rouge" » (2e position ordinale) — la signature
            // élue porte « couleur » en index 1 : le NOM tranche, pas la
            // place.
            val source = terrainTrois()
            val uri = "file:///p1-nom.kt"
            session.open(uri, source)
            val offset = source.indexOf("\"rouge\"") + 3
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide vit dans l'appel")
            assertEquals(1, aide.parameterActive, "le caret sur « couleur » surligne le paramètre couleur (index 1)")
        } finally {
            session.close()
        }
    }

    @Test
    fun `parametre-actif---lordre-decrit-differe-de-la-declaration`() {
        val session = session()
        try {
            // L'ordre d'écriture INVERSÉ : « gras » écrit en premier (3e
            // paramètre de la signature) — le caret dans sa valeur
            // surligne « gras » (index 2), jamais la place ordinale 0.
            val source =
                """
                fun afficher(texte: String, couleur: String, gras: Boolean) { }
                fun demo() {
                  afficher(gras = true, couleur = "rou", texte = "x")
                }
                """.trimIndent()
            val uri = "file:///p1-invers.kt"
            session.open(uri, source)
            val offset = source.indexOf("true") + 2
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide vit dans l'appel")
            assertEquals(2, aide.parameterActive, "le caret sur « gras » (3e paramètre écrit en 1er) surligne gras (index 2)")
        } finally {
            session.close()
        }
    }

    @Test
    fun `parametre-actif---la-prochaine-place-apres-une-virgule`() {
        val session = session()
        try {
            // Le caret ENTRE deux arguments (juste après la virgule
            // TRAÎNANTE de « gras = true, ») : la prochaine place est le
            // premier paramètre NON SERVI — « texte » (index 0) est
            // écrit, « couleur » aussi — TOUS servis : le repli ordinal
            // (3, la place d'après) parle.
            val source =
                """
                fun afficher(texte: String, couleur: String, gras: Boolean) { }
                fun demo() {
                  afficher(texte = "x", couleur = "rouge", gras = true,)
                }
                """.trimIndent()
            val uri = "file:///p1-place.kt"
            session.open(uri, source)
            val offset = source.indexOf("true,") + 5
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide vit dans l'appel")
            // « texte », « couleur » et « gras » sont servis — la
            // première place LIBRE n'existe pas (arité épuisée) : le
            // repli ordinal (3) demeure.
            assertEquals(3, aide.parameterActive, "tous les paramètres servis — le repli ordinal (3) demeure")
        } finally {
            session.close()
        }
    }

    @Test
    fun `parametre-actif---la-prochaine-place-quand-un-parametre-manque`() {
        val session = session()
        try {
            // Le cas UTILE de la prochaine place : « gras » seul écrit, le
            // caret après SA virgule — « texte » (index 0) et « couleur »
            // (index 1) ne sont pas servis : la première place LIBRE est
            // « texte » (index 0), jamais la place ordinale (1).
            val source =
                """
                fun afficher(texte: String, couleur: String, gras: Boolean) { }
                fun demo() {
                  afficher(gras = true,)
                }
                """.trimIndent()
            val uri = "file:///p1-libre.kt"
            session.open(uri, source)
            val offset = source.indexOf("true,") + 5
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide vit dans l'appel")
            assertEquals(0, aide.parameterActive, "la première place libre après « gras = true, » est « texte » (index 0)")
        } finally {
            session.close()
        }
    }

    @Test
    fun `parametre-actif---positionnel-pur-lordinal-davant-demeure`() {
        val session = session()
        try {
            // L'appel POSITIONNEL pur : la place ordinale d'avant (fiche
            // 051) reste la règle — le premier argument écrit sert
            // l'index 1.
            val source =
                """
                fun afficher(texte: String, couleur: String, gras: Boolean) { }
                fun demo() {
                  afficher("x", "rouge", true)
                }
                """.trimIndent()
            val uri = "file:///p1-ordinal.kt"
            session.open(uri, source)
            val offset = source.indexOf("\"rouge\"") + 3
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide vit dans l'appel")
            assertEquals(1, aide.parameterActive, "l'appel positionnel pur garde l'ordinal")
        } finally {
            session.close()
        }
    }

    @Test
    fun `appel-ouvert---le-nom-du-segment-courant-tranche-aussi`() {
        val session = session()
        try {
            // L'appel OUVERT (niveau 4 — la récupération du parseur) : le
            // segment courant de « println( » porte « message = » — le
            // caret dans sa valeur surligne « message » (index 0 de la
            // surcharge porteuse), même si le nom s'écrit en 2e place.
            val source = "fun demo() { println(1 + 1, message = \"x\" }\n"
            val uri = "file:///p1-ouvert.kt"
            session.open(uri, source)
            val offset = source.indexOf("\"x\"") + 2
            val aide = session.signature(uri, offset)
            assertNotNull(aide, "l'aide vit dans l'appel ouvert")
            val candidate = aide.signatures[aide.signatureActive]
            assertEquals(
                0,
                aide.parameterActive,
                "le segment « message = … » surligne le paramètre message de la candidate élue " +
                    "(candidate : ${candidate.label})",
            )
        } finally {
            session.close()
        }
    }
}
