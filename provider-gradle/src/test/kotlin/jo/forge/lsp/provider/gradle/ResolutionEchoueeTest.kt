package jo.forge.lsp.provider.gradle

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Fixture (d) du lot L7 — une dépendance introuvable
 * (groupe.inexistant:arti:1.0) : la tâche RÉUSSIT (exit 0 — la build de
 * l'utilisateur n'est jamais cassée), le modèle est écrit AVEC un diagnostic
 * d'erreur, et le module porte son identité mais PAS de dependencies (le
 * classpath n'a pas pu être résolu — dégradation honnête, jamais de valeur
 * inventée).
 */
class ResolutionEchoueeTest {

    private lateinit var fixture: Path
    private lateinit var script: Path

    @BeforeTest
    fun preparer() {
        fixture = FixturesGradle.nouvelleFixture("resolution-echouee")
        script = Files.createTempDirectory("forge-lsp-script-echec")
    }

    @AfterTest
    fun nettoyer() {
        fixture.toFile().deleteRecursively()
        script.toFile().deleteRecursively()
    }

    @Test
    fun `une dépendance introuvable réussit la build et produit un diagnostic`() {
        ecrireFixture(fixture)
        val cheminScript = FixturesGradle.extraireScript(script.resolve("forge-lsp-model.init.gradle"))

        val resultat = FixturesGradle.executer(cheminScript, fixture)
        assertTrue(resultat.reussit(), "la tâche devait RÉUSSIR malgré la dépendance introuvable :\n${resultat.sortie}")

        val modele = FixturesGradle.cheminDuModele(fixture)
        assertTrue(Files.isRegularFile(modele), "le modèle devait être écrit")
        val racine = Json.parseToJsonElement(Files.readString(modele)).jsonObject
        assertEquals("1.0.0", racine["schemaVersion"]!!.jsonPrimitive.content)

        // Le module est décrit (identité, sources) mais SANS dependencies :
        // le classpath n'a pas pu être résolu.
        val modules = racine["modules"]!!.jsonArray
        assertEquals(1, modules.size)
        val module = modules[0].jsonObject
        assertEquals(":echec", module["id"]!!.jsonPrimitive.content)
        assertEquals("java-library", module["kind"]!!.jsonPrimitive.content)
        assertEquals(null, module["dependencies"])

        // Le diagnostic d'erreur porte le module et la cause.
        val diagnostics = racine["diagnostics"]!!.jsonArray
        assertTrue(diagnostics.isNotEmpty(), "au moins un diagnostic d'erreur attendu")
        val erreurs = diagnostics.filter {
            it.jsonObject["severity"]!!.jsonPrimitive.content == "error"
        }
        assertTrue(erreurs.isNotEmpty(), "un diagnostic de gravité error attendu : $diagnostics")
        assertEquals(":echec", erreurs[0].jsonObject["module"]!!.jsonPrimitive.content)
        assertTrue(
            erreurs[0].jsonObject["message"]!!.jsonPrimitive.content.contains("groupe.inexistant:arti:1.0"),
            "le message devait citer la dépendance introuvable : ${erreurs[0].jsonObject["message"]!!.jsonPrimitive.content}",
        )
    }

    /** Écrit la fixture : plugin java + une dépendance qui n'existe nulle part. */
    private fun ecrireFixture(racine: Path) {
        Files.writeString(racine.resolve("settings.gradle.kts"), "rootProject.name = \"echec\"\n")
        Files.writeString(
            racine.resolve("build.gradle.kts"),
            """
            plugins {
                java
            }

            java {
                sourceCompatibility = JavaVersion.VERSION_17
            }

            repositories {
                mavenCentral()
            }

            dependencies {
                implementation("groupe.inexistant:arti:1.0")
            }
            """.trimIndent() + "\n",
        )
        Files.createDirectories(racine.resolve("src/main/java/demo"))
        Files.writeString(racine.resolve("src/main/java/demo/Demo.java"), "package demo;\n\npublic class Demo { }\n")
    }
}
