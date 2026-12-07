package jo.forge.lsp.model

/**
 * Types du modèle d'espace de travail (contrat 1.x, ADR 0002/0003).
 *
 * Ces types sont des **faits** produits par un outil de build (Forge, le
 * script Gradle, la main de l'utilisateur) : chemins, versions, drapeaux.
 * Jamais de commandes à exécuter. Les listes gardent l'ordre lu ; c'est le
 * [ModelWriter] qui garantit le tri déterministe à l'écriture.
 */

/** Nature d'un module (champ `kind`). */
public enum class ModuleKind(public val json: String) {
    /** Bibliothèque Java pure (plugin Gradle `java-library`). */
    JAVA_LIBRARY("java-library"),
    /** Module Kotlin JVM. */
    KOTLIN_JVM("kotlin-jvm"),
    /** Application Android. */
    ANDROID_APPLICATION("android-application"),
    /** Bibliothèque Android. */
    ANDROID_LIBRARY("android-library"),
    /** Réservé : accepté à la lecture (NOTE), pas encore consommé. */
    KOTLIN_MULTIPLATFORM("kotlin-multiplatform");

    public companion object {
        /** Toutes les natures connues, dans l'ordre du schéma. */
        public val all: List<ModuleKind> = entries

        /** Cherche une nature par sa valeur JSON ; null si inconnue. */
        public fun fromJson(value: String): ModuleKind? =
            entries.firstOrNull { it.json == value }
    }
}

/** Nature d'une entrée de classpath (champ `dependencies.*[].kind`). */
public enum class DependencyKind(public val json: String) {
    /** Un jar classpath direct. */
    JAR("jar"),
    /** Un AAR décompressé : les classes sont dans `classes`. */
    AAR_EXPLODED("aar-exploded");

    public companion object {
        /** Cherche une nature par sa valeur JSON ; null si inconnue. */
        public fun fromJson(value: String): DependencyKind? =
            entries.firstOrNull { it.json == value }
    }
}

/** Gravité d'un diagnostic émis par le générateur du modèle. */
public enum class ModelDiagnosticSeverity(public val json: String) {
    INFO("info"),
    WARNING("warning"),
    ERROR("error");

    public companion object {
        /** Cherche une gravité par sa valeur JSON ; null si inconnue. */
        public fun fromJson(value: String): ModelDiagnosticSeverity? =
            entries.firstOrNull { it.json == value }
    }
}

/** Qui a produit le fichier de modèle (à des fins de diagnostic). */
public data class GeneratorInfo(
    public val name: String,
    public val version: String,
    public val buildTool: String? = null,
    public val buildToolVersion: String? = null,
)

/** Empreintes de fraîcheur du modèle. */
public data class FreshnessInfo(
    public val modelHash: String? = null,
    public val buildFilesHash: String? = null,
)

/** JDK utilisé pour la compilation de l'espace de travail. */
public data class JdkInfo(
    public val release: Int? = null,
    public val home: String? = null,
)

/** Variante active d'un module (une seule détaillée). */
public data class VariantInfo(
    public val active: String,
    public val available: List<String> = emptyList(),
)

/** Réglages Kotlin du module. */
public data class KotlinLanguageInfo(
    public val languageVersion: String? = null,
    public val apiVersion: String? = null,
    public val jvmTarget: String? = null,
    /** Ordre conservé tel quel : l'ordre des arguments libres est signifiant. */
    public val freeCompilerArgs: List<String> = emptyList(),
)

/** Réglages de langage du module. */
public data class LanguageInfo(
    public val javaRelease: Int? = null,
    public val kotlin: KotlinLanguageInfo? = null,
)

/** Racine de code généré (ksp, buildconfig, viewbinding…). */
public data class GeneratedRoot(
    public val path: String,
    public val origin: String,
    public val language: String? = null,
)

/** Ensemble de sources d'un module (main, test…). */
public data class SourceSetEntry(
    public val name: String,
    public val javaRoots: List<String> = emptyList(),
    public val kotlinRoots: List<String> = emptyList(),
    public val resourceRoots: List<String> = emptyList(),
    public val generatedRoots: List<GeneratedRoot> = emptyList(),
    /** Autres source sets du MÊME module dont celui-ci dépend. */
    public val dependsOn: List<String> = emptyList(),
)

/** Entrée de classpath (jar direct ou AAR décompressé). */
public data class DependencyEntry(
    public val path: String,
    public val kind: DependencyKind,
    public val coordinate: String? = null,
    public val sources: String? = null,
    /** Pour [DependencyKind.AAR_EXPLODED] : les jars de classes. */
    public val classes: List<String> = emptyList(),
    public val rTxt: String? = null,
    public val resDir: String? = null,
    public val manifest: String? = null,
)

/** Dépendance vers un autre module du modèle. */
public data class ModuleDependency(
    public val module: String,
    public val scope: String? = null,
)

/** Classpaths et relations d'un module. */
public data class ModuleDependencies(
    public val compile: List<DependencyEntry> = emptyList(),
    public val test: List<DependencyEntry> = emptyList(),
    public val modules: List<ModuleDependency> = emptyList(),
    public val annotationProcessors: List<String> = emptyList(),
    public val kspProcessors: List<String> = emptyList(),
)

/** Plugin compilateur actif (compose, serialization, parcelize…). */
public data class CompilerPlugin(
    public val id: String,
    public val jar: String,
    public val options: List<String> = emptyList(),
)

/** Manifeste Android : source et fusionné. */
public data class ManifestInfo(
    public val source: String? = null,
    public val merged: String? = null,
)

/** Fonctionnalités de build Android (null = inconnu, pas « faux »). */
public data class BuildFeatures(
    public val viewBinding: Boolean? = null,
    public val compose: Boolean? = null,
    public val buildConfig: Boolean? = null,
    public val dataBinding: Boolean? = null,
)

/** Fait Android d'un module. */
public data class AndroidInfo(
    public val namespace: String,
    public val applicationId: String? = null,
    public val compileSdk: Int? = null,
    public val minSdk: Int? = null,
    public val targetSdk: Int? = null,
    public val platformJar: String? = null,
    public val manifest: ManifestInfo? = null,
    public val resourceDirs: List<String> = emptyList(),
    public val generatedResourceDirs: List<String> = emptyList(),
    public val assetDirs: List<String> = emptyList(),
    public val buildFeatures: BuildFeatures? = null,
    public val rClassJar: String? = null,
)

/** Un module de l'espace de travail. */
public data class WorkspaceModule(
    public val id: String,
    public val dir: String,
    public val kind: ModuleKind,
    public val variant: VariantInfo? = null,
    public val language: LanguageInfo? = null,
    public val sourceSets: List<SourceSetEntry> = emptyList(),
    public val dependencies: ModuleDependencies? = null,
    public val compilerPlugins: List<CompilerPlugin> = emptyList(),
    public val android: AndroidInfo? = null,
)

/** Message émis par le générateur du modèle (dégradation honnête). */
public data class ModelDiagnostic(
    public val severity: ModelDiagnosticSeverity,
    public val module: String? = null,
    public val message: String,
)

/** Le modèle d'espace de travail complet (contrat 1.x). */
public data class WorkspaceModel(
    public val schemaVersion: String,
    public val workspaceRoot: String,
    public val generator: GeneratorInfo? = null,
    public val generatedAt: String? = null,
    public val freshness: FreshnessInfo? = null,
    public val jdk: JdkInfo? = null,
    public val modules: List<WorkspaceModule> = emptyList(),
    public val diagnostics: List<ModelDiagnostic> = emptyList(),
) {
    /** Cherche un module par son id. */
    public fun module(id: String): WorkspaceModule? = modules.firstOrNull { it.id == id }
}
