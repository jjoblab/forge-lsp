package jo.forge.lsp.server.common

import java.nio.file.Path
import jo.forge.lsp.core.model.Freshness
import jo.forge.lsp.core.model.LoadedModel
import jo.forge.lsp.core.model.ModelSource
import jo.forge.lsp.core.model.WorkspaceSnapshot
import jo.forge.lsp.provider.BuildFilesHash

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
 * La surveillance est celle du FOURNISSEUR (le fichier de modèle) ;
 * conventions et mode vide ne surveillent rien — dégradation honnête :
 * pas de fichier à surveiller, le rechargement reste possible par
 * `forgeLsp/workspace/refresh`.
 */
public class SourceModeleFournisseurs(
    /** La racine explicite (option --workspace), ou null. */
    private val racineExplicite: Path?,
    /** La racine annoncée par le client (rootUri de initialize), ou null. */
    private val racineAnnoncee: () -> Path?,
) : ModelSource {

    /** La surveillance du modèle découvert (fermée par stop). */
    private var surveillance: AutoCloseable? = null

    /** La racine résolue (explicite > annoncée > répertoire de travail). */
    private fun racine(): Path =
        racineExplicite ?: racineAnnoncee() ?: Path.of("").toAbsolutePath()

    /** La découverte courante (jamais mise en cache : voir DecouverteModeles.decouvrir). */
    private fun decouvrir(): DecouverteModeles.Decouverte = DecouverteModeles.decouvrir(racine())

    override val description: String
        get() = decouvrir().description

    override fun initialLoad(): LoadedModel = when (val trouve = decouvrir()) {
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

    override fun freshness(snapshot: WorkspaceSnapshot): Freshness {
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
        val trouve = decouvrir()
        if (trouve !is DecouverteModeles.Decouverte.Fournisseur) return
        surveillance = runCatching { trouve.fournisseur.watch(trouve.modele) { onChange() } }.getOrNull()
    }

    override fun stop() {
        runCatching { surveillance?.close() }
        surveillance = null
    }
}
