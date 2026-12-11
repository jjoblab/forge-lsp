// engine-kotlin-k2 — forge-lsp (lot L9, ADR 0011).
//
// L'ORACLE K2 : le compilateur Kotlin VÉRITABLE lancé en SOUS-PROCESSUS,
// la frontière du banc de fidélité (BancFideliteK2Test, lot L6) devenue
// SERVICE (mission §7.4 : « charge à la demande l'analyse du compilateur
// Kotlin, dans un processus séparé, avec budget mémoire »).
//
// Le protocole est le MIROIR du germe ModeProfondK2 de code-lsp
// (lsp-kotlin/moteur, session/ModeProfondK2.kt @ bb5d2c8 — ADR 0124
// option 2 « processus déporté », registre de provenance) :
//     <java> -Xmx<budget>m -cp <jar compilateur>
//         org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
//         -no-stdlib -nowarn [-language-version X.Y] [-jvm-target N]
//         [-Xplugin=<jar> …] -cp <classpath oracle> <fichiers sources>
//
// Le compilateur vit HORS du processus serveur : l'empreinte mémoire de
// l'étage 2 est le budget du sous-processus (interruption propre par
// délai et par annulation — destroyForcibly), jamais le tas du serveur.
package jo.forge.lsp.engine.kotlin.k2

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * Un diagnostic du compilateur K2 — la ligne/colonne 1-BASED du message
 * CLI, sa gravité et son texte. La PROVENANCE « étage 2 » voyage avec
 * (ADR 0011 : jamais une réponse de l'étage 2 ne se fait passer pour une
 * réponse de l'étage 1 — le source LSP porte l'étiquette).
 *
 * @property line la ligne 1-based du diagnostic ;
 * @property column la colonne 1-based ;
 * @property severity la gravité (erreur ou avertissement du compilateur) ;
 * @property message le texte du compilateur.
 */
public data class DiagnosticK2(
    public val line: Int,
    public val column: Int,
    public val severity: GraviteK2,
    public val message: String,
) {
    /** La gravité d'un message du compilateur. */
    public enum class GraviteK2 { ERROR, WARNING }
}

/**
 * Le résultat d'une consultation de l'oracle : des DIAGNOSTICS (le
 * compilateur a tourné — liste vide = fichier sain) ou une INDISPONIBILITÉ
 * (le compilateur n'a PAS tourné : jar absent, délai dépassé, version de
 * langage refusée… — l'étage 1 reste seul, JAMAIS de « zéro erreur »
 * inventé par un échec silencieux).
 */
public sealed interface ResultatK2 {
    /** Le compilateur a tourné : ses diagnostics pour le fichier sauvegardé. */
    public data class Succes(public val diagnostics: List<DiagnosticK2>) : ResultatK2

    /** Le compilateur n'a PAS tourné : la raison, pour l'annonce honnête. */
    public data class Indisponible(public val raison: String) : ResultatK2
}

/**
 * L'oracle K2 en sous-processus (lot L9, ADR 0011).
 *
 * Le jar du compilateur est LOCALISÉ sans jamais l'initialiser dans le
 * processus serveur : l'ancre de classe `org.jetbrains.kotlin.cli.jvm.
 * K2JVMCompiler` est chargée SANS initialisation (`Class.forName(…, false,
 * …)` — on lit son CodeSource, on n'exécute rien du compilateur ici).
 * Le jar voyage dans la distribution (dépendance `runtimeOnly` du module —
 * lib/ du jar lanceur, ADR 0011) ; absent, l'oracle rend [ResultatK2.Indisponible]
 * et le serveur continue en mode limité en LE DISANT.
 */
public open class OracleK2 public constructor() {

    /** Le nom de la classe CLI du compilateur (l'ancre, jamais initialisée). */
    private val ancre = "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler"

    /** Le jar du compilateur, ou null s'il n'est pas au classpath (dégradation honnête). */
    public fun jarCompilateur(): Path? = try {
        val classe = Class.forName(ancre, false, OracleK2::class.java.classLoader)
        val lieu = classe.protectionDomain.codeSource?.location ?: return null
        Path.of(lieu.toURI())
    } catch (_: Throwable) {
        null
    }

    /** La version du compilateur embarqué (manifeste du jar), ou null. */
    public fun versionCompilateur(): String? = try {
        val jar = jarCompilateur() ?: return null
        java.util.zip.ZipFile(jar.toFile()).use { zip ->
            zip.getInputStream(zip.getEntry("META-INF/MANIFEST.MF"))
                ?.bufferedReader()
                ?.readLines()
                ?.firstOrNull { it.startsWith("Implementation-Version:") }
                ?.substringAfter(':')?.trim()
        }
    } catch (_: Throwable) {
        null
    }

    /**
     * Consulte l'oracle : compile les SOURCES (le fichier sauvegardé + les
     * racines de son module et des modules frères — la résolution croisée
     * est EXIGÉE, sinon le compilateur inventerait des erreurs sur des
     * références pourtant valides, ce que l'étage 1 s'interdit) et rend
     * les diagnostics du FICHIER SAUVEGARDÉ seul.
     *
     * @param fichier le fichier sauvegardé (les diagnostics y sont filtrés) ;
     * @param racinesSources les racines sources compilées AVEC lui (module +
     *        frères atteignables) ;
     * @param classpath les jars (dépendances, stdlib, plateforme) ;
     * @param languageVersion la version de langage du MODÈLE (mission §7.4 :
     *        « même version que celle du modèle ») ou null (défaut du compilateur) ;
     * @param jvmTarget la cible JVM du modèle ou null ;
     * @param pluginsJars les jars des plugins compilateur actifs du modèle ;
     * @param options le budget et le délai du sous-processus.
     */
    public open fun diagnostiquer(
        fichier: Path,
        racinesSources: List<Path>,
        classpath: List<Path>,
        languageVersion: String?,
        jvmTarget: String?,
        pluginsJars: List<Path>,
        options: K2Options,
    ): ResultatK2 {
        val jar = jarCompilateur()
            ?: return ResultatK2.Indisponible(
                "jar du compilateur Kotlin absent du classpath du serveur"
            )
        val java = javaExecutable()
            ?: return ResultatK2.Indisponible(
                "exécutable java introuvable (runtime ART sans bin/java — " +
                    "posez la propriété ${PROP_JAVA_HOME} ou JAVA_HOME vers un JDK)"
            )
        // Le contrat -no-stdlib : l'ORACLE fournit la stdlib (le miroir
        // exact du germe ModeProfondK2 — l'ancre du classpath du serveur,
        // déjà présente si l'appelant l'a passée).
        val cpComplet = classpath + ancreStdlib().filterNot { ancre ->
            classpath.any { it.toAbsolutePath().normalize() == ancre.toAbsolutePath().normalize() }
        }
        val commande = construireCommande(
            java, jarsDuCompilateur(jar), fichier, racinesSources, cpComplet,
            languageVersion, jvmTarget, pluginsJars, options,
        )
        return executer(commande, fichier, options)
    }

    /**
     * La commande du sous-processus (PURE — testée unitairement) : le
     * budget mémoire est le tas du FILS, jamais celui du serveur.
     */
    public fun construireCommande(
        java: Path,
        jarsCompilateur: List<Path>,
        fichier: Path,
        racinesSources: List<Path>,
        classpath: List<Path>,
        languageVersion: String?,
        jvmTarget: String?,
        pluginsJars: List<Path>,
        options: K2Options,
    ): List<String> {
        val commande = mutableListOf<String>()
        commande += java.toString()
        commande += "-Xmx${options.budgetMemoireMo}m"
        commande += "-cp"
        commande += jarsCompilateur.joinToString(File.pathSeparator) { it.toString() }
        commande += ancre
        commande += "-no-stdlib"
        commande += "-nowarn"
        // Les AVERTISSEMENTS sont coupés (-nowarn) : l'étage 2 fait
        // autorité sur les ERREURS ; les avertissements du compilateur
        // complet relèvent du build, pas de la frappe. (Le parseur des
        // sorties garde le mot-clé « warning » pour l'avenir.)
        languageVersion?.let { commande += "-language-version=$it" }
        jvmTarget?.let { commande += "-jvm-target=$it" }
        for (plugin in pluginsJars) commande += "-Xplugin=$plugin"
        if (classpath.isNotEmpty()) {
            commande += "-cp"
            commande += classpath.joinToString(File.pathSeparator) { it.toString() }
        }
        // Le fichier sauvegardé D'ABORD (l'ordre des sources importe peu
        // au compilateur — il importe au LECTEUR de la commande).
        commande += fichier.toString()
        for (racine in racinesSources) commande += racine.toString()
        return commande
    }

    /** L'ancre kotlin-stdlib du classpath du serveur (jamais initialisée). */
    private fun ancreStdlib(): List<Path> = try {
        val classe = Class.forName(
            "kotlin.jvm.internal.Intrinsics", false, OracleK2::class.java.classLoader,
        )
        listOf(Path.of(classe.protectionDomain.codeSource.location.toURI()))
    } catch (_: Throwable) {
        emptyList()
    }

    /**
     * L'exécutable `java` du sous-processus (v0.1.5 — le rapport
     * d'appareil du 2026-12-11 : l'hôte EMBARQUÉ tourne sur ART, son
     * `java.home` est l'apex `/apex/com.android.art` SANS `bin/java` —
     * l'oracle y rendait « lancement impossible » à CHAQUE consultation).
     * L'ordre de priorité :
     *  1. la propriété système `forge.lsp.java.home` (l'hôte in-process
     *     la pose — JoIDE y met le JDK du terminal) ;
     *  2. la variable d'environnement `JAVA_HOME` (le lanceur CLI) ;
     *  3. le runtime courant (`java.home` — le régime d'avant).
     * Null quand AUCUN candidat n'a de `bin/java` exécutable (la
     * dégradation honnête le DIT, jamais un crash).
     */
    public fun javaExecutable(): Path? = javaExecutable(
        propriete = System.getProperty(PROP_JAVA_HOME),
        javaHomeEnv = System.getenv("JAVA_HOME"),
        javaHomeSystem = System.getProperty("java.home"),
    )

    /** La résolution PURE (testée) : la propriété PRIME, puis l'env, puis le runtime. */
    internal fun javaExecutable(
        propriete: String?,
        javaHomeEnv: String?,
        javaHomeSystem: String?,
    ): Path? {
        for (maison in listOfNotNull(propriete?.takeIf { it.isNotBlank() }, javaHomeEnv?.takeIf { it.isNotBlank() })) {
            runCatching { Path.of(maison).resolve("bin").resolve(executableJava()) }.getOrNull()
                ?.takeIf { Files.isRegularFile(it) }
                ?.let { return it }
        }
        return javaHomeSystem?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Path.of(it, "bin", executableJava()) }.getOrNull() }
            ?.takeIf { Files.isRegularFile(it) }
    }

    /** `java` sur cet hôte (`java.exe` sur Windows — la seule divergence). */
    private fun executableJava(): String =
        if (System.getProperty("os.name", "").lowercase().contains("windows")) "java.exe" else "java"

    public companion object {
        /** La propriété système du home JDK explicite (l'hôte embarqué la pose) — miroir de [jo.forge.lsp.core.ServerOptions.PROP_JAVA_HOME]. */
        public const val PROP_JAVA_HOME: String = jo.forge.lsp.core.ServerOptions.PROP_JAVA_HOME
    }

    /**
     * Les jars qui font tourner le COMPILATEUR (le sous-processus) :
     * l'embarqué n'est pas autonome — sa POM porte stdlib, script-runtime,
     * reflect, daemon et coroutines.
     *
     * Deux mondes, deux chemins (ADR 0011) :
     * - lancement par CLASSPATH (tests, `-cp …`) : `java.class.path` porte
     *   DÉJÀ la fermeture transitive — le TOUT passe (le motif du banc de
     *   fidélité L6) ;
     * - lancement par JAR (`java -jar lanceur.jar`, la distribution) : la
     *   propriété ne porte que le lanceur — les compagnons vivent AVEC le
     *   compilateur dans lib/ (le Class-Path du manifeste les y a posés) :
     *   tous les jars de son répertoire passent.
     */
    public fun jarsDuCompilateur(jar: Path): List<Path> {
        val cpSysteme = System.getProperty("java.class.path") ?: ""
        val elements = cpSysteme.split(File.pathSeparator).mapNotNull { element ->
            runCatching { Path.of(element).toAbsolutePath().normalize() }.getOrNull()
        }
        if (elements.contains(jar.toAbsolutePath().normalize())) return elements
        return jar.parent?.toFile()?.listFiles { f -> f.isFile && f.name.endsWith(".jar") }
            ?.map { it.toPath() }
            ?.sortedBy { it.fileName.toString() }
            ?: listOf(jar)
    }

    /**
     * Exécute le sous-processus et relève les diagnostics du fichier
     * sauvegardé : interruption propre par délai (destroyForcibly) et par
     * annulation (le fil appelant est interrompu — la sauvegarde suivante
     * a précédé).
     */
    private fun executer(commande: List<String>, fichier: Path, options: K2Options): ResultatK2 {
        val processus = try {
            ProcessBuilder(commande).redirectErrorStream(true).start()
        } catch (e: Exception) {
            return ResultatK2.Indisponible("lancement impossible : ${e.message}")
        }
        val sortie = StringBuilder()
        val lecteur = Thread({
            try {
                sortie.append(processus.inputStream.bufferedReader().readText())
            } catch (_: Throwable) {
                // Le flux meurt avec le processus : la sortie déjà lue tient.
            }
        }, "forge-lsp-k2-lecture")
        lecteur.isDaemon = true
        lecteur.start()
        return try {
            processus.onExit().get(options.delaiExpirationSecondes, TimeUnit.SECONDS)
            lecteur.join(2_000)
            relever(sortie.toString(), processus.exitValue(), fichier)
        } catch (_: java.util.concurrent.TimeoutException) {
            processus.destroyForcibly()
            ResultatK2.Indisponible(
                "délai dépassé (${options.delaiExpirationSecondes} s) — sous-processus interrompu"
            )
        } catch (_: InterruptedException) {
            processus.destroyForcibly()
            ResultatK2.Indisponible("interrompu (sauvegarde suivante ou arrêt du serveur)")
        }
    }

    /** Le motif d'un message de diagnostic du compilateur (chemin:ligne:colonne). */
    private val motifDiagnostic: Pattern =
        Pattern.compile("^(.*?):(\\d+):(\\d+): (error|warning): (.*)$")

    /**
     * Relève les diagnostics du FICHIER SEUL dans la sortie du compilateur
     * (les racines frères compilées avec lui émettent les leurs — filtrés).
     * Zéro diagnostic relevé + code de sortie non nul = le compilateur
     * N'A PAS tourné correctement (version de langage refusée…) :
     * [ResultatK2.Indisponible], jamais un « sain » inventé.
     */
    public fun relever(sortie: String, codeSortie: Int, fichier: Path): ResultatK2 {
        val cible = fichier.toAbsolutePath().normalize().toString()
        val diagnostics = mutableListOf<DiagnosticK2>()
        var erreurCli: String? = null
        // Les diagnostics des AUTRES fichiers (frères compilés avec le
        // fichier) : leur présence prouve que le compilateur A TOURNÉ —
        // le code de sortie non nul d'une compilation en échec ailleurs
        // n'est PAS une indisponibilité.
        var diagnosticsAutres = 0
        for (ligne in sortie.lineSequence()) {
            val accouplement = motifDiagnostic.matcher(ligne)
            if (accouplement.matches()) {
                val cheminAccuse = accouplement.group(1)?.let {
                    runCatching { Path.of(it).toAbsolutePath().normalize().toString() }.getOrNull()
                }
                if (cheminAccuse != cible) diagnosticsAutres++
                if (cheminAccuse == cible) {
                    val numero = accouplement.group(2)?.toIntOrNull() ?: continue
                    val colonne = accouplement.group(3)?.toIntOrNull() ?: continue
                    val gravite = when (accouplement.group(4)) {
                        "error" -> DiagnosticK2.GraviteK2.ERROR
                        else -> DiagnosticK2.GraviteK2.WARNING
                    }
                    diagnostics += DiagnosticK2(
                        line = numero,
                        column = colonne,
                        severity = gravite,
                        message = accouplement.group(5) ?: "",
                    )
                }
            } else if (erreurCli == null &&
                (ligne.startsWith("error:") || ligne.startsWith("exception:"))
            ) {
                // Une erreur du CLI (pas du fichier) : version refusée,
                // plugin introuvable, exception interne… — le compilateur
                // n'a pas tourné.
                erreurCli = ligne.removePrefix("error:").removePrefix("exception:").trim()
            }
        }
        return when {
            diagnostics.isNotEmpty() -> ResultatK2.Succes(diagnostics)
            codeSortie == 0 || diagnosticsAutres > 0 -> ResultatK2.Succes(emptyList())
            else -> ResultatK2.Indisponible(
                erreurCli?.let { "le compilateur a refusé la configuration : $it" }
                    ?: "le compilateur a échoué (code $codeSortie) sans diagnostic"
            )
        }
    }
}
