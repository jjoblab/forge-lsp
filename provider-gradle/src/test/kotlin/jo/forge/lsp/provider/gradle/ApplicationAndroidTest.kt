package jo.forge.lsp.provider.gradle

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import org.junit.jupiter.api.Assumptions.assumeTrue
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
 * Fixture (f) du lot L7 — une application Android réelle : AGP 8.5.2,
 * compileSdk 34, namespace fixe, un layout. Le fait Android (namespace,
 * compileSdk, platformJar, manifeste, resourceDirs, variantes) et la
 * dépendance `androidx.core:core:1.13.1` (repository google()) sont décrits.
 * Le script résout la configuration de la VARIANTE ACTIVE
 * (debugCompileClasspath) : les AAR arrivent DÉCOMPRESSÉS (attribut
 * android-exploded-aar d'AGP) avec classes.jar, R.txt et res/. Saut honnête
 * du test si le SDK Android (platforms/android-34) est absent de la machine.
 */
class ApplicationAndroidTest {

    private lateinit var fixture: Path
    private lateinit var script: Path

    @BeforeTest
    fun preparer() {
        fixture = FixturesGradle.nouvelleFixture("android")
        script = Files.createTempDirectory("forge-lsp-script-android")
    }

    @AfterTest
    fun nettoyer() {
        fixture.toFile().deleteRecursively()
        script.toFile().deleteRecursively()
    }

    @Test
    fun `décrit une application android avec fait android et aar décompressés`() {
        assumeTrue(FixturesGradle.sdkAndroidPresent(), "SDK Android (platforms/android-34) absent : test sauté")
        ecrireFixture(fixture)
        val cheminScript = FixturesGradle.extraireScript(script.resolve("forge-lsp-model.init.gradle"))

        val resultat = FixturesGradle.executer(
            cheminScript,
            fixture,
            envSupplementaire = mapOf("ANDROID_HOME" to FixturesGradle.androidHome()!!),
        )
        assertTrue(resultat.reussit(), "la build devait réussir :\n${resultat.sortie}")

        val racine = Json.parseToJsonElement(
            Files.readString(FixturesGradle.cheminDuModele(fixture)),
        ).jsonObject

        // Aucun diagnostic d'erreur : tout s'est résolu (les warnings
        // éventuels restent tolérés — dégradation annoncée, pas silencieuse).
        val erreurs = (racine["diagnostics"]?.jsonArray ?: emptyList()).filter {
            it.jsonObject["severity"]!!.jsonPrimitive.content == "error"
        }
        assertTrue(erreurs.isEmpty(), "aucune erreur attendue : $erreurs")

        val modules = racine["modules"]!!.jsonArray
        assertEquals(1, modules.size)
        val app = modules[0].jsonObject
        assertEquals(":app", app["id"]!!.jsonPrimitive.content)
        assertEquals("android-application", app["kind"]!!.jsonPrimitive.content)

        // La variante au NIVEAU MODULE (le schéma la définit là).
        assertEquals("debug", app["variant"]!!.jsonObject["active"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("debug", "release"),
            app["variant"]!!.jsonObject["available"]!!.jsonArray.map { it.jsonPrimitive.content },
        )

        // Le fait Android.
        val android = app["android"]!!.jsonObject
        assertEquals("demo.l7.android", android["namespace"]!!.jsonPrimitive.content)
        assertEquals("demo.l7.android", android["applicationId"]!!.jsonPrimitive.content)
        assertEquals(34, android["compileSdk"]!!.jsonPrimitive.int)
        assertEquals(24, android["minSdk"]!!.jsonPrimitive.int)
        assertEquals(34, android["targetSdk"]!!.jsonPrimitive.int)
        assertTrue(
            Files.isRegularFile(Path.of(android["platformJar"]!!.jsonPrimitive.content)),
            "android.jar de la plateforme 34 attendu",
        )
        assertEquals(
            fixture.resolve("src/main/AndroidManifest.xml").toString(),
            android["manifest"]!!.jsonObject["source"]!!.jsonPrimitive.content,
        )
        assertEquals(
            listOf(fixture.resolve("src/main/res").toString()),
            android["resourceDirs"]!!.jsonArray.map { it.jsonPrimitive.content },
        )

        // La dépendance AAR arrive DÉCOMPRESSÉE : classes.jar, R.txt, res/.
        val compile = app["dependencies"]!!.jsonObject["compile"]!!.jsonArray
        assertTrue(compile.isNotEmpty(), "le classpath de la variante debug devait être résolu")
        val core = compile.first {
            it.jsonObject["coordinate"]?.jsonPrimitive?.content == "androidx.core:core:1.13.1"
        }.jsonObject
        assertEquals("aar-exploded", core["kind"]!!.jsonPrimitive.content)
        val classes = core["classes"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue(classes.isNotEmpty(), "classes.jar attendu dans l'AAR décompressé")
        assertTrue(
            classes.all { Files.isRegularFile(Path.of(it)) },
            "les jars de classes devaient exister : $classes",
        )
        assertTrue(Files.isRegularFile(Path.of(core["rTxt"]!!.jsonPrimitive.content)), "R.txt attendu")
        assertTrue(Files.isDirectory(Path.of(core["resDir"]!!.jsonPrimitive.content)), "res/ attendu")

        // Les racines du source set main : java + res (le layout).
        val main = app["sourceSets"]!!.jsonArray
            .first { it.jsonObject["name"]!!.jsonPrimitive.content == "main" }.jsonObject
        assertEquals(
            listOf(fixture.resolve("src/main/java").toString()),
            main["javaRoots"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf(fixture.resolve("src/main/res").toString()),
            main["resourceRoots"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }

    /** Écrit la fixture : AGP 8.5.2, compileSdk 34, namespace fixe, un layout. */
    private fun ecrireFixture(racine: Path) {
        Files.writeString(
            racine.resolve("settings.gradle.kts"),
            """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }

            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories {
                    google()
                    mavenCentral()
                }
            }

            rootProject.name = "app"
            """.trimIndent() + "\n",
        )
        Files.writeString(
            racine.resolve("build.gradle.kts"),
            """
            plugins {
                id("com.android.application") version "8.5.2"
            }

            android {
                namespace = "demo.l7.android"
                compileSdk = 34

                defaultConfig {
                    applicationId = "demo.l7.android"
                    minSdk = 24
                    targetSdk = 34
                    versionCode = 1
                    versionName = "1.0"
                }
            }

            dependencies {
                implementation("androidx.core:core:1.13.1")
            }
            """.trimIndent() + "\n",
        )
        Files.writeString(racine.resolve("gradle.properties"), "android.useAndroidX=true\n")
        Files.createDirectories(racine.resolve("src/main/java/demo"))
        Files.writeString(
            racine.resolve("src/main/java/demo/MainActivity.java"),
            "package demo;\n\npublic class MainActivity extends android.app.Activity {\n}\n",
        )
        Files.writeString(
            racine.resolve("src/main/AndroidManifest.xml"),
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" />\n",
        )
        Files.createDirectories(racine.resolve("src/main/res/layout"))
        Files.writeString(
            racine.resolve("src/main/res/layout/activity_main.xml"),
            """
            <?xml version="1.0" encoding="utf-8"?>
            <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:orientation="vertical" />
            """.trimIndent() + "\n",
        )
    }
}
