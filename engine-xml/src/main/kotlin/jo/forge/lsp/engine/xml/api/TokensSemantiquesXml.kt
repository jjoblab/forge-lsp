package jo.forge.lsp.engine.xml.api

/**
 * Un JETON SÉMANTIQUE du document XML (chantier H du plan de parité
 * XML — `textDocument/semanticTokens/full`) : une plage classée par
 * sa PREUVE. La légende du moteur : PRÉFIXE DE NAMESPACE (la
 * déclaration `xmlns:…` et ses USAGES `android:…` en tête d'attribut)
 * et RÉFÉRENCE DE RESSOURCE (`@type/nom`, `?attr/nom`, `@+id/` — la
 * classification vit dans
 * [jo.forge.lsp.engine.xml.resolution.ReferencesXml.referenceSub]).
 *
 * @param offset décalage de début dans la source (inclus).
 * @param length longueur du jeton en caractères.
 * @param kind genre PROUVÉ du jeton.
 * @param declaration le jeton DÉCLARE-t-il (une déclaration `xmlns:`,
 *        une référence déclarante `@+id/…`) ?
 */
public data class TokenSemanticXml(
    public val offset: Int,
    public val length: Int,
    public val kind: KindTokenSemanticXml,
    public val declaration: Boolean,
)

/**
 * Le genre d'un jeton sémantique XML — les catégories PROUVÉES (la
 * légende LSP est l'index de cet enum, ordre contractuel :
 * `namespace`, `resource`).
 */
public enum class KindTokenSemanticXml {
    /** Un PRÉFIXE d'espace de noms (déclaration `xmlns:` ou usage). */
    NAMESPACE,

    /** Une RÉFÉRENCE de ressource (`@type/nom`, `?attr/nom`, `@+id/`). */
    RESOURCE,
}
