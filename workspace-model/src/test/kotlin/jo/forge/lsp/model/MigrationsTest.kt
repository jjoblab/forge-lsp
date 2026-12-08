package jo.forge.lsp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Le versionnement du contrat (prompt §5.1) : semver, famille 1 acceptée,
 * toute autre famille rejetée clairement, migrations en chaîne le jour venu.
 */
class MigrationsTest {

    @Test
    fun `décomposition semver`() {
        assertEquals(Triple(1, 0, 0), ContractVersion.parse("1.0.0"))
        assertEquals(Triple(1, 12, 3), ContractVersion.parse("1.12.3"))
        assertEquals(null, ContractVersion.parse("1.0"))
        assertEquals(null, ContractVersion.parse("un-deux-trois"))
        assertEquals(null, ContractVersion.parse("1.0.0-beta"))
    }

    @Test
    fun `la famille 1 est acceptée, les autres non`() {
        assertTrue(ContractVersion.isFamilyAccepted("1.0.0"))
        assertTrue(ContractVersion.isFamilyAccepted("1.99.99"))
        assertFalse(ContractVersion.isFamilyAccepted("2.0.0"))
        assertFalse(ContractVersion.isFamilyAccepted("0.9.0"))
        assertFalse(ContractVersion.isFamilyAccepted("nimporte"))
    }

    @Test
    fun `migration inutile au sein de la famille 1`() {
        val racine = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[]}"""
        ) as kotlinx.serialization.json.JsonObject
        val resultat = ContractVersion.migrateIfNeeded(racine)
        assertTrue(resultat is MigrationResult.Unchanged, "aucune migration attendue : $resultat")
    }

    @Test
    fun `famille inconnue refusée avec raison`() {
        val racine = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"schemaVersion":"3.2.1","workspaceRoot":"/x","modules":[]}"""
        ) as kotlinx.serialization.json.JsonObject
        val resultat = ContractVersion.migrateIfNeeded(racine)
        assertTrue(resultat is MigrationResult.Error, "une erreur est attendue : $resultat")
        assertTrue("famille 3.x non prise en charge" in (resultat as MigrationResult.Error).reason)
    }

    @Test
    fun `version absente refusée`() {
        val racine = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"workspaceRoot":"/x","modules":[]}"""
        ) as kotlinx.serialization.json.JsonObject
        assertTrue(ContractVersion.migrateIfNeeded(racine) is MigrationResult.Error)
    }
}
