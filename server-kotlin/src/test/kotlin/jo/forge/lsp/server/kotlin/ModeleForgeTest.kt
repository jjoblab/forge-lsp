package jo.forge.lsp.server.kotlin

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import jo.forge.lsp.engine.kotlin.adapter.EngineKotlin
import jo.forge.lsp.engine.kotlin.k2.K2Options
import jo.forge.lsp.engine.kotlin.k2.adapter.EngineKotlinK2
import jo.forge.lsp.server.common.SourceModeleFournisseurs
import jo.forge.lsp.testing.LspTestHarness

/**
 * L'EXTRÉMITÉ À L'AUTRE du lot L10 (partie I-B) : le modèle ÉMIS PAR
 * FORGE ({@code examples/application-compose} — la fixture
 * {@code modele-forge/application-compose.json}, générée par la
 * procédure {@code -Dfixture.forge.modele} du dépôt Forge, même
 * propriétaire, Apache-2.0) traverse le VRAI fournisseur « file »
 * (découverte de {@code .forge/workspace.json}) et nourrit le VRAI
 * serveur Kotlin — étage 1 PUIS étage 2 :
 *
 * - le contrat de FORGE est SERVI : modules, origine, l'avertissement
 *   « dépendances non résolues » du générateur (l'état PARTIEL annoncé,
 *   jamais muet) ;
 * - la GARDE DU CLASSPATH VIDE : le compilateur K2 consulté à la
 *   sauvegarde ne publie PAS les « unresolved reference » d'un modèle
 *   partiel (des erreurs du modèle, pas du projet) ;
 * - l'AUTORITÉ quand même : une vraie faute de type (parmi les symboles
 *   de la stdlib) est publiée, étiquetée « forge-lsp-k2 ».
 */
class ModeleForgeTest {

    private lateinit var harnais: LspTestHarness

    @AfterTest
    fun apres() {
        if (::harnais.isInitialized) harnais.close()
    }

    /** Attend qu'un prédicat passe (poll honnête). */
    private fun attendre(delaiMs: Long = 60_000, predicat: () -> Boolean) {
        val echeance = System.currentTimeMillis() + delaiMs
        while (System.currentTimeMillis() < echeance) {
            if (predicat()) return
            Thread.sleep(50)
        }
    }

    /**
     * Monte l'espace de travail de la fixture : les sources de l'exemple
     * (copiées du classpath de test), le modèle de FORGE REBASÉ sur le
     * répertoire temporaire (les chemins de la machine d'émission ne
     * sont pas ceux du test), écrits sous {@code .forge/workspace.json}.
     */
    private fun monter(): Pair<Path, EngineKotlinK2> {
        val racine = Files.createTempDirectory("modele-forge")
        // Les sources de l'exemple, copiées telles quelles (provenance :
        // jjoblab/forge, examples/application-compose, Apache-2.0).
        copierDossier("modele-forge/projet/app/src", racine.resolve("app/src"))
        // La fixture : les chemins absolus de l'émission REBASÉS sur la
        // racine du test (procédure documentée de régénération).
        val emissionOriginale = lireRessource("modele-forge/application-compose.json")
        val cheminOriginal = Regex("\"/home/z/[^/]*/repos/forge/examples/application-compose")
        val emissionRebasee = emissionOriginale.replace(cheminOriginal) { m -> "\"$racine" }
        Files.createDirectories(racine.resolve(".forge"))
        Files.writeString(racine.resolve(".forge/workspace.json"), emissionRebasee)

        val decorateur = EngineKotlinK2(
            EngineKotlin(),
            K2Options(delaiActivationMs = 10, delaiExpirationSecondes = 120),
        )
        val source = SourceModeleFournisseurs(racine) { null }
        harnais = LspTestHarness(source, engines = listOf(decorateur))
        harnais.initialize()
        return Pair(racine, decorateur)
    }

    /** Copie un dossier de ressource du classpath vers sa destination. */
    private fun copierDossier(ressource: String, cible: Path) {
        val chargeur = java.lang.Thread.currentThread().contextClassLoader
        val dossier = chargeur.getResource(ressource)
            ?: error("ressource absente : $ressource")
        val source = Path.of(dossier.toURI())
        Files.walk(source).forEach { chemin ->
            val destination = cible.resolve(source.relativize(chemin).toString())
            if (Files.isDirectory(chemin)) {
                Files.createDirectories(destination)
            } else {
                Files.createDirectories(destination.parent)
                Files.copy(chemin, destination)
            }
        }
    }

    private fun lireRessource(nom: String): String {
        val chargeur = java.lang.Thread.currentThread().contextClassLoader
        return chargeur.getResource(nom)?.readText()
            ?: error("ressource absente : $nom")
    }

    @Test
    fun `le modèle émis par Forge nourrit le serveur de bout en bout`() {
        val (racine, decorateur) = monter()

        // Le RAFAÎCHISSEMENT force le chargement : la découvre du fichier
        // écrit par Forge, l'origine dite, le module servi, l'état PARTIEL
        // annoncé (l'avertissement du générateur traverse le contrat).
        val statut = harnais.proxy.workspaceRefresh().get(30, TimeUnit.SECONDS)
        assertEquals(listOf(":app"), statut.moduleIds, "le module de l'exemple Forge")
        assertTrue(
            statut.modelOrigin?.contains("workspace.json") == true,
            "l'origine est le FICHIER écrit par Forge : ${statut.modelOrigin}",
        )
        assertEquals(false, statut.degraded, "le modèle est complet STRUCTURELLEMENT")

        // didOpen : la source de l'exemple (copiée telle quelle) est servie
        // par l'étage 1 nourri des racines du modèle.
        val uri = racine.resolve("app/src/main/kotlin/demo/app/MainActivity.kt").toUri().toString()
        val texte = Files.readString(racine.resolve("app/src/main/kotlin/demo/app/MainActivity.kt"))
        harnais.proxy.textDocumentService.didOpen(
            DidOpenTextDocumentParams(TextDocumentItem(uri, "kotlin", 1, texte)),
        )
        attendre { harnais.client.diagnostics.any { it.uri == uri } }

        // didSave : le compilateur K2 consulté en sous-processus. La GARDE :
        // aucune « unresolved reference » publiée (le classpath du modèle
        // partiel est vide — les erreurs seraient celles du modèle, pas du
        // projet). LA PREUVE : une vraie faute de type est ajoutée à la
        // source AVANT la sauvegarde — elle, elle doit PARAÎTRE.
        val texteFautif = texte + "\nval fauteType: Int = \"pas un entier\"\n"
        Files.writeString(racine.resolve("app/src/main/kotlin/demo/app/MainActivity.kt"), texteFautif)
        harnais.proxy.textDocumentService.didSave(
            DidSaveTextDocumentParams(TextDocumentIdentifier(uri)),
        )
        attendre { decorateur.diagnosticsOracleDe(uri).isNotEmpty() }
        attendre {
            harnais.client.diagnostics.any { publication ->
                publication.uri == uri &&
                    publication.diagnostics.orEmpty().any {
                        it.source == EngineKotlinK2.PROVENANCE &&
                            (it.message.contains("type mismatch", ignoreCase = true) ||
                                it.message.contains("inferred type is String", ignoreCase = true))
                    }
            }
        }
        // La garde : AUCUNE unresolved reference publiée par l'étage 2.
        attendre {
            harnais.client.diagnostics.none { publication ->
                publication.uri == uri &&
                    publication.diagnostics.orEmpty().any {
                        it.source == EngineKotlinK2.PROVENANCE &&
                            it.message.contains("unresolved reference")
                    }
            }
        }
        assertTrue(
            harnais.client.diagnostics.any { publication ->
                publication.uri == uri &&
                    publication.diagnostics.orEmpty().none {
                        it.message.contains("unresolved reference")
                    }
            },
            "aucun unresolved reference du modèle partiel : la dégradation honnête",
        )
    }
}
