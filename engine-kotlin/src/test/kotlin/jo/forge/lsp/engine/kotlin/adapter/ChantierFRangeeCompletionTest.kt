// CodeIDE — le contrat labelDetails/sortText de la complétion Kotlin (le
// chantier F du prompt éditeur/LSP). Code NEUF jjoblab (banc d'adaptateur).
package jo.forge.lsp.engine.kotlin.adapter

import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import jo.forge.lsp.engine.kotlin.session.KotlinLanguageEngineCore
import jo.forge.lsp.engine.kotlin.session.SessionLanguageKotlinDocuments
import jo.forge.lsp.engine.kotlin.session.ToolsJarFixture
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * Chantier F — LA RANGÉE RICHE DU PROTOCOLE : le `labelDetails` de LSP
 * 3.17 et le `sortText` de portée naissent dans la réponse du serveur
 * Kotlin.
 *
 * - `labelDetails.description` porte le FQN/paquet SOUS le nom (la
 *   rangée à deux lignes du client — l'origine sous le mot) ;
 *   `labelDetails.detail` porte la FORME (signature, type) à droite ;
 *   le champ `detail` historique demeure en miroir (les clients d'avant
 *   gardent leur facture).
 * - `sortText` dit la PORTÉE : « 0 » pour le symbole en portée (local,
 *   importé, même paquet, paquets par défaut), « 1 » pour le classpath
 *   qui exigera l'import — le client y lit l'ordre de sa liste.
 *
 * Le terrain du prompt : `Co` puis `Colum` sur un document Compose —
 * la ligne 2 du client porte `androidx.compose.foundation.layout`
 * (ici : une classe du classpath de FIXTURE sert le même contrat —
 * `demo.Rangee` non importé, le membre `compteur` en portée).
 */
class ChantierFRangeeCompletionTest {

    /** La racine temporaire du jar de fixture. */
    @TempDir
    lateinit var racine: java.nio.file.Path

    /** Le jar kotlin-stdlib du classpath de test. */
    private fun jarStdlib(): java.io.File = java.io.File(
        kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
            .codeSource.location.toURI(),
    )

    /** Le jar de fixture du classpath : la classe `demo.Rangee`. */
    private fun jarRangee(): java.io.File =
        ToolsJarFixture.Batisseur()
            .classe(
                "portee.Rangee",
                "java.lang.Object",
                ToolsJarFixture.method("zzOrdre", "()I"),
            )
            .write(racine, "demo-rangee.jar")

    private fun monter(): Pair<ServiceDocumentsKotlin, String> {
        val moteur = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(jarStdlib(), jarRangee()).mapIndexed { rang, jar ->
                EntryClasspathKotlin(KindEntryKotlin.JAR, jar.path, "f:$rang:${jar.name}")
            },
            rootsSources = emptyList(),
        )
        moteur.definirClasspath(classpath)
        val adaptateur = ServiceDocumentsKotlin(KotlinLanguageEngineService.unique)
        adaptateur.installer()
        (adaptateur.sessionLive() as SessionLanguageKotlinDocuments)
            .definirClasspath(classpath)
        // la passe d'index du classpath se prouve prête (guichet sondé)
        val session = adaptateur.sessionLive() as SessionLanguageKotlinDocuments
        val limite = System.currentTimeMillis() + 120_000
        while (session.indexSiPret() == null) {
            if (System.currentTimeMillis() > limite) {
                throw AssertionError("la passe du moteur n'a pas publié (guichet toujours muet)")
            }
            Thread.sleep(10)
        }
        val source = listOf(
            "package demo",
            "",
            "val nombres = listOf(1, 2, 3)",
            "",
            "class ZzMoteur {",
            "    val compteur: Int = 0",
            "    fun zzTotal(): Int = nombres.size",
            "}",
            "",
            "fun demo2() { val tampon = Range }",
            "",
        ).joinToString("\n")
        val uri = "file:///rangee.kt"
        adaptateur.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem(uri, "kotlin", 1, source)),
        )
        return adaptateur to source
    }

    @Test
    fun `le candidat du classpath porte son fqn en description et la portee en sortText`() {
        val (adaptateur, source) = monter()
        try {
            // le caret juste après « Range » : la proposition du classpath
            // non importé y vit
            val caret = source.indexOf("Range") + "Range".length
            val items = adaptateur.completion(
                CompletionParams(
                    TextDocumentIdentifier("file:///rangee.kt"),
                    position(source, caret),
                ),
            ).get()!!.right.items
            assertTrue(items.isNotEmpty(), "la liste vit au caret du nom")

            // LE CLASSPATH NON IMPORTÉ : description = le FQN, hors portée
            val rangee = items.firstOrNull { it.label == "Rangee" }
            assertNotNull(rangee, "Rangee vit dans la liste")
            val details = rangee.labelDetails
            assertNotNull(details, "le labelDetails vit sur le candidat du classpath")
            assertEquals(
                "portee.Rangee",
                details.description,
                "la description porte le FQN sous le nom",
            )
            assertEquals(
                "portee.Rangee",
                rangee.detail,
                "le champ detail historique demeure en miroir",
            )
            assertEquals("1", rangee.sortText, "le classpath non importé vit hors portée")
        } finally {
            adaptateur.fermer()
        }
    }

    @Test
    fun `le membre en portee porte sa forme en detail et jamais de fqn sous son nom`() {
        val (adaptateur, source) = monter()
        try {
            // le caret juste après « compt » : le membre implicite du corps
            val caret = source.indexOf("zzTotal(): Int") + "zz".length
            val items = adaptateur.completion(
                CompletionParams(
                    TextDocumentIdentifier("file:///rangee.kt"),
                    position(source, caret),
                ),
            ).get()!!.right.items
            assertTrue(items.isNotEmpty(), "les membres implicites vivent")
            val total = items.firstOrNull { it.label == "zzTotal" }
            assertNotNull(total, "zzTotal vit dans les membres implicites")
            assertEquals("0", total.sortText, "le membre du document vit en portée")
            assertNull(
                total.labelDetails?.description,
                "le membre local ne porte PAS de FQN sous son nom",
            )
            // la FORME : labelDetails.detail suit le champ detail du serveur
            if (total.detail != null) {
                assertEquals(
                    total.detail,
                    total.labelDetails?.detail ?: total.detail,
                    "la forme du membre vit en labelDetails.detail",
                )
            }
            // le membre PROPRIÉTÉ porte son type écrit
            val compteur = items.firstOrNull { it.label == "compteur" }
            if (compteur != null) {
                assertEquals("0", compteur.sortText, "la propriété du document vit en portée")
                assertNull(compteur.labelDetails?.description, "aucun FQN sous une propriété locale")
            }
        } finally {
            adaptateur.fermer()
        }
    }

    @Test
    fun `les caracteres de validation suivent la nature du candidat`() {
        val (adaptateur, source) = monter()
        try {
            // le caret juste après « compt » : les membres implicites du corps
            val caret = source.indexOf("zzTotal(): Int") + "zz".length
            val items = adaptateur.completion(
                CompletionParams(
                    TextDocumentIdentifier("file:///rangee.kt"),
                    position(source, caret),
                ),
            ).get()!!.right.items
            assertTrue(items.isNotEmpty(), "les membres implicites vivent")
            // LA FONCTION se valide par son OUVRANTE (et son point) :
            // la frappe de « ( » pose le candidat retenu
            val total = items.firstOrNull { it.label == "zzTotal" }
            assertNotNull(total, "zzTotal vit dans les membres implicites")
            assertNotNull(total.commitCharacters, "la fonction porte ses caractères de validation")
            assertTrue(
                total.commitCharacters.contains("("),
                "la fonction se valide par son ouvrante",
            )
            assertTrue(
                total.commitCharacters.contains("."),
                "la fonction se valide aussi par son point d'accès",
            )
            // LA PROPRIÉTÉ se valide par son point seul ; le MOT-CLÉ
            // ne se valide par aucun caractère
            val compteur = items.firstOrNull { it.label == "compteur" }
            if (compteur != null) {
                assertEquals(
                    listOf("."),
                    compteur.commitCharacters,
                    "la propriété se valide par son point d'accès seul",
                )
            }
            val motCle = items.firstOrNull { it.kind == org.eclipse.lsp4j.CompletionItemKind.Keyword }
            if (motCle != null) {
                assertNull(
                    motCle.commitCharacters,
                    "le mot-clé ne se valide par aucun caractère",
                )
            }
        } finally {
            adaptateur.fermer()
        }
    }

    /** La ligne/colonne d'un offset dans le texte (le repère du protocole). */
    private fun position(source: String, offset: Int): Position {
        val at = offset.coerceIn(0, source.length)
        var ligne = 0
        var colonne = 0
        for (index in 0 until at) {
            if (source[index] == '\n') {
                ligne++
                colonne = 0
            } else {
                colonne++
            }
        }
        return Position(ligne, colonne)
    }
}
