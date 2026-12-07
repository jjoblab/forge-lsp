package jo.forge.lsp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Les mauvais fichiers sont rejetés avec des messages CLAIRS et LOCALISÉS
 * (pointeur JSON + explication) — critère d'acceptation du lot L1. Chaque
 * cas documente le message attendu : c'est la spécification visible.
 */
class RejetsClairsTest {

    private fun lire(texte: String): ModelLoadResult = ModelReader.read(texte)

    @Test
    fun `json malformé`() {
        val r = lire("{")
        assertFalse(r.isValid)
        assertTrue(r.errors.size == 1)
        assertTrue(r.errors[0].message.startsWith("JSON malformé"), "message : ${r.errors[0].message}")
        assertEquals("/", r.errors[0].pointer)
    }

    @Test
    fun `schemaVersion absente`() {
        val r = lire("""{"workspaceRoot":"/x","modules":[]}""")
        assertTrue(r.errors.any { it.pointer == "/schemaVersion" && "schemaVersion" in it.message })
    }

    @Test
    fun `famille inconnue`() {
        val r = lire("""{"schemaVersion":"2.0.0","workspaceRoot":"/x","modules":[]}""")
        assertTrue(
            r.errors.any { "famille 1" in it.message && "2.0.0" in it.message },
            "message : ${r.errors.map { it.message }}"
        )
    }

    @Test
    fun `version mal formée`() {
        val r = lire("""{"schemaVersion":"un-point-deux","workspaceRoot":"/x","modules":[]}""")
        assertTrue(r.errors.any { "semver" in it.message })
    }

    @Test
    fun `chemin relatif`() {
        val r = lire("""{"schemaVersion":"1.0.0","workspaceRoot":"MonApp","modules":[]}""")
        assertTrue(r.errors.any { it.pointer == "/workspaceRoot" && "chemin relatif" in it.message })
    }

    @Test
    fun `antislash dans un chemin`() {
        val r = lire("""{"schemaVersion":"1.0.0","workspaceRoot":"C:\\Users\\u","modules":[]}""")
        assertTrue(r.errors.any { "antislash" in it.message })
    }

    @Test
    fun `traversée de répertoire`() {
        val r = lire(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[
                {"id":":a","dir":"/x/a/../b","kind":"java-library"}]}"""
        )
        assertTrue(r.errors.any { it.pointer == "/modules/0/dir" && "« .. »" in it.message })
    }

    @Test
    fun `nature de module inconnue`() {
        val r = lire(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[
                {"id":":a","dir":"/x/a","kind":"groovy-script"}]}"""
        )
        assertTrue(
            r.errors.any { it.pointer == "/modules/0/kind" && "groovy-script" in it.message },
            "messages : ${r.errors.map { it.message }}"
        )
    }

    @Test
    fun `id de module mal formé puis dupliqué`() {
        val malForme = lire(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[
                {"id":"a","dir":"/x/a","kind":"java-library"}]}"""
        )
        assertTrue(malForme.errors.any { it.pointer == "/modules/0/id" && "chemin de module invalide" in it.message })

        val duplique = lire(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[
                {"id":":a","dir":"/x/a","kind":"java-library"},
                {"id":":a","dir":"/x/a2","kind":"java-library"}]}"""
        )
        assertTrue(duplique.errors.any { "dupliqué « :a »" in it.message })
    }

    @Test
    fun `dependsOn qui ne résout pas`() {
        val r = lire(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[
                {"id":":a","dir":"/x/a","kind":"java-library","sourceSets":[
                    {"name":"test","dependsOn":["inconnu"]}]}]}"""
        )
        assertTrue(
            r.errors.any { "n'existe pas dans le module :a" in it.message },
            "messages : ${r.errors.map { it.message }}"
        )
    }

    @Test
    fun `dépendance vers un module inconnu`() {
        val r = lire(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[
                {"id":":a","dir":"/x/a","kind":"java-library","dependencies":{
                    "modules":[{"module":":zzz"}]}}]}"""
        )
        assertTrue(
            r.errors.any { "dépendance vers un module inconnu « :zzz »" in it.message },
            "messages : ${r.errors.map { it.message }}"
        )
    }

    @Test
    fun `android obligatoire pour un module android`() {
        val r = lire(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[
                {"id":":app","dir":"/x/app","kind":"android-application"}]}"""
        )
        assertTrue(
            r.errors.any { "champ « android » est obligatoire" in it.message },
            "messages : ${r.errors.map { it.message }}"
        )
    }

    @Test
    fun `gravité inconnue dans les diagnostics`() {
        val r = lire(
            """{"schemaVersion":"1.0.0","workspaceRoot":"/x","modules":[],
                "diagnostics":[{"severity":"fatal","message":"boum"}]}"""
        )
        assertTrue(r.errors.any { "gravité inconnue « fatal »" in it.message })
    }

    @Test
    fun `l'inventaire des problèmes est complet pas seulement la première faute`() {
        // Deux fautes : les DEUX doivent être signalées.
        val r = lire(
            """{"schemaVersion":"9.9.9","workspaceRoot":"relatif","modules":[]}"""
        )
        assertTrue(r.errors.size >= 2, "les deux fautes attendues, eues : ${r.errors.map { it.message }}")
    }
}
