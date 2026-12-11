// forge-lsp — preuves du chantier H6 du plan de parité Kotlin
// (docs/plan-parite-kotlin.md §5-H6) : LE PRÉFIXE POUSSÉ DANS LA
// REQUÊTE D'INDEX. La requête d'extensions filtre les DEUX dimensions
// (récepteur ET préfixe — `ext:<receveur> <préfixe>`, miroir de
// namesTopPerPrefix) au lieu de rendre tout le récepteur puis de
// filtrer le préfixe en mémoire après lecture : recherche binaire dans
// la liste du récepteur TRIÉE PAR NOM, marche bornée par la rupture de
// préfixe ET la garde anti-déluge ; les surcharges homonymes vivent
// ADJACENTES et sortent ENTIÈRES. Le régime INFIX (chantier H3) y
// raccorde sa collecte — le préfixe frappé voyage jusqu'au disque
// logique de l'index.
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindContextKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier H6 : la requête préfixe-poussée de l'index — la preuve
 * D'ÉQUIVALENCE (la requête ≡ le filtrage après lecture), la preuve de
 * LIMITE (la marche s'arrête au compte), la preuve des SURCHARGES
 * (adjacentes, entières) et la preuve de SESSION (le régime INFIX
 * raccorde sa collecte à la requête poussée).
 */
class ChantierH6RequetePrefixeTest {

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
        val copy = Files.createTempFile(root, "h6-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "h6:stdlib")),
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
    // La requête d'index — les deux dimensions filtrées à la requête.
    // ------------------------------------------------------------------

    @Test
    fun `query - both dimensions are pushed at the query itself`() {
        val session = session()
        try {
            val index = session.indexSiPret()!!.view
            for (receiver in listOf("kotlin.String", "kotlin.Int", "kotlin.Any")) {
                val all = index.extensionsOn(receiver)
                assertTrue(all.isNotEmpty(), "le stdlib offre des extensions de $receiver")
                for (prefix in listOf("", "t", "to", "u", "xyz-rien")) {
                    assertEquals(
                        all.filter { it.name.startsWith(prefix) }.take(50),
                        index.extensionsPerPrefix(receiver, prefix, 50),
                        "la requête poussée ≡ le filtrage après lecture ($receiver / \"$prefix\")",
                    )
                }
            }
        } finally {
            session.close()
        }
    }

    @Test
    fun `query - the walk stops at the limit`() {
        val session = session()
        try {
            val index = session.indexSiPret()!!.view
            val all = index.extensionsOn("kotlin.String")
            assertTrue(all.size > 3, "String porte plus de trois extensions (${all.size})")
            val three = index.extensionsPerPrefix("kotlin.String", "", 3)
            assertEquals(3, three.size, "la garde anti-déluge arrête la marche au compte")
            assertEquals(all.take(3), three, "les trois PREMIERS en ordre trié par nom")
            assertTrue(
                three.zipWithNext().all { (a, b) -> a.name <= b.name },
                "la liste rendue vit triée par nom : ${three.map { it.name }}",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `query - the overloads come out adjacent and complete`() {
        val session = session()
        try {
            val index = session.indexSiPret()!!.view
            // `toCharArray` porte TROIS surcharges sur kotlin.String
            // (sans argument, début/fin, indices) — les homonymes vivent
            // ADJACENTS dans la liste triée par nom.
            val surcharges = index.extensionsOn("kotlin.String").filter { it.name == "toCharArray" }
            assertTrue(surcharges.size >= 2, "String porte des surcharges de toCharArray (${surcharges.size})")
            val rendues = index.extensionsPerPrefix("kotlin.String", "toCharArray", 50)
            assertEquals(surcharges, rendues, "les surcharges homonymes sortent ENTIÈRES (adjacentes)")
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // La session — le régime INFIX raccorde sa collecte à la requête.
    // ------------------------------------------------------------------

    @Test
    fun `session - the infix regime rides the pushed query`() {
        val session = session()
        try {
            // Le préfixe frappé voyage jusqu'à la requête : `downTo`
            // proposé, `until` absent — la dimension préfixe est filtrée
            // À LA REQUÊTE, le régime ne filtre plus après lecture.
            val source = "val a = 1 d"
            session.open("file:///h6-regime.kt", source)
            val point = source.indexOf("1 d") + "1 d".length
            val response = session.completionArrangee("file:///h6-regime.kt", point)
            assertEquals(KindContextKotlin.INFIX, response.kind, "le genre du contexte attendu")
            val labels = response.proposals.map { it.label }
            assertTrue("downTo" in labels, "l'extension infixée downTo se propose : $labels")
            assertTrue("until" !in labels, "le préfixe d est poussé à la requête : $labels")
        } finally {
            session.close()
        }
    }
}
