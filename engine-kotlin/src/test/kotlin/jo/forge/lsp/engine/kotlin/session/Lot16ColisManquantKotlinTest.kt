package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindActionKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService

/**
 * Lot L16 — LE COLIS MANQUANT Kotlin : l'import ÉCRIT dont l'artefact
 * n'est pas au classpath devient un plan de DÉPENDANCE
 * ([KindActionKotlin.DEPENDENCY]) — SANS édition, le nom qualifié au
 * `data` (la clef « fqcn ») ; l'HÔTE l'exécute (le moteur reste
 * lecture seule, D5).
 *
 * Les trois preuves du contrat :
 *  - l'import d'un artefact ABSENT → le plan du colis, sans édits ;
 *  - l'import d'une classe DU CLASSPATH (le stdlib) → PAS de colis
 *    (l'import est valide, l'artefact est déjà là) ;
 *  - le point HORS d'une directive d'import → PAS de colis.
 */
class Lot16ColisManquantKotlinTest {

    /** La racine temporaire de la copie du jar. */
    @TempDir
    lateinit var root: Path

    /** Le jar kotlin-stdlib du classpath de test (jar physique). */
    private fun jarStdlib(): java.io.File =
        java.io.File(
            kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Session branchée sur le stdlib (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val copie = Files.createTempFile(root, "colis-stdlib", ".jar").toFile()
        copie.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copie.path, "colis:stdlib")),
            rootsSources = emptyList(),
        )
        engine.definirClasspath(classpath)
        val session = engine.createSession() as SessionLanguageKotlinDocuments
        session.definirClasspath(classpath)
        attendreCouvert(session)
        return session
    }

    /** Attend (sondage borné) que le guichet serve le snapshot publié. */
    private fun attendreCouvert(session: SessionLanguageKotlinDocuments, seconds: Long = 90) {
        val limit = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < limit) {
            if (session.indexSiPret() != null) return
            Thread.sleep(10)
        }
        throw AssertionError("la passe du moteur n'a pas publié (guichet toujours muet)")
    }

    // ---- 1. l'import d'un artefact absent → le colis -------------------- //

    @Test
    fun `l import d un artefact absent devient le colis`() {
        val session = session()
        val source =
            "import retrofit2.Response\n" +
                "\n" +
                "fun demo(): Response {\n" +
                "    TODO()\n" +
                "}\n"
        session.open("fixture://colis.kt", source)
        // le point vit DANS la directive d'import (sur le chemin qualifié)
        val move = source.indexOf("retrofit2.Response") + "retrofit2".length
        val plans = session.actions("fixture://colis.kt", move)
        val colis = plans.firstOrNull { it.kind == KindActionKotlin.DEPENDENCY }
        assertNotNull(colis, "le plan du colis vit pour l'artefact absent")
        assertEquals("retrofit2.Response", colis.data["fqcn"], "le nom qualifié écrit voyage au data")
        assertEquals(0, colis.edits.size, "le colis ne porte AUCUNE édition (le build est à l'hôte)")
        assertEquals(
            "Ajouter la dépendance qui fournit « retrofit2.Response »",
            colis.title,
            "le titre dit l'artefact manquant",
        )
        session.close()
    }

    // ---- 2. l'import d'une classe du classpath → pas de colis ----------- //

    @Test
    fun `l import d une classe du classpath ne propose pas le colis`() {
        val session = session()
        // Continuation est une CLASSE RÉELLE du stdlib (ArrayList, lui,
        // est un alias de type : le moteur ne le voit pas dans le jar —
        // le colis s'y proposerait HONNÊTEMENT, l'index n'en sait pas plus)
        val source =
            "import kotlin.coroutines.Continuation\n" +
                "\n" +
                "fun demo(c: Continuation<String>) {\n" +
                "}\n"
        session.open("fixture://colis-valide.kt", source)
        val move = source.indexOf("kotlin.coroutines.Continuation") + 5
        val plans = session.actions("fixture://colis-valide.kt", move)
        assertNull(
            plans.firstOrNull { it.kind == KindActionKotlin.DEPENDENCY },
            "pas de colis quand l'artefact est au classpath (l'import est valide)",
        )
        session.close()
    }

    // ---- 3. le point hors d'une directive → pas de colis ---------------- //

    @Test
    fun `le point hors d une directive d import ne propose pas le colis`() {
        val session = session()
        val source =
            "import retrofit2.Response\n" +
                "\n" +
                "fun demo(): Response {\n" +
                "    TODO()\n" +
                "}\n"
        session.open("fixture://colis-corps.kt", source)
        // le point vit dans le CORPS (le DERNIER « Response », celui de la
        // signature — le premier vit dans la directive d'import)
        val move = source.lastIndexOf("Response")
        val plans = session.actions("fixture://colis-corps.kt", move)
        assertNull(
            plans.firstOrNull { it.kind == KindActionKotlin.DEPENDENCY },
            "le colis ne se propose que DANS la directive d'import",
        )
        session.close()
    }
}
