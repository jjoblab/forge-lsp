package jo.forge.lsp.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Versioning of the `workspace-model` contract (mission prompt §5.1):
 * - `schemaVersion` is semver; family (major) 1 is the first published one;
 * - within a family, any higher minor/patch is ACCEPTED (forward
 *   compatibility: unknown fields are ignored);
 * - changing family = breaking change: a documented migration is required.
 *
 * Future migrations register in [MIGRATIONS]; each transformation receives
 * the already-parsed root object and returns the root object of the next
 * version. No migration exists today (family 1 is the inaugural one).
 */
public object ContractVersion {

    /** The version family understood by this library. */
    public const val EXPECTED_FAMILY: Int = 1

    /** The first published version of the contract. */
    public const val INITIAL_VERSION: String = "1.0.0"

    /** All known migrations, oldest first. */
    private val MIGRATIONS: List<ModelMigration> = emptyList()

    /** Decomposes a semver string; null when malformed. */
    public fun parse(version: String): Triple<Int, Int, Int>? {
        val parts = version.split(".")
        if (parts.size != 3) return null
        val major = parts[0].toIntOrNull() ?: return null
        val minor = parts[1].toIntOrNull() ?: return null
        val patch = parts[2].toIntOrNull() ?: return null
        if (major < 0 || minor < 0 || patch < 0) return null
        return Triple(major, minor, patch)
    }

    /** True when the version belongs to the understood family (1.x). */
    public fun isFamilyAccepted(version: String): Boolean =
        parse(version)?.first == EXPECTED_FAMILY

    /**
     * Applies the migrations needed to bring a model from its version to
     * the current version of the family. Rejects (error + reason) any
     * out-of-family version — the only case not automatically repairable.
     */
    public fun migrateIfNeeded(root: JsonObject): MigrationResult {
        val version = (root["schemaVersion"] as? JsonPrimitive)?.content
            ?: return MigrationResult.Error("champ schemaVersion absent")
        val decomposed = parse(version)
            ?: return MigrationResult.Error("version « $version » mal formée")
        if (decomposed.first != EXPECTED_FAMILY) {
            return MigrationResult.Error(
                "famille ${decomposed.first}.x non prise en charge (comprise : $EXPECTED_FAMILY.x)")
        }
        // Aucune migration à ce jour : la famille 1 est inaugurale.
        return MigrationResult.Unchanged(root)
    }
}

/** A migration from one contract version to the next, within a family. */
public interface ModelMigration {
    /** Source semver version (e.g. "1.0.0"). */
    public val from: String

    /** Target semver version (e.g. "1.1.0"). */
    public val to: String

    /** Transforms the root object from [from] to [to]. */
    public fun apply(root: JsonObject): JsonObject
}

/** The outcome of a migration attempt. */
public sealed interface MigrationResult {
    /** Nothing to do: the model already is in an understood version. */
    public data class Unchanged(val root: JsonObject) : MigrationResult

    /** The model was transformed (chained migrations). */
    public data class Migrated(val root: JsonObject, val path: List<String>) : MigrationResult

    /** Version not automatically repairable, with the reason. */
    public data class Error(val reason: String) : MigrationResult
}
