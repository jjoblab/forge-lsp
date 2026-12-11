// forge-lsp — preuves de la famille HÉRITAGE (chantier B3 du plan de
// parité Kotlin — docs/plan-parite-kotlin.md §5-B3) : `kt.nothingToOverride`
// (le `override` sans cible — la clôture des supertypes SEULS, socle
// `Any` compris) et `kt.overrideRequired` (l'abstract non implémenté
// d'une classe CONCRÈTE — la chaîne FERMÉE déclare, ni le corps ni
// aucun maillon n'implémente). Chaque code porte sa preuve POSITIVE
// (il naît à la bonne plage), sa preuve NÉGATIVE (il SE TAIT sur la
// forme légitime — jamais de faux positif) et ses bornes (chaîne
// ouverte, interface, abstraite, socle implicite).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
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
 * Le chantier B3 : les deux familles d'héritage sur la chaîne de
 * supertypes RÉSOLUE (le modèle du projet pour les liens écrits, la vue
 * JVM pour les liens binaires du stdlib).
 */
class ChantierB3HeritageTest {

    /** La racine temporaire de la copie du jar. */
    @TempDir
    lateinit var root: Path

    /** Le jar kotlin-stdlib du classpath de test (jar physique). */
    private fun jarStdlib(): java.io.File =
        java.io.File(
            kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Le jar android.jar AOSP du classpath de test (Maven Central, API 16). */
    private fun jarAndroid(): java.io.File =
        java.io.File(
            android.util.Log::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Session branchée sur le stdlib ET l'android.jar (guichet attendu). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val copy = Files.createTempFile(root, "b3-stdlib", ".jar").toFile()
        copy.writeBytes(jarStdlib().readBytes())
        val classpath = ClasspathKotlin(
            entries = listOf(
                EntryClasspathKotlin(KindEntryKotlin.JAR, copy.path, "b3:stdlib"),
                EntryClasspathKotlin(KindEntryKotlin.JAR, jarAndroid().path, "b3:android"),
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
    // kt.nothingToOverride — le `override` sans cible.
    // ------------------------------------------------------------------

    @Test
    fun `nothing-to-override - an override member whose supertypes lack the name is flagged`() {
        val session = session()
        try {
            val source = (
                "open class Base {\n" +
                    "    open fun demarrer() { }\n" +
                    "}\n" +
                    "class Derivee : Base() {\n" +
                    "    override fun arret() { }\n" +
                    "}\n"
                )
            session.open("file:///rien.kt", source)
            val found = codes(session, "file:///rien.kt", CodeDiagnosticKotlin.NOTHING_TO_OVERRIDE)
            assertEquals(1, found.size, "the override without a target is flagged : $found")
            assertEquals(
                "arret",
                source.substring(found.single().range.start, found.single().range.end),
            )
            assertTrue(found.single().severity == SeverityKotlin.ERROR, "severity is an ERROR")
        } finally {
            session.close()
        }
    }

    @Test
    fun `nothing-to-override - a matching supertype name stays silent`() {
        val session = session()
        try {
            val source = (
                "open class Base {\n" +
                    "    open fun demarrer() { }\n" +
                    "}\n" +
                "class Derivee : Base() {\n" +
                    "    override fun demarrer() { }\n" +
                    "}\n"
                )
            session.open("file:///cible.kt", source)
            assertTrue(
                codes(session, "file:///cible.kt", CodeDiagnosticKotlin.NOTHING_TO_OVERRIDE).isEmpty(),
                "an override that finds its target is never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `nothing-to-override - the implicit Any members count as targets`() {
        val session = session()
        try {
            // No written supertype at all : `toString` still finds Any.
            val source = (
                "class Solo {\n" +
                    "    override fun toString(): String = \"solo\"\n" +
                    "}\n"
                )
            session.open("file:///socle.kt", source)
            assertTrue(
                codes(session, "file:///socle.kt", CodeDiagnosticKotlin.NOTHING_TO_OVERRIDE).isEmpty(),
                "the implicit Any socle (toString/equals/hashCode) always provides targets",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `nothing-to-override - an unresolved supertype mutes the member`() {
        val session = session()
        try {
            // `Fantome` resolves NOWHERE (project, imports, KP8) — the
            // chain is OPEN : silence (D3).
            val source = (
                "class Derivee : Fantome() {\n" +
                    "    override fun arret() { }\n" +
                    "}\n"
                )
            session.open("file:///ouvert.kt", source)
            assertTrue(
                codes(session, "file:///ouvert.kt", CodeDiagnosticKotlin.NOTHING_TO_OVERRIDE).isEmpty(),
                "an open chain (unresolved supertype) never flags its members",
            )
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // kt.overrideRequired — l'abstract non implémenté.
    // ------------------------------------------------------------------

    @Test
    fun `override-required - a concrete class missing an abstract member is flagged on its name`() {
        val session = session()
        try {
            val source = (
                "interface Service {\n" +
                    "    fun demarrer()\n" +
                    "    val nom: String\n" +
                    "}\n" +
                    "class MonService : Service\n"
                )
            session.open("file:///manquant.kt", source)
            val found = codes(session, "file:///manquant.kt", CodeDiagnosticKotlin.OVERRIDE_REQUIRED)
            assertEquals(1, found.size, "the unimplemented abstracts are flagged : $found")
            val diagnostic = found.single()
            assertEquals("MonService", source.substring(diagnostic.range.start, diagnostic.range.end))
            assertTrue(diagnostic.message.contains("demarrer()"), "the message names the missing function")
            assertTrue(diagnostic.message.contains("nom"), "the message names the missing property")
            assertTrue(diagnostic.severity == SeverityKotlin.ERROR, "severity is an ERROR")
        } finally {
            session.close()
        }
    }

    @Test
    fun `override-required - the implementing class stays silent`() {
        val session = session()
        try {
            val source = (
                "interface Service {\n" +
                    "    fun demarrer()\n" +
                    "    val nom: String\n" +
                    "}\n" +
                    "class MonService : Service {\n" +
                    "    override fun demarrer() { }\n" +
                    "    override val nom: String = \"mon\"\n" +
                    "}\n"
                )
            session.open("file:///implemente.kt", source)
            assertTrue(
                codes(session, "file:///implemente.kt", CodeDiagnosticKotlin.OVERRIDE_REQUIRED).isEmpty(),
                "the implementing class is never flagged",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `override-required - a default body implementation satisfies the interface`() {
        val session = session()
        try {
            // The interface member has a BLOCK BODY — the chantier B3
            // fixed the model predicate that whitelisted BLOCK bodies as
            // abstract : a default implementation satisfies the contract.
            val source = (
                "interface Service {\n" +
                    "    fun demarrer() { }\n" +
                    "}\n" +
                    "class MonService : Service\n"
                )
            session.open("file:///defaut.kt", source)
            assertTrue(
                codes(session, "file:///defaut.kt", CodeDiagnosticKotlin.OVERRIDE_REQUIRED).isEmpty(),
                "a default block body satisfies the interface (model predicate fixed)",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `override-required - an intermediate implementer satisfies the grandparent`() {
        val session = session()
        try {
            // A implements, B extends A : nothing missing (the chain walk
            // sees the intermediate CONCRETE provider).
            val source = (
                "interface I {\n" +
                    "    fun f()\n" +
                    "}\n" +
                    "abstract class A : I {\n" +
                    "    override fun f() { }\n" +
                    "}\n" +
                    "class B : A()\n"
                )
            session.open("file:///intermediaire.kt", source)
            assertTrue(
                codes(session, "file:///intermediaire.kt", CodeDiagnosticKotlin.OVERRIDE_REQUIRED).isEmpty(),
                "an intermediate concrete provider satisfies the abstract member",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `override-required - an abstract class keeps the freedom, an interface too`() {
        val session = session()
        try {
            val source = (
                "interface I {\n" +
                    "    fun f()\n" +
                    "}\n" +
                "abstract class A : I\n" +
                "class C : I {\n" +
                    "    fun f() { }\n" +
                    "}\n"
                )
            session.open("file:///libres.kt", source)
            val found = codes(session, "file:///libres.kt", CodeDiagnosticKotlin.OVERRIDE_REQUIRED)
            // `C` implements `f` WITHOUT `override` — the NAME is
            // provided (the signature matching is the compiler's) : the
            // missing-abstract stays silent (name-matching conservatism).
            assertTrue(found.isEmpty(), "name-matching stays conservative : $found")
        } finally {
            session.close()
        }
    }

    @Test
    fun `override-required - a binary interface abstract member is flagged`() {
        val session = session()
        try {
            // android.os.Parcelable (interface BINAIRE du classpath, via
            // l'import exact) : describeContents()/writeToParcel(…)
            // abstraits — aucun implémenté.
            val source = (
                "import android.os.Parcelable\n" +
                    "\n" +
                    "class Mine : Parcelable\n"
                )
            session.open("file:///binaire.kt", source)
            val found = codes(session, "file:///binaire.kt", CodeDiagnosticKotlin.OVERRIDE_REQUIRED)
            assertEquals(1, found.size, "the binary interface is read by the walk : $found")
            assertTrue(found.single().message.contains("describeContents"), "the message names the binary abstract")
            assertTrue(found.single().message.contains("writeToParcel"), "the message names the second binary abstract")
        } finally {
            session.close()
        }
    }

    @Test
    fun `override-required - a broken class body mutes the family`() {
        val session = session()
        try {
            // The class body carries a parse error — its member list is
            // unworthy : silence (D3).
            val source = (
                "interface I {\n" +
                    "    fun f()\n" +
                    "}\n" +
                "class C : I {\n" +
                    "    val x = 1\n"
                )
            session.open("file:///casse.kt", source)
            assertTrue(
                codes(session, "file:///casse.kt", CodeDiagnosticKotlin.OVERRIDE_REQUIRED).isEmpty(),
                "a broken body mutes the missing-abstract family",
            )
        } finally {
            session.close()
        }
    }
}
