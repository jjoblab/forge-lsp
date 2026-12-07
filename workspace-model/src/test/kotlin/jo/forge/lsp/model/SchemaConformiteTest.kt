package jo.forge.lsp.model

import com.fasterxml.jackson.databind.ObjectMapper
import com.networknt.schema.JsonSchemaFactory
import com.networknt.schema.SpecVersion
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Conformité des six échantillons au schéma JSON 2020-12 (le contrat que
 * Forge vendore, partie I-B) : si le schéma et la bibliothèque divergeaient,
 * ce test casse — il protège l'accord entre les deux faces du contrat.
 */
class SchemaConformiteTest {

    @Test
    fun `les six échantillons valident le schéma 2020-12`() {
        val fluxSchema = javaClass.classLoader.getResourceAsStream("workspace-model.schema.json")
        assertTrue(fluxSchema != null, "le schéma devrait être une ressource du classpath")
        val schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
            .getSchema(fluxSchema)
        val mapper = ObjectMapper()

        for ((nom, _) in Echantillons.tous()) {
            val fichier = javaClass.classLoader.getResource("echantillons/$nom")
                ?: continue // pas encore régénéré : le test golden le signale
            val erreurs = schema.validate(mapper.readTree(fichier.readText()))
            assertEquals(emptySet(), erreurs, "l'échantillon $nom devrait valider le schéma")
        }
    }

    @Test
    fun `le schéma rejette un chemin relatif et un kind inconnu`() {
        val fluxSchema = javaClass.classLoader.getResourceAsStream("workspace-model.schema.json")!!
        val schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(fluxSchema)
        val mapper = ObjectMapper()

        val relatif = mapper.readTree(
            """{"schemaVersion":"1.0.0","workspaceRoot":"relatif","modules":[]}"""
        )
        assertTrue(schema.validate(relatif).isNotEmpty(), "un workspaceRoot relatif doit échouer au schéma")

        val kindInconnu = mapper.readTree(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[
                {"id":":a","dir":"/x/a","kind":"groovy-script"}]}"""
        )
        assertTrue(schema.validate(kindInconnu).isNotEmpty(), "un kind inconnu doit échouer au schéma")
    }
}
