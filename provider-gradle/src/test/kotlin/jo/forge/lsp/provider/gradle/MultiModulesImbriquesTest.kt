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
 * Fixture (b) du lot L7 — des modules imbriqués : `:app` dépend du projet
 * `:a:b` (chemin Gradle imbriqué, répertoires `app/` et `a/b/`). Le modèle
 * liste les deux modules ; le projet intermédiaire `:a` (créé par Gradle
 * pour le chemin `:a:b`, sans plugin) n'est PAS un module ; les dépendances
 * de `:app` portent `:a:b` avec sa portée déclarée.
 */
class MultiModulesImbriquesTest {

    private lateinit var fixture: Path
    private lateinit var script: Path

    @BeforeTest
    fun preparer() {
        fixture = FixturesGradle.nouvelleFixture("multi-modules")
        script = Files.createTempDirectory("forge-lsp-script-multi")
    }

    @AfterTest
    fun nettoyer() {
        fixture.toFile().deleteRecursively()
        script.toFile().deleteRecursively()
    }

    @Test
    fun `liste les modules imbriqués et la dépendance de projet`() {
        ecrireFixture(fixture)
        val cheminScript = FixturesGradle.extraireScript(script.resolve("forge-lsp-model.init.gradle"))

        val resultat = FixturesGradle.executer(cheminScript, fixture)
        assertTrue(resultat.reussit(), "la build devait réussir :\n${resultat.sortie}")

        val racine = Json.parseToJsonElement(
            Files.readString(FixturesGradle.cheminDuModele(fixture)),
        ).jsonObject
        assertEquals(null, racine["diagnostics"])

        // Les deux modules, triés par id ; « :a » (conteneur intermédiaire
        // sans plugin) n'est pas un module.
        val modules = racine["modules"]!!.jsonArray
        assertEquals(
            listOf(":a:b", ":app"),
            modules.map { it.jsonObject["id"]!!.jsonPrimitive.content },
        )
        modules.forEach {
            assertEquals("java-library", it.jsonObject["kind"]!!.jsonPrimitive.content)
        }

        // :app dépend de :a:b — portée implementation déclarée dans la fixture.
        val app = modules.first { it.jsonObject["id"]!!.jsonPrimitive.content == ":app" }.jsonObject
        assertEquals(
            fixture.resolve("app").toString(),
            app["dir"]!!.jsonPrimitive.content,
        )
        val dependances = app["dependencies"]!!.jsonObject
        val modulesDependus = dependances["modules"]!!.jsonArray
        assertEquals(1, modulesDependus.size)
        assertEquals(":a:b", modulesDependus[0].jsonObject["module"]!!.jsonPrimitive.content)
        assertEquals("implementation", modulesDependus[0].jsonObject["scope"]!!.jsonPrimitive.content)
        // Le composant de projet ne devient pas une entrée de classpath.
        assertEquals(0, dependances["compile"]!!.jsonArray.size)

        // :a:b est décrit pour lui-même, sans dépendance de projet.
        val ab = modules.first { it.jsonObject["id"]!!.jsonPrimitive.content == ":a:b" }.jsonObject
        assertEquals(
            fixture.resolve("a/b").toString(),
            ab["dir"]!!.jsonPrimitive.content,
        )
        assertEquals(0, ab["dependencies"]!!.jsonObject["modules"]!!.jsonArray.size)
        assertEquals(
            listOf(fixture.resolve("a/b/src/main/java").toString()),
            ab["sourceSets"]!!.jsonArray[0].jsonObject["javaRoots"]!!.jsonArray
                .map { it.jsonPrimitive.content },
        )
    }

    /** Écrit la fixture : racine conteneur, :app (java) → :a:b (java-library). */
    private fun ecrireFixture(racine: Path) {
        Files.writeString(
            racine.resolve("settings.gradle.kts"),
            """
            rootProject.name = "multi"

            include(":app")
            include(":a:b")
            """.trimIndent() + "\n",
        )
        Files.createDirectories(racine.resolve("app/src/main/java/demo"))
        Files.writeString(
            racine.resolve("app/build.gradle.kts"),
            """
            plugins {
                java
            }

            repositories {
                mavenCentral()
            }

            dependencies {
                implementation(project(":a:b"))
            }
            """.trimIndent() + "\n",
        )
        Files.writeString(racine.resolve("app/src/main/java/demo/App.java"), "package demo;\n\npublic class App { }\n")
        Files.createDirectories(racine.resolve("a/b/src/main/java/demo"))
        Files.createDirectories(racine.resolve("a/b/src/test/java/demo"))
        Files.writeString(
            racine.resolve("a/b/build.gradle.kts"),
            """
            plugins {
                `java-library`
            }

            java {
                sourceCompatibility = JavaVersion.VERSION_17
            }

            repositories {
                mavenCentral()
            }
            """.trimIndent() + "\n",
        )
        Files.writeString(racine.resolve("a/b/src/main/java/demo/Biblio.java"), "package demo;\n\npublic class Biblio { }\n")
        Files.writeString(racine.resolve("a/b/src/test/java/demo/BiblioTest.java"), "package demo;\n\npublic class BiblioTest { }\n")
    }
}
