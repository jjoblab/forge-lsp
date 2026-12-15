// forge-lsp — preuves du CHANTIER M du plan de parité Kotlin : les
// ARGUMENTS NOMMÉS du CLASSPATH (docs/plan-parite-kotlin.md §5-M). Le
// terrain de l'éditeur de référence : « Text(text = "Title", mo… » y
// propose « modifier = » en PREMIER — les surcharges de BIBLIOTHÈQUE
// (l'index réel, décodé de `@Metadata`) portent leurs paramètres nommés
// comme celles du projet ; le FQCN D'IMPORT voyage avec les appelables
// du régime de nom (l'acceptation insère la directive — le
// comportement « choisir Text ajoute l'import » de l'IDE).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.api.NatureProposalKotlin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier M — les arguments nommés du classpath et l'auto-import
 * des appelables, sur la session de bout en bout (le VRAI pipeline —
 * index réel du stdlib, contexte contextuel, arrangement).
 */
class ChantierMArgumentsNommesClasspathTest {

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
        val copie = Files.createTempFile(root, "m1-stdlib", ".jar").toFile()
        copie.writeBytes(jarStdlib().readBytes())
        return copie
    }

    /** Session branchée sur le stdlib (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, copieStdlib().path, "m1:stdlib")),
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
    fun `arguments-nommes-du-classpath---println-offre-message-egal`() {
        val session = session()
        try {
            // `println(me…` : la surcharge `println(message: Any?)` du
            // stdlib (kotlin.io, visible par défaut) porte son paramètre
            // nommé — l'index réel parle, pas seulement le projet.
            val source = "fun demo() { println(me }\n"
            val uri = "file:///m1-classpath.kt"
            session.open(uri, source)
            val offset = source.indexOf("me }") + 2
            val propositions = session.completion(uri, offset)
            val message = propositions.firstOrNull { it.label == "message =" }
            assertTrue(message != null, "`message =` devait s'offrir : ${propositions.take(8).map { it.label }}")
            assertEquals(NatureProposalKotlin.PARAMETER, message.nature, "la nature est paramètre")
            assertEquals("message = ", message.textInsertion, "l'insertion porte le séparateur")
            assertTrue(
                message.detail != null,
                "le détail porte le TYPE du paramètre (la facture de la référence)",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `arguments-nommes-du-classpath---parametre-deja-fourni-exclu`() {
        val session = session()
        try {
            // `println(message = "x", …` : le seul paramètre nommé de la
            // surcharge est DÉJÀ fourni — aucune proposition nommée ne
            // revient (le régime de nom reprend honnêtement).
            val source = "fun demo() { println(message = \"x\", }\n"
            val uri = "file:///m1-exclus.kt"
            session.open(uri, source)
            val offset = source.indexOf("\", ") + 3
            val labels = session.completion(uri, offset).map { it.label }
            assertFalse("message =" in labels, "`message =` déjà fourni ne devait pas revenir")
        } finally {
            session.close()
        }
    }

    @Test
    fun `auto-import-du-callable---fqcn-voyage-avec-la-proposition`() {
        val session = session()
        try {
            // `exitPro…` dans un corps : l'appelable `exitProcess` vit
            // dans kotlin.system (PAS un paquet par défaut) — la
            // proposition porte son FQCN D'IMPORT (l'acceptation insère
            // `import kotlin.system.exitProcess`) et se dit HORS PORTÉE
            // (le sortText du client met l'appelable en portée devant).
            val source = "fun demo() { exitPro }\n"
            val uri = "file:///m1-import.kt"
            session.open(uri, source)
            val offset = source.indexOf("exitPro") + "exitPro".length
            val propositions = session.completion(uri, offset)
            val exit = propositions.firstOrNull { it.label == "exitProcess" }
            assertTrue(exit != null, "`exitProcess` devait s'offrir : ${propositions.take(8).map { it.label }}")
            assertEquals(
                "kotlin.system.exitProcess",
                exit.fqcnImport,
                "le FQCN d'import voyage avec la proposition",
            )
            assertFalse(exit.inScope, "kotlin.system n'est pas un paquet par défaut — hors portée")
        } finally {
            session.close()
        }
    }

    @Test
    fun `homonymes-du-classpath---chaque-paquet-porte-sa-proposition`() {
        val session = session()
        try {
            // La CLÉ de déduplication distingue l'homonyme par son FQCN :
            // `filter` vit dans DEUX paquets du stdlib (kotlin.collections
            // pour les itérables, kotlin.text pour les chaînes) — les
            // DEUX propositions survivent, chacune avec SON paquet (le
            // miroir stdlib du `Modifier` d'androidx.compose.ui à côté
            // de celui de java.lang.reflect chez la référence).
            val source = "fun demo() { fil }\n"
            val uri = "file:///m1-homonymes.kt"
            session.open(uri, source)
            val offset = source.indexOf("fil") + "fil".length
            val propositions = session.completion(uri, offset)
            val filtres = propositions.filter { it.label == "filter" && it.fqcnImport != null }
            assertTrue(
                filtres.size >= 2,
                "les DEUX `filter` (collections et text) devaient survivre : " +
                    propositions.filter { it.label == "filter" }.map { it.fqcnImport },
            )
            val paquets = filtres.map { it.fqcnImport }.distinct()
            assertEquals(filtres.size, paquets.size, "chaque paquet porte SA proposition")
        } finally {
            session.close()
        }
    }
}
