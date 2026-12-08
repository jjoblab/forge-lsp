package jo.forge.lsp.server.common

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.core.model.Freshness
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.model.ModelIo
import jo.forge.lsp.provider.BuildFilesHash
import jo.forge.lsp.provider.FileWatching
import jo.forge.lsp.provider.file.FileModelProvider

/**
 * L'adaptateur fournisseur → serveur (§6.4, lot L8) : lsp-core consomme
 * [ModelSource] (ADR 0005) et ne voit PAS les fournisseurs (ADR 0001) —
 * c'est ICI, dans le socle des lanceurs, que la chaîne
 * [DecouverteModeles] devient une source neutre.
 *
 * La RACINE est résolue paresseusement à chaque usage : `--workspace`
 * (la volonté explicite de l'appelant) PRIME, sinon la racine annoncée
 * par le client (`rootUri` de initialize, captée par le serveur), sinon
 * le répertoire de travail du processus — la découverte n'arrive qu'après
 * initialize, la racine annoncée est toujours connue à ce moment-là.
 *
 * Le MODÈLE ANNONCÉ PAR LE CLIENT (`initializationOptions.workspaceModel`,
 * ADR 0012) prime sur TOUT : chemin ou contenu, c'est la voix la plus
 * explicite — l'hôte sans système de fichiers réel (l'IDE Android sur
 * SAF) passe le modèle EN LIGNE, l'hôte miroir passe le chemin du miroir.
 *
 * La surveillance est celle du FOURNISSEUR (le fichier de modèle) ;
 * conventions et mode vide ne surveillent rien — dégradation honnête :
 * pas de fichier à surveiller, le rechargement reste possible par
 * `forgeLsp/workspace/refresh`. Un modèle client CONTENU ne surveille
 * rien non plus : le client en possède le cycle de vie (il réannonce par
 * une nouvelle session ou rafraîchit).
 */
public class SourceModeleFournisseurs(
    /** La racine explicite (option --workspace), ou null. */
    private val racineExplicite: Path?,
    /** La racine annoncée par le client (rootUri de initialize), ou null. */
    private val racineAnnoncee: () -> Path?,
) : ModelSource {

    /** La surveillance du modèle découvert (fermée par stop). */
    private var surveillance: AutoCloseable? = null

    /** Le modèle annoncé par le client (initializationOptions.workspaceModel) — ou null. */
    @Volatile
    private var annonceClient: AnnonceClient? = null

    /** Le modèle du client : un chemin OU un contenu (jamais les deux). */
    private data class AnnonceClient(val chemin: Path?, val contenu: String?)

    /** La racine résolue (explicite > annoncée > répertoire de travail). */
    private fun racine(): Path =
        racineExplicite ?: racineAnnoncee() ?: Path.of("").toAbsolutePath()

    /** La découverte courante (jamais mise en cache : voir DecouverteModeles.decouvrir). */
    private fun decouvrir(): DecouverteModeles.Decouverte = DecouverteModeles.decouvrir(racine())

    override val description: String
        get() = annonceClient?.let { lannonce ->
            if (lannonce.chemin != null) {
                "initializationOptions.workspaceModel (chemin ${lannonce.chemin})"
            } else {
                "initializationOptions.workspaceModel (contenu)"
            }
        } ?: decouvrir().description

    override fun onClientModel(chemin: Path?, contenu: String?) {
        annonceClient = if (chemin == null && contenu == null) null else AnnonceClient(chemin, contenu)
    }

    override fun initialLoad(): LoadedModel {
        // Le modèle du client PRIME sur la découverte (ADR 0012) : la voix
        // la plus explicite gagne — le reste de la chaîne ne parle pas.
        annonceClient?.let { return chargerAnnonce(it) }
        return when (val trouve = decouvrir()) {
            is DecouverteModeles.Decouverte.Fournisseur -> {
                val charge = trouve.fournisseur.load(trouve.modele)
                LoadedModel(
                    charge.result.model,
                    charge.result.problems,
                    charge.origin,
                    degraded = charge.degraded,
                )
            }
            is DecouverteModeles.Decouverte.ConventionsDetectees -> LoadedModel(
                trouve.detection.model,
                trouve.detection.problems,
                trouve.description,
                degraded = true,
            )
            is DecouverteModeles.Decouverte.AucunModele -> LoadedModel(
                null,
                emptyList(),
                trouve.description,
                degraded = true,
            )
        }
    }

    /** Le modèle du client : lu par la MÊME validation que le fournisseur fichier. */
    private fun chargerAnnonce(annonce: AnnonceClient): LoadedModel {
        val result = if (annonce.chemin != null) {
            ModelIo.read(annonce.chemin)
        } else {
            ModelIo.readBytes(annonce.contenu!!.toByteArray(Charsets.UTF_8))
        }
        val origine = if (annonce.chemin != null) {
            "initializationOptions.workspaceModel (chemin ${annonce.chemin})"
        } else {
            "initializationOptions.workspaceModel (contenu)"
        }
        // Un chemin absent n'est PAS une panne du serveur : la dégradation
        // honnête dit l'absence (le client voit « mode limité » et le
        // message d'origine complète le statut).
        return LoadedModel(
            result.model,
            result.problems,
            origine,
            degraded = result.model == null,
        )
    }

    override fun freshness(snapshot: WorkspaceSnapshot): Freshness {
        val annonce = annonceClient ?: return freshnessDecouverte(snapshot)
        // Un modèle CONTENU n'a pas de fichiers à empreinter : le client en
        // possède le cycle de vie — le serveur n'a pas d'avis (UNKNOWN).
        val chemin = annonce.chemin ?: return Freshness.UNKNOWN
        val attendue = snapshot.model?.freshness?.buildFilesHash ?: return Freshness.UNKNOWN
        // Les fichiers de build sont ceux de la RACINE DÉCLARÉE PAR LE
        // MODÈLE (le chemin du client peut vivre hors de l'espace courant).
        val racineModele = snapshot.model?.workspaceRoot?.let { root ->
            runCatching { Path.of(root) }.getOrNull()
        } ?: return Freshness.UNKNOWN
        val calculee = BuildFilesHash.sha256(racineModele, FileModelProvider.BUILD_FILES.map { racineModele.resolve(it) })
            ?: return Freshness.UNKNOWN
        return Freshness(upToDate = calculee == attendue, expectedHash = attendue, computedHash = calculee)
    }

    /** La fraîcheur de la chaîne de découverte (comportement historique). */
    private fun freshnessDecouverte(snapshot: WorkspaceSnapshot): Freshness {
        // L'empreinte attendue vit DANS le modèle (freshness.buildFilesHash,
        // écrite par le générateur — Forge partie I-B, script Gradle L7) ;
        // l'empreinte courante se recalcule sur les fichiers de build que le
        // FOURNISSEUR déclare (lui seul sait ce qu'il a haché, §5.3).
        val trouve = decouvrir()
        if (trouve !is DecouverteModeles.Decouverte.Fournisseur) return Freshness.UNKNOWN
        val attendue = snapshot.model?.freshness?.buildFilesHash ?: return Freshness.UNKNOWN
        val calculee = BuildFilesHash.sha256(trouve.racine, trouve.fournisseur.buildFiles(trouve.racine))
            ?: return Freshness.UNKNOWN
        return Freshness(upToDate = calculee == attendue, expectedHash = attendue, computedHash = calculee)
    }

    override fun startWatching(onChange: () -> Unit) {
        // Un modèle CONTENU ne se surveille pas (le client en possède le
        // cycle de vie) ; un modèle CHEMIN se surveille comme un fichier.
        val annonce = annonceClient
        if (annonce != null) {
            if (annonce.chemin != null && Files.isRegularFile(annonce.chemin)) {
                surveillance = runCatching { FileWatching.watch(annonce.chemin) { onChange() } }.getOrNull()
            }
            return
        }
        val trouve = decouvrir()
        if (trouve !is DecouverteModeles.Decouverte.Fournisseur) return
        surveillance = runCatching { trouve.fournisseur.watch(trouve.modele) { onChange() } }.getOrNull()
    }

    override fun stop() {
        runCatching { surveillance?.close() }
        surveillance = null
    }
}
