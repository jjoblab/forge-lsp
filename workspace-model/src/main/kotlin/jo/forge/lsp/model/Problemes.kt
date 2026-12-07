package jo.forge.lsp.model

/**
 * Gravités et problèmes de lecture/validation du modèle (ADR 0003).
 */

/** Gravité d'un problème rencontré à la lecture du modèle. */
public enum class Severity {
    /** Le fichier est refusé : le modèle ne peut pas être consommé. */
    ERROR,

    /** Le fichier est accepté, mais un point mérite d'être signalé. */
    WARNING,

    /** Information : champs inconnus ignorés, éléments réservés… */
    NOTE,
}

/** Un problème localisé du modèle : gravité, pointeur JSON, message. */
public data class ValidationProblem(
    public val severity: Severity,
    /** Pointeur JSON vers l'élément fautif (ex. `/modules/2/dir`). */
    public val pointer: String,
    public val message: String,
)

/**
 * Les messages de validation, en français (ADR 0003 : la langue vit ICI,
 * les règles n'en dépendent pas ; l'anglais pourra s'ajouter).
 */
internal object Messages {
    fun malformedJson(cause: String): String = "JSON malformé : $cause"

    fun missingField(field: String): String = "champ obligatoire « $field » absent"

    fun expectedType(field: String, expected: String, received: String): String =
        "« $field » : $expected attendu, ${received.replaceFirstChar { it.uppercase() }} reçu"

    fun unknownField(field: String): String =
        "champ inconnu « $field » ignoré (compatibilité ascendante)"

    fun malformedVersion(value: String): String =
        "« schemaVersion » : version semver attendue (ex. 1.0.0), « $value » reçu"

    fun unknownFamily(value: String, family: String): String =
        "version de schéma « $value » non prise en charge : ce lecteur comprend la famille $family"

    fun unknownModuleKind(value: String): String =
        "« kind » : nature inconnue « $value » (attendues : ${ModuleKind.all.joinToString(", ") { it.json }})"

    fun unknownSeverity(value: String): String =
        "« severity » : gravité inconnue « $value » (attendues : info, warning, error)"

    fun unknownDependencyKind(value: String): String =
        "« kind » : nature de dépendance inconnue « $value » (attendues : jar, aar-exploded)"

    fun relativePath(value: String): String =
        "chemin relatif « $value » : un chemin absolu (commençant par « / ») est attendu"

    fun backslashInPath(value: String): String =
        "antislash dans « $value » : le séparateur de chemin est « / »"

    fun pathTraversal(value: String): String =
        "segment « .. » dans « $value » : aucune traversée de répertoire autorisée"

    fun emptyPathSegment(value: String): String =
        "segment vide dans « $value » (double « / »)"

    fun invalidModuleId(value: String): String =
        "« id » : chemin de module invalide « $value » (attendu : « :nom » ou « :a:b », sans « / » ni espace)"

    fun duplicateModuleId(value: String): String = "id de module dupliqué « $value »"

    fun duplicateSourceSet(module: String, name: String): String =
        "source set dupliqué « $name » dans le module $module"

    fun unknownSourceSetDependency(module: String, sourceSet: String, target: String): String =
        "« dependsOn » : le source set « $target » n'existe pas dans le module $module (connus : $sourceSet)"

    fun unknownModuleDependency(value: String): String =
        "dépendance vers un module inconnu « $value »"

    fun missingAndroid(kind: String): String =
        "le champ « android » est obligatoire pour la nature $kind"

    fun androidOnNonAndroidKind(): String =
        "le champ « android » décrit un module non-Android ; il sera ignoré"

    fun activeNotInAvailable(active: String, available: String): String =
        "variante active « $active » absente des variantes disponibles [$available]"

    fun invalidSha256(field: String, value: String): String =
        "« $field » : empreinte mal formée « $value » (attendu : sha256:<64 hexadécimaux>)"

    fun invalidDate(value: String): String =
        "« generatedAt » : instant ISO-8601 attendu, « $value » reçu (le champ est sinon ignoré)"

    fun invalidKotlinVersion(field: String, value: String): String =
        "« $field » : version « $value » invalide (attendu : <majeure>.<mineure>, ex. 2.1)"

    fun invalidJvmTarget(value: String): String =
        "« jvmTarget » : numéro attendu, « $value » reçu"

    fun inconsistentSdk(low: String, lowValue: Int, high: String, highValue: Int): String =
        "$low ($lowValue) supérieur à $high ($highValue) — incohérence probable"

    fun dirOutsideRoot(module: String): String =
        "le répertoire du module $module est hors de la racine de l'espace de travail (légitime en build composite)"

    fun aarWithoutClasses(path: String): String =
        "AAR décompressé « $path » sans jar de classes : incomplet pour la compilation"

    fun unknownDiagnosticModule(value: String): String =
        "diagnostic qui cite un module inconnu « $value »"

    fun reservedKind(): String =
        "nature « kotlin-multiplatform » réservée : acceptée, pas encore consommée par les serveurs"

    fun invalidInteger(field: String, value: String): String =
        "« $field » : entier attendu, « $value » reçu"
}
