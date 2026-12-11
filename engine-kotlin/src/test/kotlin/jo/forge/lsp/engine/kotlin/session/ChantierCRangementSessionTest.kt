// forge-lsp — preuve de SESSION des chantiers C1/C2 du plan de parité
// Kotlin (docs/plan-parite-kotlin.md) : les deux signaux de rangement
// (poids d'appelable, distance au récepteur) naissent à la COLLECTE
// (proposalsMembersDetaillees), voyagent jusqu'à la proposition et
// rangent la liste ARRANGÉE servie au protocole — le membre du récepteur
// devant l'extension du projet, l'extension devant la portée
// universelle, le membre de SA classe devant celui du parent.
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Path
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * La chaîne de bout en bout : la session (le VRAI pipeline —
 * classification, régimes, arrangement) rend la complétion membre d'un
 * récepteur DU PROJET dont l'espace mêle membres propres, membres
 * hérités, extensions du projet et implicites universels.
 */
class ChantierCRangementSessionTest {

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
                EntryClasspathKotlin(KindEntryKotlin.JAR, jarStdlib().path, "c1:stdlib"),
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

    /**
     * Le membre DU RÉCEPTEUR précède l'extension DU PROJET qui précède
     * la PORTÉE UNIVERSELLE (toString) — à nature ÉGALE (fonctions).
     */
    @Test
    fun `session---le-membre-precde-l-extension-qui-precede-l-universel`() {
        val session = session()
        try {
            val source = (
                "open class Ecran {\n" +
                    "    fun demarrer() { }\n" +
                    "}\n" +
                    "\n" +
                    "fun Ecran.eteindre() { }\n" +
                    "\n" +
                    "fun demo(e: Ecran) {\n" +
                    "    e.\n" +
                    "}\n"
                )
            val uri = "file:///c1-session.kt"
            session.open(uri, source)
            val ancre = source.indexOf("e.")
            val response = session.completionArrangee(uri, ancre + 2)
            val labels = response.proposals.map { it.label }
            assertTrue("demarrer" in labels, "le membre propre se propose : $labels")
            assertTrue("eteindre" in labels, "l'extension du projet se propose : $labels")
            val rangDemarrer = labels.indexOf("demarrer")
            val rangEteindre = labels.indexOf("eteindre")
            val rangToString = labels.indexOf("toString")
            assertTrue(
                rangEteindre > rangDemarrer,
                "l'extension DU PROJET ($rangEteindre) range APRÈS le membre ($rangDemarrer) : $labels",
            )
            if (rangToString >= 0) {
                assertTrue(
                    rangToString > rangEteindre,
                    "la portée UNIVERSELLE ($rangToString) range après l'extension ($rangEteindre) : $labels",
                )
            }
        } finally {
            session.close()
        }
    }

    /**
     * La DISTANCE AU RÉCEPTEUR : le membre déclaré par SA classe précède
     * le membre HÉRITÉ de sa superclasse — à nature et poids égaux.
     */
    @Test
    fun `session---le-membre-de-sa-classe-precde-l-herit`() {
        val session = session()
        try {
            val source = (
                "open class Base {\n" +
                    "    fun rallonge() { }\n" +
                    "}\n" +
                    "\n" +
                    "class Ecran : Base() {\n" +
                    "    fun abrege() { }\n" +
                    "}\n" +
                    "\n" +
                    "fun demo(e: Ecran) {\n" +
                    "    e.\n" +
                    "}\n"
                )
            val uri = "file:///c2-session.kt"
            session.open(uri, source)
            val ancre = source.indexOf("e.")
            val response = session.completionArrangee(uri, ancre + 2)
            val labels = response.proposals.map { it.label }
            assertEquals(
                labels.indexOf("abrege") < labels.indexOf("rallonge"),
                true,
                "le membre de SA classe (abrege) précède l'hérité (rallonge) : $labels",
            )
        } finally {
            session.close()
        }
    }
}
