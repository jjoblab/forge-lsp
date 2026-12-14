package jo.forge.lsp.core

import java.util.concurrent.CompletableFuture
import org.eclipse.lsp4j.TextDocumentPositionParams
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest

/**
 * LES REQUÊTES EXPÉRIMENTALES PARTAGÉES (le chantier B de l'éditeur —
 * « Go to Super » et « source décompilée ») : le CONTRAT DE FIL commun
 * aux moteurs, porté par LE SERVEUR ASSEMBLÉ ([ForgeLspServer]) pour
 * que le client l'atteigne QUOI QU'IL ARRIVE au moteur en dessous.
 *
 * **Pourquoi ici** : les moteurs Java et Kotlin vivent chacun dans son
 * module (ADR 0001 : lsp-core ne connaît PAS les moteurs), mais le
 * client (Pigma) parle au SERVEUR ASSEMBLÉ — le serveur ne peut router
 * que ce qu'il connaît, et il ne connaît que lsp-core. L'interface y
 * vit donc UNE fois, les adaptateurs des moteurs l'implémentent, le
 * serveur la délègue à l'adaptateur du LANGAGE du document.
 *
 * **Le nom complet sur le fil** (`textDocument/superDefinition`,
 * `textDocument/decompiledSource`) : miroir exact du contrat du
 * serveur Java historique (fiche 054, INTEGRATION-CODEIDE §2 —
 * l'incident appareil du 30/10/2026 : un `@JsonRequest` NU sur une
 * interface HORS hiérarchie `TextDocumentService` enregistrait la
 * méthode sous son nom nu, le serveur rejetait la requête réelle du
 * client par « Unsupported request method »). Les noms EXPLICITES
 * alignent le fil sur le contrat du client SANS toucher à la
 * hiérarchie des interfaces.
 *
 * **Annonce** : un moteur qui sert `superDefinition` annonce
 * `superDefinitionProvider: true` dans `experimental` (miroir du
 * serveur Java) ; un moteur qui sert `decompiledSource` annonce
 * `decompiledSourceProvider: true`. Sans annonce, le client ne propose
 * jamais l'entrée — honnête.
 */
public interface ExperimentalRequests {

    /**
     * La méthode de BASE d'une redéfinition (GO TO Super) — le
     * membre du supertype, sinon le supertype DIRECT du type en
     * contexte (membre puis type : les DEUX chemins du picker).
     *
     * @param params la position du caret (URI + position) sur le nom
     *   de la redéfinition ou du type.
     * @return les cibles (liste VIDE honnête si le caret ne porte
     *   pas de super — convention I9), jamais null.
     */
    @JsonRequest("textDocument/superDefinition")
    public fun superDefinition(params: TextDocumentPositionParams): CompletableFuture<List<SuperTargetWire>>

    /**
     * La source d'un FQCN binaire (attachée ou décompilée) : la
     * définition a répondu une URI `jar:file:…!/…class` — le client
     * demande ici le tampon lecture-seule.
     *
     * @param params le FQCN demandé.
     * @return la réponse (source null honnête si le FQCN est
     *   introuvable — le client dit alors son message).
     */
    @JsonRequest("textDocument/decompiledSource")
    public fun decompiledSource(params: ParamsFqcnWire): CompletableFuture<SourceDecompiledWire>
}

/**
 * Une cible « GO TO Super » sur le fil — les champs ALIGNÉS sur le
 * contrat de sérialisation du serveur Java historique (`NavigationTarget`
 * du vendored : `path`, `start`, `end`, `label` — fiche 054, verrouillé
 * par test) : Gson mappe les propriétés une à une, le client lit les
 * quatre sans modification.
 *
 * @property path le chemin OU l'URI du fichier porteur — le moteur Java
 *   rend un chemin NU (`/projet/Base.java`, le contrat du vendored), le
 *   moteur Kotlin rend son URI (`file:///…/Base.kt`, la monnaie de sa
 *   session) : le client NORMALISE (préfixe `file://` quand aucun
 *   schéma ne vit — la règle est documentée ici, pas supposée).
 * @property start l'offset du NOM déclaré dans cette source.
 * @property end la fin (exclusive) du nom.
 * @property label le libellé picker (« nom  ·  conteneur » — deux
 *   espaces autour du séparateur, contrat N4) que l'hôte affiche tel
 *   quel.
 */
public data class SuperTargetWire(
    public val path: String,
    public val start: Int,
    public val end: Int,
    public val label: String,
)

/**
 * Le paramètre de `textDocument/decompiledSource` : le FQCN binaire
 * demandé (miroir du `ParamsFqcnRpc` du serveur Java).
 *
 * @property fqcn le nom canonique (p. ex. « java.lang.String »).
 */
public data class ParamsFqcnWire(
    public val fqcn: String,
)

/**
 * La réponse de `textDocument/decompiledSource` (miroir du
 * `SourceDecompileeRpc` du serveur Java).
 *
 * @property source la source servie (attachée ou décompilée), ou null
 *   honnête.
 */
public data class SourceDecompiledWire(
    public val source: String?,
)

/**
 * LE ROUTEUR DES REQUÊTES EXPÉRIMENTALES (le serveur assemblé
 * délègue au moteur du langage) : les adaptateurs qui implémentent
 * [ExperimentalRequests] s'y servent, les autres moteurs répondent
 * la liste VIDE (super) ou la source NULLE (décompilation) — jamais
 * d'exception, jamais de mensonge : la réponse vide EST la réponse
 * honnête d'un moteur qui ne sait pas (convention I9).
 */
public object ExperimentalRoutes {

    /**
     * La requête super d'un document routée à son moteur.
     *
     * @param service le service de documents du document (null :
     *   aucun moteur ne le sert).
     * @param params la position demandée.
     * @return les cibles du moteur, ou la liste vide.
     */
    public fun superDefinition(
        service: org.eclipse.lsp4j.services.TextDocumentService?,
        params: TextDocumentPositionParams,
    ): CompletableFuture<List<SuperTargetWire>> =
        if (service is ExperimentalRequests) {
            service.superDefinition(params)
        } else {
            CompletableFuture.completedFuture(emptyList())
        }

    /**
     * La requête de source décompilée routée aux moteurs — CHACUN son
     * tour (le premier qui rend une source non nulle gagne, les muets
     * passent la main) : la décompilation n'est pas liée au document
     * porteur, TOUS les moteurs vivants peuvent la servir.
     *
     * @param services les services de documents des moteurs vivants.
     * @param params le FQCN demandé.
     * @return la première source servie, ou la réponse nulle.
     */
    public fun decompiledSource(
        services: List<org.eclipse.lsp4j.services.TextDocumentService>,
        params: ParamsFqcnWire,
    ): CompletableFuture<SourceDecompiledWire> {
        val servants = services.filterIsInstance<ExperimentalRequests>()
        return decompileTour(servants.iterator(), params)
    }

    /** Le tour de décompilation : le prochain servant, ou la nulle. */
    private fun decompileTour(
        servants: Iterator<ExperimentalRequests>,
        params: ParamsFqcnWire,
    ): CompletableFuture<SourceDecompiledWire> {
        if (!servants.hasNext()) {
            return CompletableFuture.completedFuture(SourceDecompiledWire(null))
        }
        return servants.next().decompiledSource(params).thenCompose { reponse ->
            if (reponse.source.isNullOrBlank() && servants.hasNext()) {
                decompileTour(servants, params)
            } else {
                CompletableFuture.completedFuture(reponse)
            }
        }
    }
}
