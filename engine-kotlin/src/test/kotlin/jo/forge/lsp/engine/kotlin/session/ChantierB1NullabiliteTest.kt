// forge-lsp — preuves de la famille NULLABILITÉ REDONDANTE (chantier B1
// du plan de parité Kotlin — docs/plan-parite-kotlin.md) : les trois
// MIROIRS de `kt.unsafeNullable` — `kt.redundantNotNull` (un `!!` sur un
// type écrit non nullable CONNU), `kt.redundantSafeCall` (un `?.` pareil)
// et `kt.uselessElvis` (un `?:` dont la gauche est pareillement non
// nullable). Chaque code porte sa preuve POSITIVE (il naît à la bonne
// plage) et sa preuve NÉGATIVE (il SE TAIT sur la forme légitime — la
// discipline « jamais de faux positif » du dépôt).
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
 * Le chantier B1 : la nullabilité ÉCRITE se lit déjà pour
 * `kt.unsafeNullable` — ses trois miroirs s'y prouvent À L'ENVERS (le
 * type écrit NON NULLABLE d'une classe CONNUE rend l'assertion, l'appel
 * sûr et l'elvis REDONDANTS). Les bornes conservatrices : un récepteur
 * non nominal, un type non écrit, un type INCONNU du modèle (un
 * paramètre de type `T` peut s'instancier nullable) restent MUETS.
 */
class ChantierB1NullabiliteTest {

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
    // kt.redundantNotNull — le `!!` qui ne peut jamais échouer.
    // ------------------------------------------------------------------

    @Test
    fun `assertion---le-double-exclamation-sur-un-non-nullable-connu-se-signe`() {
        val session = session()
        try {
            val source = (
                "fun demo(nom: String): Int {\n" +
                    "    return nom!!.length\n" +
                    "}\n"
                )
            session.open("file:///assertion.kt", source)
            val prouve = codes(session, "file:///assertion.kt", CodeDiagnosticKotlin.ASSERTION_NON_ON_REDONDANTE)
            assertEquals(1, prouve.size, "l'assertion redondante se signe : $prouve")
            val diagnostic = prouve.single()
            // La plage vise l'OPÉRATION « !! » seule (le correctif la retire).
            assertEquals("!!", source.substring(diagnostic.range.start, diagnostic.range.end))
            assertTrue(diagnostic.severity == SeverityKotlin.WARNING, "la sévérité est un AVERTISSEMENT")
        } finally {
            session.close()
        }
    }

    @Test
    fun `assertion---le-nullable-legitime-reste-muet`() {
        val session = session()
        try {
            val source = (
                "fun demo(adresse: String?): Int {\n" +
                    "    return adresse!!.length\n" +
                    "}\n"
                )
            session.open("file:///assertion-ok.kt", source)
            val prouve = codes(session, "file:///assertion-ok.kt", CodeDiagnosticKotlin.ASSERTION_NON_ON_REDONDANTE)
            assertTrue(prouve.isEmpty(), "un récepteur NULLABLE peut avoir besoin du « !! » : $prouve")
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // kt.redundantSafeCall — le `?.` qui ne peut jamais prendre sa
    // branche nulle.
    // ------------------------------------------------------------------

    @Test
    fun `appel-sur---le-point-interrogation-sur-un-non-nullable-connu-se-signe`() {
        val session = session()
        try {
            val source = (
                "fun demo(nom: String): Int? {\n" +
                    "    return nom?.length\n" +
                    "}\n"
                )
            session.open("file:///appel-sur.kt", source)
            val prouve = codes(session, "file:///appel-sur.kt", CodeDiagnosticKotlin.APPEL_SUR_REDONDANT)
            assertEquals(1, prouve.size, "l'appel sûr redondant se signe : $prouve")
            val diagnostic = prouve.single()
            // La plage vise le JETON « ?. » seul.
            assertEquals("?.", source.substring(diagnostic.range.start, diagnostic.range.end))
            assertTrue(diagnostic.severity == SeverityKotlin.WARNING, "la sévérité est un AVERTISSEMENT")
        } finally {
            session.close()
        }
    }

    @Test
    fun `appel-sur---le-nullable-legitime-reste-muet`() {
        val session = session()
        try {
            val source = (
                "fun demo(adresse: String?): Int? {\n" +
                    "    return adresse?.length\n" +
                    "}\n"
                )
            session.open("file:///appel-sur-ok.kt", source)
            val prouve = codes(session, "file:///appel-sur-ok.kt", CodeDiagnosticKotlin.APPEL_SUR_REDONDANT)
            assertTrue(prouve.isEmpty(), "un récepteur NULLABLE exige l'appel sûr : $prouve")
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // kt.uselessElvis — le `?:` dont la droite ne sert jamais.
    // ------------------------------------------------------------------

    @Test
    fun `elvis---la-valeur-par-defaut-sur-un-non-nullable-connu-se-signe`() {
        val session = session()
        try {
            val source = (
                "fun demo(nom: String): String {\n" +
                    "    return nom ?: \"anonyme\"\n" +
                    "}\n"
                )
            session.open("file:///elvis.kt", source)
            val prouve = codes(session, "file:///elvis.kt", CodeDiagnosticKotlin.ELVIS_INUTILE)
            assertEquals(1, prouve.size, "l'elvis inutile se signe : $prouve")
            val diagnostic = prouve.single()
            // La plage vise l'OPÉRATION « ?: » seule.
            assertEquals("?:", source.substring(diagnostic.range.start, diagnostic.range.end))
            assertTrue(diagnostic.severity == SeverityKotlin.WARNING, "la sévérité est un AVERTISSEMENT")
        } finally {
            session.close()
        }
    }

    @Test
    fun `elvis---le-nullable-legitime-reste-muet`() {
        val session = session()
        try {
            val source = (
                "fun demo(adresse: String?): String {\n" +
                    "    return adresse ?: \"inconnue\"\n" +
                    "}\n"
                )
            session.open("file:///elvis-ok.kt", source)
            val prouve = codes(session, "file:///elvis-ok.kt", CodeDiagnosticKotlin.ELVIS_INUTILE)
            assertTrue(prouve.isEmpty(), "un récepteur NULLABLE a besoin de son elvis : $prouve")
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Les bornes conservatrices (D3 : preuve ou silence).
    // ------------------------------------------------------------------

    @Test
    fun `bornes---type-inconnu-et-recepteur-non-nominal-restent-muets`() {
        val session = session()
        try {
            // Le type écrit `T` est un PARAMÈTRE DE TYPE : il peut
            // s'instancier nullable à l'appel — aucun des trois codes ne
            // se prononce (le type est inconnu du modèle).
            val source = (
                "fun <T> generique(valeur: T): Int {\n" +
                    "    val a = valeur!!\n" +
                    "    val b = valeur?.hashCode()\n" +
                    "    val c = valeur ?: 0\n" +
                    "    return 0\n" +
                    "}\n"
                )
            session.open("file:///bornes.kt", source)
            val diags = session.diagnostics("file:///bornes.kt")
            assertTrue(
                diags.none {
                    it.code == CodeDiagnosticKotlin.ASSERTION_NON_ON_REDONDANTE ||
                        it.code == CodeDiagnosticKotlin.APPEL_SUR_REDONDANT ||
                        it.code == CodeDiagnosticKotlin.ELVIS_INUTILE
                },
                "un paramètre de type reste muet (jamais de faux positif) : $diags",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `bornes---le-type-du-projet-se-preuve-aussi`() {
        val session = session()
        try {
            // Le type écrit est UNE CLASSE DU PROJET (pas le catalogue
            // KP8) : la preuve tient pareil — `Boite` est non nullable.
            val source = (
                "class Boite(val contenu: Int)\n" +
                    "\n" +
                    "fun demo(b: Boite): Int {\n" +
                    "    return b!!.contenu\n" +
                    "}\n"
                )
            session.open("file:///projet.kt", source)
            val prouve = codes(session, "file:///projet.kt", CodeDiagnosticKotlin.ASSERTION_NON_ON_REDONDANTE)
            assertEquals(1, prouve.size, "le type DU PROJET porte la preuve : $prouve")
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Les CORRECTIFS TEXTE qui vont avec (miroirs exacts des preuves).
    // ------------------------------------------------------------------

    @Test
    fun `correctifs---les-trois-retraits-se-proposent-avec-leur-plages`() {
        val session = session()
        try {
            val source = (
                "fun demo(nom: String): Int {\n" +
                    "    val a = nom!!.length\n" +
                    "    val b = nom?.length\n" +
                    "    val c = nom ?: \"anonyme\"\n" +
                    "    return a + b + c.length\n" +
                    "}\n"
                )
            val uri = "file:///correctifs.kt"
            session.open(uri, source)
            val quickfixes = session.quickfixesText(uri)

            // Le retrait du `!!` : l'OPÉRATION seule, remplacée par rien.
            val assertion = quickfixes.first { it.title.startsWith("Retirer l'assertion") }
            assertEquals(
                "!!",
                source.substring(assertion.range.start, assertion.range.end),
                "la plage vise l'opération « !! »",
            )
            assertEquals("", assertion.text, "le remplacement est VIDE")

            // Le `?.` devient un POINT : la plage vise le jeton.
            val appelSur = quickfixes.first { it.title.startsWith("Remplacer l'appel sûr") }
            assertEquals(
                "?.",
                source.substring(appelSur.range.start, appelSur.range.end),
                "la plage vise le jeton « ?. »",
            )
            assertEquals(".", appelSur.text, "le remplacement est un point")

            // L'elvis : l'opération ET la droite se retirent (le binaire
            // reste la gauche seule).
            val elvis = quickfixes.first { it.title.startsWith("Retirer l'elvis") }
            assertEquals(
                "?: \"anonyme\"",
                source.substring(elvis.range.start, elvis.range.end),
                "la plage vise l'opération ET la valeur de droite",
            )
            assertEquals("", elvis.text, "le remplacement est VIDE")
        } finally {
            session.close()
        }
    }
}
