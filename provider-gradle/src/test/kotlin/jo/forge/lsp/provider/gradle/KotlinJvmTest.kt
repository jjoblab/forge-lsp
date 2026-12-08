package jo.forge.lsp.provider.gradle

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Fixture (c) du lot L7 — un projet Kotlin JVM (plugin
 * org.jetbrains.kotlin.jvm 2.2.10, réglages de compilateur explicites) :
 * kind `kotlin-jvm`, racines Kotlin du source set main, réglages de langage
 * (javaRelease + language.kotlin : languageVersion, apiVersion, jvmTarget,
 * freeCompilerArgs).
 */
class KotlinJvmTest {

    private lateinit var fixture: Path
    private lateinit var script: Path

    @BeforeTest
    fun preparer() {
        fixture = FixturesGradle.nouvelleFixture("kotlin-jvm")
        script = Files.createTempDirectory("forge-lsp-script-kotlin")
    }

    @AfterTest
    fun nettoyer() {
        fixture.toFile().deleteRecursively()
        script.toFile().deleteRecursively()
    }

    @Test
    fun `décrit un module kotlin jvm avec ses racines et réglages`() {
        ecrireFixture(fixture)
        val cheminScript = FixturesGradle.extraireScript(script.resolve("forge-lsp-model.init.gradle"))

        val resultat = FixturesGradle.executer(cheminScript, fixture)
        assertTrue(resultat.reussit(), "la build devait réussir :\n${resultat.sortie}")

        val racine = Json.parseToJsonElement(
            Files.readString(FixturesGradle.cheminDuModele(fixture)),
        ).jsonObject
        assertEquals(null, racine["diagnostics"])

        val modules = racine["modules"]!!.jsonArray
        assertEquals(1, modules.size)
        val module = modules[0].jsonObject
        assertEquals(":kotlindemo", module["id"]!!.jsonPrimitive.content)
        assertEquals("kotlin-jvm", module["kind"]!!.jsonPrimitive.content)

        // Les racines Kotlin du source set main (src/main/kotlin existe).
        val main = module["sourceSets"]!!.jsonArray
            .first { it.jsonObject["name"]!!.jsonPrimitive.content == "main" }.jsonObject
        assertEquals(
            listOf(fixture.resolve("src/main/kotlin").toString()),
            main["kotlinRoots"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(0, main["javaRoots"]!!.jsonArray.size)

        // Les réglages de langage : Java + Kotlin, tels que déclarés.
        val langage = module["language"]!!.jsonObject
        assertEquals(FixturesGradle.versionMajeureDuJdk(), langage["javaRelease"]!!.jsonPrimitive.int)
        val kotlin = langage["kotlin"]!!.jsonObject
        assertEquals("2.1", kotlin["languageVersion"]!!.jsonPrimitive.content)
        assertEquals("2.1", kotlin["apiVersion"]!!.jsonPrimitive.content)
        assertEquals("17", kotlin["jvmTarget"]!!.jsonPrimitive.content)
        assertEquals(0, kotlin["freeCompilerArgs"]!!.jsonArray.size)
    }

    /** Écrit la fixture : Kotlin JVM 2.2.10, réglages 2.1 / 2.1 / 17 explicites. */
    private fun ecrireFixture(racine: Path) {
        Files.writeString(racine.resolve("settings.gradle.kts"), "rootProject.name = \"kotlindemo\"\n")
        Files.writeString(
            racine.resolve("build.gradle.kts"),
            """
            plugins {
                kotlin("jvm") version "2.2.10"
            }

            java {
                sourceCompatibility = JavaVersion.VERSION_17
            }

            kotlin {
                compilerOptions {
                    languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_1)
                    apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_1)
                    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
                }
            }

            repositories {
                mavenCentral()
            }
            """.trimIndent() + "\n",
        )
        Files.createDirectories(racine.resolve("src/main/kotlin/demo"))
        Files.writeString(
            racine.resolve("src/main/kotlin/demo/Main.kt"),
            "package demo\n\nfun main() {\n    println(\"bonjour\")\n}\n",
        )
    }
}
