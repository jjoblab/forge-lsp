// forge-lsp — preuves du CHANTIER Q du plan de parité Kotlin : le FQN DU
// PROPRIÉTAIRE sous le nom des membres (docs/plan-parite-kotlin.md). Le
// terrain de l'éditeur de référence : « En tapant "Arrangement." End,
// Start… devrait aussi afficher le fqn comme [l'éditeur de référence] » —
// la rangée à deux lignes du client y porte l'ORIGINE sous le nom
// (`androidx.compose.foundation.layout.Arrangement` sous `End`), la
// FEUILLE du binaire y rend le badge de type (`Horizontal`, jamais
// `Arrangement$Horizontal`).
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Path
import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.EntryClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.KindContextKotlin
import jo.forge.lsp.engine.kotlin.api.KindEntryKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * Le chantier Q — le FQN du PROPRIÉTAIRE déclarant suit chaque membre de
 * classpath (le miroir exact de l'objet Compose `Arrangement` : champs
 * `End`/`Start` de type `Arrangement$Horizontal`, méthode membre
 * `spacedBy`, IMBRIQUÉES `Horizontal`/`Vertical`), sur la session de bout
 * en bout (le VRAI pipeline — vue JVM réelle du jar de fixture).
 */
class ChantierQFqnMembresTest {

    /** La racine temporaire du jar. */
    @TempDir
    lateinit var root: Path

    /**
     * Le jar de fixture du CHANTIER Q : `exo.layout.Arrangement` calque
     * l'objet Compose véritable — INSTANCE statique, propriétés membres
     * `End`/`Start` de type binaire `Arrangement$Horizontal` (la FEUILLE
     * s'y lira `Horizontal`), méthode membre `spacedBy`, IMBRIQUÉES
     * `Arrangement$Horizontal`/`Arrangement$Vertical` ; le couple
     * `Conteneur`/`Conteneur$Imbriquee` éprouve la DEVISE du `$` binaire
     * (`exo.layout.Conteneur$Imbriquee` s'affiche
     * `exo.layout.Conteneur.Imbriquee`).
     */
    private fun jarArrangement(): java.io.File =
        ToolsJarFixture.Batisseur()
            .classe(
                "exo.layout.Arrangement", null,
                ToolsJarFixture.fieldStatic("INSTANCE", "Lexo/layout/Arrangement;"),
                ToolsJarFixture.field("End", "Lexo/layout/Arrangement\$Horizontal;"),
                ToolsJarFixture.field("Start", "Lexo/layout/Arrangement\$Horizontal;"),
                ToolsJarFixture.method("spacedBy", "(I)Lexo/layout/Dp;"),
            )
            .classe("exo.layout.Arrangement\$Horizontal", null)
            .classe("exo.layout.Arrangement\$Vertical", null)
            .classe("exo.layout.Dp", null)
            .classe(
                "exo.layout.Conteneur", null,
                ToolsJarFixture.fieldStatic("INSTANCE", "Lexo/layout/Conteneur;"),
            )
            .classe(
                "exo.layout.Conteneur\$Imbriquee", null,
                ToolsJarFixture.method("ouvrir", "()V"),
            )
            .write(root, "fixture-chantier-q.jar")

    /** Le jar kotlin-stdlib du classpath de test (jar physique). */
    private fun jarStdlib(): java.io.File =
        java.io.File(
            kotlin.jvm.internal.Intrinsics::class.java.protectionDomain
                .codeSource.location.toURI(),
        )

    /** Une copie isolée du jar (le classpath de test reste intact). */
    private fun copieStdlib(): java.io.File {
        val copie = java.nio.file.Files.createTempFile(root, "q-stdlib", ".jar").toFile()
        copie.writeBytes(jarStdlib().readBytes())
        return copie
    }

    /** Session branchée sur les jars donnés (guichet attendu par sondage borné). */
    private fun session(jars: List<java.io.File>): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = jars.mapIndexed { rang, jar ->
                EntryClasspathKotlin(KindEntryKotlin.JAR, jar.path, "q:$rang:${jar.name}")
            },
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
    fun `arrangement---les-membres-portent-le-fqn-du-proprietaire`() {
        val session = session(listOf(jarArrangement()))
        try {
            // `Arrangement.|` : le terrain exact du retour — End, Start,
            // spacedBy et les imbriquées se proposent, CHACUN porte le FQN
            // du PROPRIÉTAIRE déclarant sous son nom.
            val source =
                """
                import exo.layout.Arrangement

                fun demo() {
                  Arrangement.
                }
                """.trimIndent()
            val uri = "file:///q-arrangement.kt"
            session.open(uri, source)
            val point = source.indexOf("Arrangement.") + "Arrangement.".length
            val proposals = session.completionArrangee(uri, point)
            assertEquals(KindContextKotlin.MEMBER, proposals.kind, "le contexte est le régime membre")
            val parLabel = proposals.proposals.associateBy { it.label }

            // Les PROPRIÉTÉS membres (les champs `End`/`Start` de l'objet) :
            // le FQN du propriétaire SOUS le nom, la FEUILLE binaire en
            // badge de type (jamais `Arrangement$Horizontal`).
            val end = parLabel["End"]
            assertNotNull(end, "`End` vit dans les membres : ${proposals.proposals.map { it.label }}")
            assertEquals("exo.layout.Arrangement", end.fqnAffiche, "le FQN du propriétaire voyage sous `End`")
            assertEquals("Horizontal", end.detail, "la FEUILLE du binaire en badge de type")
            val start = parLabel["Start"]
            assertNotNull(start, "`Start` vit dans les membres")
            assertEquals("exo.layout.Arrangement", start.fqnAffiche, "le FQN du propriétaire voyage sous `Start`")

            // La MÉTHODE membre : le même propriétaire déclarant.
            val spacedBy = parLabel["spacedBy"]
            assertNotNull(spacedBy, "`spacedBy` vit dans les membres")
            assertEquals("exo.layout.Arrangement", spacedBy.fqnAffiche, "le FQN du propriétaire voyage sous `spacedBy`")

            // Les IMBRIQUÉES du conteneur : le parent DÉCLARE l'imbriquée —
            // le FQN du CONTENEUR la porte.
            val horizontal = parLabel["Horizontal"]
            assertNotNull(horizontal, "`Horizontal` vit dans les imbriquées")
            assertEquals("exo.layout.Arrangement", horizontal.fqnAffiche, "le FQN du conteneur voyage sous `Horizontal`")
        } finally {
            session.close()
        }
    }

    @Test
    fun `conteneur-imbrique---le-dollar-binaire-se-devise-en-point`() {
        val session = session(listOf(jarArrangement()))
        try {
            // `Conteneur.Imbriquee.|` : le maillon déclarant vit sous le `$`
            // binaire du classpath (`exo.layout.Conteneur$Imbriquee`) — le
            // FQN D'AFFICHAGE le DEVISE en point à la façon des sources
            // (`exo.layout.Conteneur.Imbriquee`), le binaire brut ne
            // s'affiche JAMAIS.
            val source =
                """
                import exo.layout.Conteneur

                fun demo() {
                  Conteneur.Imbriquee.
                }
                """.trimIndent()
            val uri = "file:///q-conteneur.kt"
            session.open(uri, source)
            val point = source.indexOf("Imbriquee.") + "Imbriquee.".length
            val proposals = session.completionArrangee(uri, point)
            assertEquals(KindContextKotlin.MEMBER, proposals.kind, "le contexte est le régime membre")
            val ouvrir = proposals.proposals.firstOrNull { it.label == "ouvrir" }
            assertNotNull(ouvrir, "`ouvrir` vit dans les membres : ${proposals.proposals.map { it.label }}")
            assertEquals(
                "exo.layout.Conteneur.Imbriquee",
                ouvrir.fqnAffiche,
                "le `$` binaire se DEVISE en point à l'affichage",
            )
        } finally {
            session.close()
        }
    }

    @Test
    fun `row---la-forme-de-fonction-de-la-reference`() {
        // Le stdlib du classpath (l'index y décode `repeat` de @Metadata —
        // l'analogique exact du `Row` de Compose dans le classpath de
        // l'appareil).
        val session = session(listOf(copieStdlib(), jarArrangement()))
        try {
            // `rep|` dans un corps : l'appelable de premier niveau `repeat`
            // du stdlib (l'analogique exact du `Row` de Compose — une
            // fonction de premier niveau décodée de @Metadata) porte sa
            // FORME DE FONCTION à droite de la rangée (les paramètres nommés
            // puis le type de retour), le nom de la fonction seule ne
            // suffit plus.
            val source =
                """
                fun demo() {
                  rep
                }
                """.trimIndent()
            val uri = "file:///q-row.kt"
            session.open(uri, source)
            val point = source.indexOf("rep") + "rep".length
            val proposals = session.completionArrangee(uri, point)
            val repeat = proposals.proposals.firstOrNull { it.label == "repeat" }
            assertNotNull(repeat, "`repeat` vit dans les appelables : ${proposals.proposals.take(12).map { it.label }}")
            // L'ORIGINE sous le nom : le FQCN d'import EST l'origine d'un
            // appelable de premier niveau.
            assertEquals("kotlin.repeat", repeat.fqcnImport, "le FQCN d'import voyage avec `repeat`")
            // LA FORME de fonction : les paramètres nommés décodés de
            // @Metadata y vivent (la facture de la référence — le terrain :
            // « J'ai tapé Row il devrait afficher les fonctions comme dans
            // [l'éditeur de référence] »).
            assertTrue(
                repeat.detail != null && repeat.detail!!.startsWith("("),
                "la FORME de `repeat` commence par sa liste de paramètres : ${repeat.detail}",
            )
            assertTrue(
                repeat.detail!!.contains("action"),
                "le paramètre NOMMÉ `action` se lit dans la forme : ${repeat.detail}",
            )
            assertTrue(
                repeat.detail!!.contains("->") || repeat.detail!!.contains("Unit"),
                "la forme parle de la fonction/du retour : ${repeat.detail}",
            )
        } finally {
            session.close()
        }
    }
}
