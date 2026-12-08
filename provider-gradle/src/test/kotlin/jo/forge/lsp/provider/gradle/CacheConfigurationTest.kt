package jo.forge.lsp.provider.gradle

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Fixture (g) du lot L7 — le cache de configuration : la fixture (a) Java
 * simple exécutée avec `--configuration-cache`. La tâche réussit au calcul
 * de l'entrée de cache (stockage) PUIS à sa réutilisation (rejeu) — l'action
 * de la tâche ne capture que le texte du modèle et sa cible (aucun Project,
 * aucun Gradle), le modèle est réécrit à l'identique.
 */
class CacheConfigurationTest {

    private lateinit var fixture: Path
    private lateinit var script: Path

    @BeforeTest
    fun preparer() {
        fixture = FixturesGradle.nouvelleFixture("configuration-cache")
        script = Files.createTempDirectory("forge-lsp-script-cc")
    }

    @AfterTest
    fun nettoyer() {
        fixture.toFile().deleteRecursively()
        script.toFile().deleteRecursively()
    }

    @Test
    fun `la build réussit avec le cache de configuration stocké puis réutilisé`() {
        ecrireFixture(fixture)
        val cheminScript = FixturesGradle.extraireScript(script.resolve("forge-lsp-model.init.gradle"))

        // Premier passage : calcul et STOCKAGE de l'entrée de cache.
        val stockage = FixturesGradle.executer(cheminScript, fixture, "--configuration-cache")
        assertTrue(stockage.reussit(), "la build avec --configuration-cache devait réussir :\n${stockage.sortie}")
        val modele = FixturesGradle.cheminDuModele(fixture)
        assertTrue(Files.isRegularFile(modele), "le modèle devait être écrit")
        val auStockage = Files.readAllBytes(modele)
        assertEqualsModuleApp(auStockage)

        // Second passage : REJEU depuis l'entrée de cache, même modèle.
        Files.deleteIfExists(modele)
        val rejeu = FixturesGradle.executer(cheminScript, fixture, "--configuration-cache")
        assertTrue(rejeu.rejeuDuCache(), "l'entrée de cache devait être réutilisée :\n${rejeu.sortie}")
        assertTrue(rejeu.reussit(), "le rejeu devait réussir :\n${rejeu.sortie}")
        assertTrue(
            auStockage.contentEquals(Files.readAllBytes(modele)),
            "le modèle rejoué depuis le cache devait être identique au stocké",
        )
    }

    /** Le modèle écrit est bien celui du module :app (sanity check minimale). */
    private fun assertEqualsModuleApp(octets: ByteArray) {
        val racine = Json.parseToJsonElement(String(octets, Charsets.UTF_8)).jsonObject
        assertTrue(
            racine["modules"]!!.jsonArray.isNotEmpty(),
            "au moins le module :app attendu",
        )
        assertTrue(
            racine["modules"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content == ":app",
        )
    }

    /** La même fixture que ProjetJavaSimpleTest (plugin java + commons-io). */
    private fun ecrireFixture(racine: Path) {
        Files.writeString(racine.resolve("settings.gradle.kts"), "rootProject.name = \"app\"\n")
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
                implementation("commons-io:commons-io:2.16.1")
            }
            """.trimIndent() + "\n",
        )
        Files.createDirectories(racine.resolve("src/main/java/demo"))
        Files.writeString(
            racine.resolve("src/main/java/demo/Demo.java"),
            "package demo;\n\npublic class Demo {\n    public static void main(String[] args) {\n        org.apache.commons.io.IOUtils.closeQuietly(System.out);\n    }\n}\n",
        )
    }

    /** L'entrée de cache a-t-elle été réutilisée (ligne « Configuration cache entry reused. ») ? */
    private fun FixturesGradle.ResultatGradle.rejeuDuCache(): Boolean =
        sortie.contains("Configuration cache entry reused.")
}
