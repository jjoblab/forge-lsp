// forge-lsp — preuve du terrain du 2026-12-12 (jour 2 : « les goto ne
// fonctionne toujours pas, il devrait être comme codeassist ») : LA
// DÉFINITION DES TYPES DU CLASSPATH PAR NOM SIMPLE. L'étape 5-bis de
// NavigationDocuments : un nom non résolu dans le projet désigne le
// fqcn du JAR porteur (la FAÇADE DE FICHIER — l'URI
// `jar:…!/demo/Socle.class`, le comportement IDE : la définition
// d'une bibliothèque ouvre le jar) ; un type IMPORTÉ prime (l'import
// écrit porte son fqcn exact). Le terrain : ComponentActivity ne
// répondait RIEN — la navigation des types du classpath n'existait pas.
package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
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
 * Le chantier du jour 2 — la définition d'un TYPE du classpath :
 * le jar de fixture porte `demo.Socle` (et `demo.other.Autre`) ; le
* document les cite SANS les résoudre — la définition rend la façade
 * de fichier du jar porteur.
 */
class ChantierJour2DefinitionClasspathTest {

    /** La racine temporaire des jars de fixture. */
    @TempDir
    lateinit var root: Path

    /** Le jar de fixture : `demo.Socle` et `demo.other.Autre`. */
    private fun jarDemo(): java.io.File =
        ToolsJarFixture.Batisseur()
            .classe("demo.Socle", "java.lang.Object")
            .classe("demo.other.Autre", "java.lang.Object")
            .write(root, "demo-definition.jar")

    /** Session branchée sur le jar démo (guichet attendu par sondage borné). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(
            entries = listOf(EntryClasspathKotlin(KindEntryKotlin.JAR, jarDemo().path, "j2:def")),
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
    fun `le type du classpath rend la facade de fichier du jar porteur`() {
        val session = session()
        val source =
            "import demo.other.Autre\n" +
                "\n" +
                "fun demo() {\n" +
                "    val socle = Socle()\n" +
                "}\n"
        val uri = "file:///j2-definition.kt"
        session.open(uri, source)
        // `Socle` : cité sans import, sans déclaration — le nom simple
        // désigne le fqcn du JAR (la façade de fichier du porteur)
        val definitions = session.definition(uri, source.indexOf("Socle") + 1)
        assertTrue(definitions.isNotEmpty(), "« Socle » devait rendre la façade du jar : $definitions")
        assertEquals(
            1,
            definitions.size,
            "un seul emplacement : $definitions",
        )
        assertTrue(
            definitions.single().uri.startsWith("jar:file:"),
            "la cible vit dans le jar (façade de fichier) : ${definitions.single().uri}",
        )
        assertTrue(
            definitions.single().uri.endsWith("demo/Socle.class"),
            "la façade désigne la classe : ${definitions.single().uri}",
        )
        session.close()
    }

    @Test
    fun `le type importe rend son fqcn exact`() {
        val session = session()
        val source =
            "import demo.other.Autre\n" +
                "\n" +
                "fun demo() {\n" +
                "    val autre = Autre()\n" +
                "}\n"
        val uri = "file:///j2-importe.kt"
        session.open(uri, source)
        // `Autre` : IMPORTÉ — l'import écrit porte son fqcn exact, la
        // définition l'ouvre (la façade du jar, la classe importée)
        val definitions = session.definition(uri, source.lastIndexOf("Autre") + 1)
        assertTrue(definitions.isNotEmpty(), "« Autre » (importé) devait rendre la façade : $definitions")
        assertTrue(
            definitions.single().uri.endsWith("demo/other/Autre.class"),
            "l'import porte le fqcn exact : ${definitions.single().uri}",
        )
        session.close()
    }
}
