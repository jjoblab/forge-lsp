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
 * Fixture (e) du lot L7 — le mode hors ligne : la fixture (a) Java simple
 * est résolue une première fois (le cache Gradle se remplit), puis
 * RÉEXÉCUTÉE avec `--offline` : la build réussit et le modèle écrit est le
 * MÊME octet par octet (reproductibilité — AGENTS.md : « builds hors ligne
 * possibles après premier remplissage du cache »).
 */
class ModeleHorsLigneTest {

    private lateinit var fixture: Path
    private lateinit var script: Path

    @BeforeTest
    fun preparer() {
        fixture = FixturesGradle.nouvelleFixture("hors-ligne")
        script = Files.createTempDirectory("forge-lsp-script-offline")
    }

    @AfterTest
    fun nettoyer() {
        fixture.toFile().deleteRecursively()
        script.toFile().deleteRecursively()
    }

    @Test
    fun `le mode hors ligne réussit et réécrit le même modèle`() {
        ecrireFixture(fixture)
        val cheminScript = FixturesGradle.extraireScript(script.resolve("forge-lsp-model.init.gradle"))

        // Premier passage : résolution en ligne, le cache se remplit.
        val premier = FixturesGradle.executer(cheminScript, fixture)
        assertTrue(premier.reussit(), "le premier passage devait réussir :\n${premier.sortie}")
        val modele = FixturesGradle.cheminDuModele(fixture)
        assertTrue(Files.isRegularFile(modele), "le modèle devait être écrit")
        val premierModele = Files.readAllBytes(modele)
        val racine = Json.parseToJsonElement(String(premierModele, Charsets.UTF_8)).jsonObject
        assertEquals("commons-io:commons-io:2.16.1",
            racine["modules"]!!.jsonArray[0].jsonObject["dependencies"]!!.jsonObject
                .get("compile")!!.jsonArray[0].jsonObject["coordinate"]!!.jsonPrimitive.content)

        // Second passage HORS LIGNE : même modèle, octet par octet.
        val second = FixturesGradle.executer(cheminScript, fixture, "--offline")
        assertTrue(second.reussit(), "le passage hors ligne devait réussir :\n${second.sortie}")
        assertTrue(
            premierModele.contentEquals(Files.readAllBytes(modele)),
            "le modèle hors ligne devait être IDENTIQUE octet par octet au premier",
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
}
