// forge-lsp — preuves du chantier H7 du plan de parité Kotlin
// (docs/plan-parite-kotlin.md §5-H7) : l'import de TYPE IMBRIQUÉ par nom
// simple dans le quickfix. La consultation `fqcnNestedPerNameSimple`
// matche les entrées `conteneur$Nom.class` par leur FEUILLE et rend la
// forme d'import Kotlin À POINTS (`demo.Peinture.Capitaine`) ; les
// gardes des synthétiques tiennent (le compagnon, les classes locales
// au conteneur minuscule, les lambda numérotées ne s'importent JAMAIS).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindActionKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier H7 : les candidats IMBRIQUÉS du quickfix d'import, sur la
 * session de bout en bout (le VRAI pipeline — résolution, candidats,
 * plans déclaratifs).
 */
class ChantierH7ImportImbriqueTest {

    /** La racine temporaire des jars de fixture. */
    @TempDir
    lateinit var root: Path

    /** Le jar kotlin-stdlib du classpath de test. */
    private fun jarStdlib(): java.io.File =
        java.io.File(
            kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /**
     * Le jar de fixture du classpath démo : le CONTENEUR `demo.Peinture`,
     * son IMBRIQUÉE `demo.Peinture$Capitaine` (la cible H7), un PREMIER
     * NIVEAU `demo.Capitaine` (l'ordre premier-niveau-devant), le
     * COMPAGNON `demo.Navire$Companion` et la LOCALE AU CONTENEUR
     * MINUSCULE `demo.Combat$tactique$Escadre` (les gardes des
     * synthétiques).
     */
    private fun jarDemo(): java.io.File =
        ToolsJarFixture.Batisseur()
            .classe("demo.Peinture", "java.lang.Object")
            .classe("demo.Peinture\$Capitaine", "java.lang.Object")
            .classe("demo.Capitaine", "java.lang.Object")
            .classe("demo.Navire\$Companion", "java.lang.Object")
            .classe("demo.Combat\$tactique\$Escadre", "java.lang.Object")
            .write(root, "h7-imbrique.jar")

    /** Session branchée sur les jars donnés (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(jarDemo(), jarStdlib()).mapIndexed { i, jar ->
                EntryClasspathKotlin(KindEntryKotlin.JAR, jar.path, "h7:$i")
            },
            rootsSources = emptyList(),
        )
        engine.definirClasspath(classpath)
        val session = engine.createSession() as SessionLanguageKotlinDocuments
        session.definirClasspath(classpath)
        val limit = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < limit) {
            if (session.indexSiPret() != null) return session
            Thread.sleep(10)
        }
        throw AssertionError("la passe du moteur n'a pas publié (guichet toujours muet)")
    }

    /** Les plans d'import au point d'ancre (les autres familles écartées). */
    private fun plansImport(
        session: SessionLanguageKotlinDocuments,
        source: String,
        anchor: String,
    ): List<jo.forge.lsp.engine.kotlin.api.PlanActionKotlin> {
        val uri = "file:///h7.kt"
        session.open(uri, source)
        val move = source.indexOf(anchor)
        return session.actions(uri, move).filter { it.title.startsWith("Importer ") }
    }

    @Test
    fun `nested-import - a bare nested type name proposes its dotted import`() {
        val session = session()
        try {
            val source = "fun demo() { val c = Capitaine() }\n"
            val plans = plansImport(session, source, "Capitaine")
            // La forme d'import KOTLIN À POINTS : le `$` JVM devient `.`
            // — pas `demo.Peinture$Capitaine` qui n'est pas du Kotlin.
            assertTrue(
                plans.any { it.title == "Importer demo.Peinture.Capitaine" },
                "l'imbriquée se propose en forme à points : ${plans.map { it.title }}",
            )
            val plan = plans.single { it.title == "Importer demo.Peinture.Capitaine" }
            assertEquals(KindActionKotlin.FAST, plan.kind)
            val edit = plan.edits.single().edits.single()
            assertEquals(
                "demo.Peinture.Capitaine",
                edit.text.trim(),
                "l'édition porte la directive à points (l'ancrage ajoute les blancs)",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `nested-import - the top level candidate precedes the nested one`() {
        val session = session()
        try {
            val source = "fun demo() { val c = Capitaine() }\n"
            val plans = plansImport(session, source, "Capitaine")
            val titles = plans.map { it.title }
            // Les DEUX espaces ordonnés : le PREMIER NIVEAU devant,
            // l'imbriquée derrière (l'hôte arbitre par pertinence).
            assertTrue(
                titles.containsAll(
                    listOf("Importer demo.Capitaine", "Importer demo.Peinture.Capitaine"),
                ),
                "le premier niveau et l'imbriquée se proposent : $titles",
            )
            assertTrue(
                titles.indexOf("Importer demo.Capitaine") < titles.indexOf("Importer demo.Peinture.Capitaine"),
                "le premier niveau DEVANT l'imbriquée : $titles",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `nested-import - the companion never proposes its import`() {
        val session = session()
        try {
            val source = "fun demo() { val c = Companion() }\n"
            val plans = plansImport(session, source, "Companion")
            assertTrue(
                plans.none { it.title.contains("Navire") },
                "le compagnon ne s'importe pas (ses membres vivent par le conteneur) : ${plans.map { it.title }}",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `nested-import - a class local to a function never proposes its import`() {
        val session = session()
        try {
            // La classe LOCALE vit sous un conteneur MINUSCULE (une
            // fonction) — son import est absurde, la garde du segment
            // porteur l'écarte.
            val source = "fun demo() { val e = Escadre() }\n"
            val plans = plansImport(session, source, "Escadre")
            assertTrue(
                plans.none { it.title.contains("Combat") },
                "la classe locale au conteneur minuscule ne s'importe pas : ${plans.map { it.title }}",
            )
        } finally {
            session.close()
        }
    }
}
