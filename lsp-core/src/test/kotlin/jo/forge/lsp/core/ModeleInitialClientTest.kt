package jo.forge.lsp.core

import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.eclipse.lsp4j.InitializeParams
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelManager
import jo.forge.lsp.core.model.ModelSource
import jo.forge.lsp.core.scheduler.Scheduler

/**
 * Le modèle initial annoncé PAR LE CLIENT (ADR 0012) : le parseur accepte
 * chemin OU contenu (et rien d'autre), initialize rend l'annonce à la
 * source AVANT le premier chargement, --cache-dir pose la propriété
 * système des moteurs — et la tolérance est la règle (une source muète
 * ou qui crie n'arrête jamais le serveur).
 */
class ModeleInitialClientTest {

    /** La propriété système posée par la fabrique — restaurée après test. */
    private var proprieteAvant: String? = null

    @BeforeTest
    fun sauverPropriete() {
        proprieteAvant = System.getProperty(LspServerFactory.PROP_CACHE_DIR)
    }

    @AfterTest
    fun restaurerPropriete() {
        if (proprieteAvant == null) System.clearProperty(LspServerFactory.PROP_CACHE_DIR)
        else System.setProperty(LspServerFactory.PROP_CACHE_DIR, proprieteAvant)
    }

    // --- le parseur : chemin, contenu, rien ---------------------------------

    @Test
    fun `sans workspaceModel il n'y a pas d'annonce`() {
        assertNull(ModeleInitialClient.parse(null))
        assertNull(ModeleInitialClient.parse(mapOf("autre" to "chose")))
        assertNull(ModeleInitialClient.parse("une-chaîne-n'est-pas-des-options"))
    }

    @Test
    fun `une chaîne est un CHEMIN - sauf si elle ouvre une accolade`() {
        val chemin = ModeleInitialClient.parse(mapOf("workspaceModel" to "/miroir/.forge/workspace.json"))
        assertEquals(Path.of("/miroir/.forge/workspace.json"), chemin?.chemin)
        assertNull(chemin?.contenu)

        // La même chaîne, accolade ouvrante : c'est le modèle EN LIGNE.
        val enLigne = ModeleInitialClient.parse(mapOf("workspaceModel" to """{"schemaVersion":"1.0.0"}"""))
        assertNull(enLigne?.chemin)
        assertTrue(enLigne?.contenu.orEmpty().startsWith("{"))
    }

    @Test
    fun `un objet est le modèle CONTENU - resérialisé tel que reçu`() {
        val annonce = ModeleInitialClient.parse(
            mapOf("workspaceModel" to mapOf("schemaVersion" to "1.0.0", "modules" to emptyList<String>())),
        )
        assertNull(annonce?.chemin)
        assertTrue(annonce?.contenu.orEmpty().contains("\"schemaVersion\""))
        assertTrue(annonce?.contenu.orEmpty().contains("1.0.0"))
    }

    @Test
    fun `une forme inconnue n'est pas une annonce - jamais d'interprétation hasardeuse`() {
        assertNull(ModeleInitialClient.parse(mapOf("workspaceModel" to 42)))
        assertNull(ModeleInitialClient.parse(mapOf("workspaceModel" to listOf("a", "b"))))
    }

    // --- initialize rend l'annonce à la source ------------------------------

    @Test
    fun `initialize rend le modèle annoncé à la source - avant le premier chargement`() {
        val source = SourceEnregistreuse()
        val (serveur, ordonnanceur) = serveurAvec(source)

        val params = InitializeParams()
        params.initializationOptions = mapOf(
            "workspaceModel" to mapOf("schemaVersion" to "1.0.0", "modules" to emptyList<String>()),
        )
        serveur.initialize(params).get()

        assertTrue(source.annonces.isNotEmpty(), "l'annonce a atteint la source")
        assertNull(source.annonces.single().first, "le contenu est passé en ligne")
        assertTrue(source.annonces.single().second.orEmpty().contains("schemaVersion"))
        ordonnanceur.shutdown()
    }

    @Test
    fun `initialize sans workspaceModel ne dit rien à la source`() {
        val source = SourceEnregistreuse()
        val (serveur, ordonnanceur) = serveurAvec(source)

        val params = InitializeParams()
        params.initializationOptions = mapOf("autreOption" to true)
        serveur.initialize(params).get()

        assertTrue(source.annonces.isEmpty(), "aucune annonce inventée")
        ordonnanceur.shutdown()
    }

    @Test
    fun `une source qui crie n'arrête pas le serveur - l'annonce est tolérante`() {
        val source = object : ModelSource by SourceEnregistreuse() {
            override fun onClientModel(chemin: Path?, contenu: String?) = error("pas envie")
        }
        val (serveur, ordonnanceur) = serveurAvec(source)
        val params = InitializeParams()
        params.initializationOptions = mapOf("workspaceModel" to "/miroir/modele.json")
        serveur.initialize(params).get() // ne lève PAS
        ordonnanceur.shutdown()
    }

    // --- --cache-dir : la fabrique pose la propriété des moteurs -------------

    @Test
    fun `la fabrique pose la propriété de cache quand l'option est remplie`() {
        val cache = java.nio.file.Files.createTempDirectory("cache-l12")
        LspServerFactory.build(SourceEnregistreuse(), ServerOptions(cacheDir = cache)).let { construit ->
            assertEquals(cache.toAbsolutePath().toString(), System.getProperty(LspServerFactory.PROP_CACHE_DIR))
            construit.scheduler.shutdown()
        }
    }

    @Test
    fun `sans option de cache la fabrique ne touche à rien`() {
        System.clearProperty(LspServerFactory.PROP_CACHE_DIR)
        LspServerFactory.build(SourceEnregistreuse(), ServerOptions()).let { construit ->
            assertNull(System.getProperty(LspServerFactory.PROP_CACHE_DIR))
            construit.scheduler.shutdown()
        }
    }

    // --- le harnais -----------------------------------------------------------

    /** Une source qui enregistre les annonces reçues (et ne fait rien d'autre). */
    private open class SourceEnregistreuse : ModelSource {
        val annonces = CopyOnWriteArrayList<Pair<Path?, String?>>()
        override val description: String = "source de test"
        override fun initialLoad(): LoadedModel =
            LoadedModel(null, emptyList(), "source de test", degraded = true)

        override fun onClientModel(chemin: Path?, contenu: String?) {
            annonces.add(chemin to contenu)
        }

        override fun startWatching(onChange: () -> Unit) = Unit
        override fun stop() = Unit
    }

    /** Un serveur complet sur la source donnée (le vrai montage de la fabrique). */
    private fun serveurAvec(source: ModelSource): Pair<ForgeLspServer, Scheduler> {
        val ordonnanceur = Scheduler("test-l12", 1)
        val manager = ModelManager(source, jo.forge.lsp.core.memory.MemoryBudget(-1, false), ordonnanceur)
        val serveur = ForgeLspServer(manager, ordonnanceur, EngineRegistry(emptyList(), emptyMap()), ServerOptions())
        return Pair(serveur, ordonnanceur)
    }

    /** Le garde-fou du test système : la propriété vit en dehors des tests. */
    @Test
    fun `le nom de la propriété de cache est stable`() {
        assertEquals("forge.lsp.cache.dir", LspServerFactory.PROP_CACHE_DIR)
        assertFalse(LspServerFactory.PROP_CACHE_DIR.isBlank())
    }
}
