package jo.forge.lsp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compatibilité ascendante (critère L1) : les champs inconnus sont IGNORÉS —
 * le modèle reste valide — et chaque rencontre est signalée en NOTE avec son
 * pointeur (jamais silencieux, jamais bloquant).
 */
class ChampsInconnusTest {

    @Test
    fun `les champs inconnus sont ignorés et notés`() {
        val texte = """
            {
              "schemaVersion": "1.0.0",
              "workspaceRoot": "/x",
              "champDuFutur": {"nimporte": "quoi"},
              "modules": [
                {
                  "id": ":a",
                  "dir": "/x/a",
                  "kind": "java-library",
                  "sourceSets": [
                    {"name": "main", "javaRoots": ["/x/a/src/main/java"], "autreChampFutur": 3}
                  ],
                  "dependencies": {
                    "compile": [
                      {"path": "/x/libs/a.jar", "kind": "jar", "champFuturTiers": "v"}
                    ]
                  }
                }
              ],
              "nouvelleSectionGlobale": []
            }
        """.trimIndent()

        val r = ModelReader.read(texte)
        assertTrue(r.isValid, "le modèle doit rester valide malgré les champs inconnus ; problèmes : ${r.problems}")

        val notes = r.notes
        assertTrue(notes.any { it.pointer == "/champDuFutur" }, "note attendue à /champDuFutur : $notes")
        assertTrue(notes.any { it.pointer == "/modules/0/sourceSets/0/autreChampFutur" }, "note attendue dans le source set : $notes")
        assertTrue(notes.any { it.pointer == "/modules/0/dependencies/compile/0/champFuturTiers" }, "note attendue dans l'entrée : $notes")
        assertTrue(notes.any { it.pointer == "/nouvelleSectionGlobale" }, "note attendue à la racine : $notes")
        assertEquals(4, notes.size, "exactement quatre notes : $notes")

        // Le modèle lu est EXPLOITABLE : le module et sa dépendance sont là.
        val model = r.model!!
        assertEquals(1, model.modules.size)
        assertEquals("/x/libs/a.jar", model.modules[0].dependencies!!.compile[0].path)
    }

    @Test
    fun `un modèle de version mineure supérieure reste lisible`() {
        // 1.1.0 : même famille, mineur supérieur — accepté (compatibilité).
        val texte = """
            {"schemaVersion":"1.1.0","workspaceRoot":"/x","modules":[
              {"id":":a","dir":"/x/a","kind":"java-library"}]}
        """.trimIndent()
        val r = ModelReader.read(texte)
        assertTrue(r.isValid, "1.1.0 appartient à la famille 1 ; problèmes : ${r.problems}")
        assertEquals("1.1.0", r.model!!.schemaVersion)
    }
}
