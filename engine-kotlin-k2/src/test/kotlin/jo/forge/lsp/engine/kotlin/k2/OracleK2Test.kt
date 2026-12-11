// engine-kotlin-k2 — forge-lsp (lot L9, ADR 0011). Tests de l'ORACLE :
// le compilateur VÉRITABLE en sous-processus — localisation du jar,
// commande PURE, relève des diagnostics (filtre du fichier, échec CLI
// ≠ fichier sain), délai et interruption.
package jo.forge.lsp.engine.kotlin.k2

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

class OracleK2Test {

    /** La racine temporaire des fichiers de test. */
    @org.junit.jupiter.api.io.TempDir
    lateinit var root: Path

    /** L'oracle exige kotlin-compiler-embeddable (runtimeOnly du module). */
    private fun compilerPresent(): Boolean = OracleK2().jarCompilateur() != null

    @Test
    fun `le jar du compilateur est localisé sans l'initialiser`() {
        // runtimeOnly : le jar est AU classpath de test — l'ancre le trouve.
        assumeTrue(compilerPresent(), "kotlin-compiler-embeddable absent du classpath de test")
        val jar = OracleK2().jarCompilateur()!!
        assertTrue(Files.isRegularFile(jar), "l'ancre pointe un fichier : $jar")
        assertTrue(jar.fileName.toString().contains("kotlin-compiler"), "c'est le jar du compilateur")
    }

    @Test
    fun `la commande porte budget, version de langage, classpath et sources`() {
        val oracle = OracleK2()
        val java = Path.of("/usr/bin/java")
        val jar = Path.of("/opt/kotlin-compiler-embeddable-2.2.10.jar")
        val fichier = root.resolve("Meteo.kt")
        val racines = listOf(root.resolve("src"))
        val classpath = listOf(Path.of("/libs/stdlib.jar"), Path.of("/libs/app.jar"))
        val commande = oracle.construireCommande(
            java, listOf(jar), fichier, racines, classpath,
            languageVersion = "2.1", jvmTarget = "17",
            pluginsJars = listOf(Path.of("/plugins/compose.jar")),
            options = K2Options(budgetMemoireMo = 384, delaiExpirationSecondes = 30),
        )
        assertEquals("/usr/bin/java", commande[0])
        assertTrue("-Xmx384m" in commande, "le budget est le tas du FILS")
        assertTrue("-no-stdlib" in commande)
        assertTrue("-language-version=2.1" in commande, "la version du MODÈLE traverse")
        assertTrue("-jvm-target=17" in commande)
        assertTrue("-Xplugin=/plugins/compose.jar" in commande, "les plugins actifs traversent")
        // Deux -cp : le jar du compilateur, puis le classpath de l'oracle.
        val cpCompilateur = commande.indexOf("-cp")
        assertEquals(jar.toString(), commande[cpCompilateur + 1])
        val cpOracle = commande.subList(cpCompilateur + 1, commande.size)
            .indexOf("-cp") + cpCompilateur + 1
        assertEquals(
            "/libs/stdlib.jar${File.pathSeparator}/libs/app.jar",
            commande[cpOracle + 1],
        )
        val positionFichier = commande.indexOf(fichier.toString())
        assertTrue(positionFichier > 0)
        assertEquals(commande.size - 1 - racines.size, positionFichier, "le fichier puis ses racines")
    }

    @Test
    fun `un fichier sain rend une liste vide (pas null)`() {
        assumeTrue(compilerPresent(), "compilateur absent")
        val fichier = root.resolve("Sain.kt")
        Files.writeString(fichier, "package demo\n\nfun sain(): Int = 40 + 2\n")
        val resultat = OracleK2().diagnostiquer(
            fichier, emptyList(), emptyList(),
            languageVersion = null, jvmTarget = null, pluginsJars = emptyList(),
            options = K2Options(budgetMemoireMo = 512, delaiExpirationSecondes = 120),
        )
        assertTrue(resultat is ResultatK2.Succes, "le compilateur a tourné : $resultat")
        assertEquals(emptyList(), (resultat as ResultatK2.Succes).diagnostics)
    }

    @Test
    fun `les erreurs du compilateur portent ligne, colonne et texte`() {
        assumeTrue(compilerPresent(), "compilateur absent")
        val fichier = root.resolve("Cassee.kt")
        Files.writeString(fichier, "package demo\n\nfun cassee(): Int = inconnu\n")
        val resultat = OracleK2().diagnostiquer(
            fichier, emptyList(), emptyList(),
            languageVersion = null, jvmTarget = null, pluginsJars = emptyList(),
            options = K2Options(),
        )
        assertTrue(resultat is ResultatK2.Succes, "le compilateur a tourné : $resultat")
        val diagnostics = (resultat as ResultatK2.Succes).diagnostics
        assertTrue(diagnostics.isNotEmpty(), "unresolved reference relevé")
        val premiere = diagnostics.first()
        assertEquals(3, premiere.line, "ligne 1-based du message CLI")
        assertTrue(premiere.column >= 1)
        assertEquals(DiagnosticK2.GraviteK2.ERROR, premiere.severity)
        assertTrue("inconnu" in premiere.message)
    }

    @Test
    fun `les diagnostics des racines frères sont filtrés au fichier sauvegardé`() {
        assumeTrue(compilerPresent(), "compilateur absent")
        val racine = root.resolve("src")
        Files.createDirectories(racine)
        // Le frère est cassé, le fichier sauvegardé est SAIN : l'oracle ne
        // doit rendre RIEN pour le fichier (les erreurs du frère sont les
        // siennes — la relève filtre).
        Files.writeString(racine.resolve("Frere.kt"), "package demo\n\nval frere = inconnu\n")
        val fichier = root.resolve("src/Moi.kt")
        Files.writeString(fichier, "package demo\n\nval moi: Int = 1\n")
        val resultat = OracleK2().diagnostiquer(
            fichier, listOf(racine), emptyList(),
            languageVersion = null, jvmTarget = null, pluginsJars = emptyList(),
            options = K2Options(),
        )
        assertTrue(resultat is ResultatK2.Succes, "le compilateur a tourné : $resultat")
        assertEquals(emptyList(), (resultat as ResultatK2.Succes).diagnostics)
    }

    @Test
    fun `une version de langage refusée est une INDISPONIBILITÉ, jamais un sain inventé`() {
        assumeTrue(compilerPresent(), "compilateur absent")
        val fichier = root.resolve("Version.kt")
        Files.writeString(fichier, "package demo\n\nval a: Int = 1\n")
        val resultat = OracleK2().diagnostiquer(
            fichier, emptyList(), emptyList(),
            languageVersion = "99.9", jvmTarget = null, pluginsJars = emptyList(),
            options = K2Options(),
        )
        assertTrue(resultat is ResultatK2.Indisponible, "le compilateur a refusé : $resultat")
        assertTrue(
            "99.9" in (resultat as ResultatK2.Indisponible).raison,
            "la raison porte la version refusée",
        )
    }

    @Test
    fun `le délai dépassé interrompt le sous-processus`() {
        assumeTrue(compilerPresent(), "compilateur absent")
        val fichier = root.resolve("Lent.kt")
        Files.writeString(fichier, "package demo\n\nval a: Int = 1\n")
        val debut = System.nanoTime()
        val resultat = OracleK2().diagnostiquer(
            fichier, emptyList(), emptyList(),
            languageVersion = null, jvmTarget = null, pluginsJars = emptyList(),
            // 1 seconde : le démarrage du compilateur (~3 s) ne tient pas.
            options = K2Options(delaiExpirationSecondes = 1),
        )
        val dureeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - debut)
        assertTrue(resultat is ResultatK2.Indisponible, "délai : $resultat")
        assertTrue(dureeMs < 30_000, "l'interruption est PROPRE (attendu ~1 s, mesuré ${dureeMs} ms)")
    }

    @Test
    fun `la relève reconnaît les messages du compilateur ligne par ligne`() {
        val oracle = OracleK2()
        val fichier = root.resolve("Rel.kt").toAbsolutePath().normalize()
        val sortie = listOf(
            "warning: l'applet de ligne de commande se termine",
            "${root.resolve("Autre.kt")}:2:1: error: autre fichier",
            "$fichier:4:9: error: unresolved reference: inconnu",
            "$fichier:7:1: error: type mismatch: inferred type is String but Int was expected",
            "2 errors generated",
        ).joinToString("\n")
        val resultat = oracle.relever(sortie, codeSortie = 1, fichier = fichier)
        assertTrue(resultat is ResultatK2.Succes)
        val diagnostics = (resultat as ResultatK2.Succes).diagnostics
        assertEquals(2, diagnostics.size, "seules les erreurs DU FICHIER comptent")
        assertEquals(4, diagnostics[0].line)
        assertEquals(9, diagnostics[0].column)
        assertTrue(diagnostics[0].message.contains("inconnu"))
        assertEquals(7, diagnostics[1].line)
    }

    @Test
    fun `la version du compilateur embarqué est lisible`() {
        assumeTrue(compilerPresent(), "compilateur absent")
        val version = OracleK2().versionCompilateur()
        assertNotNull(version, "le manifeste du jar porte sa version")
        assertTrue(version.startsWith("2."), "une version 2.x : $version")
    }

    /**
     * Le correctif du rapport d'appareil du 2026-12-11 : l'hôte EMBARQUÉ
     * tourne sur ART — son `java.home` est l'apex `/apex/com.android.art`
     * SANS `bin/java`. La résolution PURE PRIME la propriété
     * `forge.lsp.java.home` (l'hôte in-process la pose), puis `JAVA_HOME`,
     * puis le runtime courant ; un candidat sans `bin/java` est SAUTÉ
     * (jamais un ProcessBuilder mort au lancement).
     */
    @Test
    fun `la propriete forge prime puis l'environnement puis le runtime`() {
        val oracle = OracleK2()
        val jdkTermine = root.resolve("jdk")
        Files.createDirectories(jdkTermine.resolve("bin"))
        Files.createDirectories(root.resolve("jdk-vide/bin"))
        Files.writeString(jdkTermine.resolve("bin").resolve(executableTest()), "#!/bin/sh\n")

        // La propriété PRIME même quand l'env et le runtime existent.
        assertEquals(
            jdkTermine.resolve("bin").resolve(executableTest()),
            oracle.javaExecutable(
                propriete = jdkTermine.toString(),
                javaHomeEnv = root.resolve("jdk-env").toString(),
                javaHomeSystem = root.resolve("jdk-art").toString(),
            ),
            "forge.lsp.java.home prime la résolution",
        )
        // Sans propriété : JAVA_HOME (l'env du lanceur CLI).
        assertEquals(
            jdkTermine.resolve("bin").resolve(executableTest()),
            oracle.javaExecutable(
                propriete = null,
                javaHomeEnv = jdkTermine.toString(),
                javaHomeSystem = root.resolve("jdk-art").toString(),
            ),
            "JAVA_HOME suit la propriété",
        )
        // Un candidat sans bin/java est SAUTÉ honnêtement.
        assertEquals(
            jdkTermine.resolve("bin").resolve(executableTest()),
            oracle.javaExecutable(
                propriete = root.resolve("jdk-vide").toString(),
                javaHomeEnv = jdkTermine.toString(),
                javaHomeSystem = null,
            ),
            "un home sans bin/java est écarté, le suivant sert",
        )
    }

    /** Le nom de l'exécutable attendu sur CE hôte (miroir privé d'OracleK2). */
    private fun executableTest(): String =
        if (System.getProperty("os.name", "").lowercase().contains("windows")) "java.exe" else "java"
}
