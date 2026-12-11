// forge-lsp — preuve de SESSION du chantier C3 du plan de parité Kotlin
// (docs/plan-parite-kotlin.md) : la dimension EN PORTÉE naît à la COLLECTE
// du régime de nom (le FQCN déjà importé — ou au paquet par défaut — est
// en portée), voyage jusqu'à la proposition et range la liste ARRANGÉE —
// la classe déjà importée précède une classe PLUS COURTE qui exige une
// directive d'import.
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * La chaîne de bout en bout : la session (le VRAI pipeline —
 * classification, régimes, arrangement) rend la complétion de nom dont
 * l'espace mêle une classe DÉJÀ IMPORTÉE du classpath et une classe du
 * classpath PLUS COURTE qui exige un import.
 */
class ChantierC3PorteeSessionTest {

    /** La racine temporaire. */
    @TempDir
    lateinit var root: Path

    /** Le jar android.jar AOSP du classpath de test (Maven Central, API 16). */
    private fun jarAndroid(): java.io.File =
        java.io.File(
            android.util.Log::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Session branchée sur l'android.jar (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val copy = Files.createTempFile(root, "c3-android", ".jar").toFile()
        copy.writeBytes(jarAndroid().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "c3:android")),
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
     * La classe DÉJÀ IMPORTÉE (LinearLayout, 12 lettres) précède la classe
     * PLUS COURTE du classpath qui exige un import (Layout, 6 lettres) — la
     * dimension en-portée bat la longueur.
     */
    @Test
    fun `session---the-already-imported-class-precedes-the-shorter-import-requiring-one`() {
        val session = session()
        try {
            val source = (
                "import android.widget.LinearLayout\n" +
                    "\n" +
                    "fun demo() {\n" +
                    "    val cible = L\n" +
                    "}\n"
                )
            val uri = "file:///c3-session.kt"
            session.open(uri, source)
            val ancre = source.indexOf("val cible = L")
            val response = session.completionArrangee(uri, ancre + "val cible = ".length + 1)
            val labels = response.proposals.map { it.label }
            assertTrue("LinearLayout" in labels, "the imported class is proposed : $labels")
            assertTrue("Layout" in labels, "the classpath class is proposed : $labels")
            val rangImportee = labels.indexOf("LinearLayout")
            val rangExigee = labels.indexOf("Layout")
            assertTrue(
                rangImportee < rangExigee,
                "the ALREADY IMPORTED class ($rangImportee) ranks BEFORE the SHORTER " +
                    "import-requiring one ($rangExigee) : $labels",
            )
        } finally {
            session.close()
        }
    }

    /**
     * SANS l'import écrit, l'ordre retombe sur la chaîne d'avant — la
     * LONGUEUR gagne (Layout, 6 lettres, précède LinearLayout, 12) : la
     * dimension ne s'active que sur le signal réel du préambule.
     */
    @Test
    fun `session---without-the-import-the-length-wins-back`() {
        val session = session()
        try {
            val source = (
                "fun demo() {\n" +
                    "    val cible = L\n" +
                    "}\n"
                )
            val uri = "file:///c3-sans.kt"
            session.open(uri, source)
            val ancre = source.indexOf("val cible = L")
            val response = session.completionArrangee(uri, ancre + "val cible = ".length + 1)
            val labels = response.proposals.map { it.label }
            assertTrue("LinearLayout" in labels, "the classpath class is still proposed : $labels")
            assertTrue("Layout" in labels, "the classpath class is still proposed : $labels")
            val rangImportee = labels.indexOf("LinearLayout")
            val rangExigee = labels.indexOf("Layout")
            assertTrue(
                rangExigee < rangImportee,
                "WITHOUT the import, the SHORTER class ($rangExigee) wins back its length rank : $labels",
            )
        } finally {
            session.close()
        }
    }
}
