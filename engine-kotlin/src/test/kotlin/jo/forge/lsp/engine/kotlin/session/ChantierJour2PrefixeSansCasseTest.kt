// forge-lsp — preuve du chantier du 2026-12-12 (jour 2, le terrain
// de JoIDE : « je ne peux toujours pas voir les suggestions de méthodes
// dans les suggestions de complétion comme CodeAssist le fait quand on
// type ») : LE PRÉFIXE SANS LA CASSE. La collecte Kotlin filtrait ses
// candidats au préfixe SENSIBLE — « charg » ne pouvait jamais proposer
// `chargerDonnees` si la frappe portait une autre casse, « scaf »
// ignorait `Scaffold` : la référence (CodeAssist) filtre sans la casse
// (son matchPositions/regionMatches ignoreCase), le client Pigma
// pareil — le serveur y aligne sa police. Le GRADE de classement garde
// SA hiérarchie de casse (PREFIX exact avant PREFIX_INSENSIBLE —
// RankingKotlin y demeure).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier du jour 2 : la casse du préfixe ne retire PLUS le candidat
 * — le membre du récepteur implicite (la pile des this) se propose à la
 * minuscule, le type du projet à la frappe courte sans majuscule.
 */
class ChantierJour2PrefixeSansCasseTest {

    /** La racine temporaire (les documents vivent en mémoire). */
    @Suppress("unused")
    @TempDir
    lateinit var root: java.nio.file.Path

    /** Le jar kotlin-stdlib du classpath de test (le régime de preuve exige l'index). */
    private fun jarStdlib(): java.io.File =
        java.io.File(
            kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Une session branchée sur le stdlib (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(
                EntryClasspathKotlin(KindEntryKotlin.JAR, jarStdlib().path, "j2:stdlib"),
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

    @Test
    fun `le membre du recepteur se propose a la casse du clavier`() {
        val session = session()
        // le membre vit dans la classe ; la frappe porte une autre casse
        val source =
            "class Atelier {\n" +
                "    fun chargerDonnees() { }\n" +
                "    fun ouvrir() {\n" +
                "        charg\n" +
                "    }\n" +
                "}\n"
        val uri = "file:///j2-membre.kt"
        session.open(uri, source)
        val offset = source.indexOf("charg") + "charg".length
        val labels = session.completionArrangee(uri, offset).proposals.map { it.label }
        assertTrue(
            labels.any { it == "chargerDonnees" },
            "« charg » devait proposer `chargerDonnees` (le membre du récepteur implicite)",
        )
        session.close()
    }

    @Test
    fun `le type du projet se propose a la frappe minuscule`() {
        val session = session()
        // le type du projet vit en majuscule ; la frappe est minuscule
        val source =
            "class Scaffold\n" +
                "fun demo() {\n" +
                "    scaf\n" +
                "}\n"
        val uri = "file:///j2-type.kt"
        session.open(uri, source)
        val offset = source.indexOf("scaf") + "scaf".length
        val labels = session.completionArrangee(uri, offset).proposals.map { it.label }
        assertTrue(
            labels.any { it == "Scaffold" },
            "« scaf » devait proposer `Scaffold` (le type du projet — sans la casse)",
        )
        session.close()
    }
}
