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
 * Fixture (a) du lot L7 — un projet Java simple : plugin `java`, module
 * unique `:app` (la racine applique le plugin), une dépendance réelle sans
 * transitivité (commons-io 2.16.1). La tâche `forgeLspModel` écrit
 * `.forge/workspace.json` ; le test valide le modèle CHAMP PAR CHAMP, puis
 * l'empreinte des fichiers de build par une DOUBLE implémentation de
 * l'algorithme-contrat (provider-api:BuildFilesHash), puis le fichier ENTIER
 * octet par octet contre le JSON attendu reconstruit avec les chemins réels
 * de la fixture (golden — déterminisme du rédacteur canonique).
 */
class ProjetJavaSimpleTest {

    private lateinit var fixture: Path
    private lateinit var script: Path

    @BeforeTest
    fun preparer() {
        fixture = FixturesGradle.nouvelleFixture("java-simple")
        script = Files.createTempDirectory("forge-lsp-script-java")
    }

    @AfterTest
    fun nettoyer() {
        fixture.toFile().deleteRecursively()
        script.toFile().deleteRecursively()
    }

    @Test
    fun `écrit le modèle canonique d un projet java simple`() {
        ecrireFixture(fixture)
        FixturesGradle.extraireScript(script.resolve("forge-lsp-model.init.gradle"))

        val resultat = FixturesGradle.executer(script.resolve("forge-lsp-model.init.gradle"), fixture)
        assertTrue(resultat.reussit(), "la build devait réussir :\n${resultat.sortie}")

        val modele = FixturesGradle.cheminDuModele(fixture)
        assertTrue(Files.isRegularFile(modele), ".forge/workspace.json devait être écrit")
        val texte = Files.readString(modele)
        val racine = Json.parseToJsonElement(texte).jsonObject

        // --- champ par champ (contrat 1.0.0) ---
        assertEquals("1.0.0", racine["schemaVersion"]!!.jsonPrimitive.content)
        val generateur = racine["generator"]!!.jsonObject
        assertEquals("forge-lsp-gradle-init", generateur["name"]!!.jsonPrimitive.content)
        assertEquals("0.1.0", generateur["version"]!!.jsonPrimitive.content)
        assertEquals("gradle", generateur["buildTool"]!!.jsonPrimitive.content)
        assertEquals(FixturesGradle.versionGradle(), generateur["buildToolVersion"]!!.jsonPrimitive.content)
        assertEquals(fixture.toString(), racine["workspaceRoot"]!!.jsonPrimitive.content)
        assertEquals(
            empreinteAttendue(fixture),
            racine["freshness"]!!.jsonObject["buildFilesHash"]!!.jsonPrimitive.content,
            "l'empreinte des fichiers de build devait être celle de la double implémentation",
        )
        assertEquals(
            FixturesGradle.versionMajeureDuJdk(),
            racine["jdk"]!!.jsonObject["release"]!!.jsonPrimitive.int,
        )

        val modules = racine["modules"]!!.jsonArray
        assertEquals(1, modules.size)
        val app = modules[0].jsonObject
        assertEquals(":app", app["id"]!!.jsonPrimitive.content)
        assertEquals(fixture.toString(), app["dir"]!!.jsonPrimitive.content)
        assertEquals("java-library", app["kind"]!!.jsonPrimitive.content)
        val langage = app["language"]!!.jsonObject
        assertEquals(FixturesGradle.versionMajeureDuJdk(), langage["javaRelease"]!!.jsonPrimitive.int)

        val sourceSets = app["sourceSets"]!!.jsonArray
        assertEquals(2, sourceSets.size)
        val main = sourceSets[0].jsonObject
        assertEquals("main", main["name"]!!.jsonPrimitive.content)
        assertEquals(
            listOf(fixture.resolve("src/main/java").toString()),
            main["javaRoots"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("main"),
            sourceSets[1].jsonObject["dependsOn"]!!.jsonArray.map { it.jsonPrimitive.content },
        )

        val compile = app["dependencies"]!!.jsonObject["compile"]!!.jsonArray
        assertEquals(1, compile.size)
        val entree = compile[0].jsonObject
        assertEquals("commons-io:commons-io:2.16.1", entree["coordinate"]!!.jsonPrimitive.content)
        assertEquals("jar", entree["kind"]!!.jsonPrimitive.content)
        assertTrue(
            Files.isRegularFile(Path.of(entree["path"]!!.jsonPrimitive.content)),
            "le chemin du jar devait exister",
        )
        assertEquals(null, racine["diagnostics"])

        // --- golden octet/octet : le JSON attendu, reconstruit ---
        val jar = FixturesGradle.artefactDuCache("commons-io", "commons-io", "2.16.1", "commons-io-2.16.1.jar")
        val attendu = """{
  "schemaVersion": "1.0.0",
  "generator": {
    "name": "forge-lsp-gradle-init",
    "version": "0.1.0",
    "buildTool": "gradle",
    "buildToolVersion": "${FixturesGradle.versionGradle()}"
  },
  "workspaceRoot": "$fixture",
  "freshness": {
    "buildFilesHash": "${empreinteAttendue(fixture)}"
  },
  "jdk": {
    "release": ${FixturesGradle.versionMajeureDuJdk()}
  },
  "modules": [
    {
      "id": ":app",
      "dir": "$fixture",
      "kind": "java-library",
      "language": {
        "javaRelease": ${FixturesGradle.versionMajeureDuJdk()}
      },
      "sourceSets": [
        {
          "name": "main",
          "javaRoots": [
            "$fixture/src/main/java"
          ],
          "kotlinRoots": [],
          "resourceRoots": [],
          "generatedRoots": [],
          "dependsOn": []
        },
        {
          "name": "test",
          "javaRoots": [
            "$fixture/src/test/java"
          ],
          "kotlinRoots": [],
          "resourceRoots": [],
          "generatedRoots": [],
          "dependsOn": [
            "main"
          ]
        }
      ],
      "dependencies": {
        "compile": [
          {
            "path": "$jar",
            "kind": "jar",
            "coordinate": "commons-io:commons-io:2.16.1",
            "classes": []
          }
        ],
        "test": [
          {
            "path": "$jar",
            "kind": "jar",
            "coordinate": "commons-io:commons-io:2.16.1",
            "classes": []
          }
        ],
        "modules": [],
        "annotationProcessors": [],
        "kspProcessors": []
      },
      "compilerPlugins": []
    }
  ]
}
"""
        assertTrue(
            attendu.toByteArray(Charsets.UTF_8).contentEquals(Files.readAllBytes(modele)),
            "le modèle devait être OCTET PAR OCTET le JSON canonique attendu ;\n--- attendu ---\n$attendu\n--- obtenu ---\n$texte",
        )
    }

    /** Écrit la fixture : mono-projet nommé « app », plugin java, commons-io. */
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
            """
            package demo;

            public class Demo {
                public static void main(String[] args) {
                    org.apache.commons.io.IOUtils.closeQuietly(System.out);
                }
            }
            """.trimIndent() + "\n",
        )
        Files.createDirectories(racine.resolve("src/test/java/demo"))
        Files.writeString(
            racine.resolve("src/test/java/demo/DemoTest.java"),
            """
            package demo;

            public class DemoTest {
                public void rien() {
                    assert true;
                }
            }
            """.trimIndent() + "\n",
        )
    }

    /**
     * La DOUBLE implémentation de l'algorithme-contrat (provider-api:
     * BuildFilesHash) : fichiers de build existants triés par chemin relatif,
     * ligne « chemin » puis ligne « sha256:<hex> », SHA-256 du tout,
     * préfixe « sha256: ». Null si aucun fichier (champ omis).
     */
    private fun empreinteAttendue(racine: Path): String? {
        val fichiers = listOf(
            "settings.gradle.kts", "settings.gradle",
            "build.gradle.kts", "build.gradle",
            "gradle.properties",
            "gradle/libs.versions.toml",
        ).map { racine.resolve(it) }
            .filter { Files.isRegularFile(it) }
            .distinct()
            .sortedBy { racine.relativize(it).toString() }
        if (fichiers.isEmpty()) return null
        val texte = StringBuilder()
        for (fichier in fichiers) {
            texte.append(racine.relativize(fichier).toString().replace('\\', '/')).append('\n')
            texte.append("sha256:").append(hexage(Files.readAllBytes(fichier))).append('\n')
        }
        return "sha256:" + hexage(texte.toString().toByteArray(Charsets.UTF_8))
    }

    private fun hexage(octets: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(octets).joinToString("") { "%02x".format(it) }
}
