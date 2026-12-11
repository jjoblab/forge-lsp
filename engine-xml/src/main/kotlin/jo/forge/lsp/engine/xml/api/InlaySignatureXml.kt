package jo.forge.lsp.engine.xml.api

/**
 * Un INDICE INLAY du document XML (chantier E du plan de parité XML —
 * `textDocument/inlayHint`) : l'APERÇU de la valeur RÉSOLUE d'une
 * référence `@type/nom` — l'index porte la valeur littérale des
 * entrées values pures, l'aperçu s'ancre APRÈS le guillemet fermant
 * de la valeur de l'attribut (≤ [CAP] caractères).
 *
 * @param offset décalage de l'ANCRE dans la source (après le
 *        guillemet fermant).
 * @param label l'aperçu (la valeur littérale tronquée à [CAP]).
 */
public data class InlayHintXml(
    public val offset: Int,
    public val label: String,
)

/**
 * L'AIDE DE SIGNATURE de VALEUR d'attribut (chantier E —
 * `textDocument/signatureHelp`) : `android:x = true | false | a | b`
 * — le FORMAT de l'attribut et son ENSEMBLE FERMÉ (la même preuve que
 * la règle `xml.valeurHorsEnsemble` du chantier B).
 *
 * @param label l'étiquette de la signature (`android:x = v1 | v2`).
 * @param valeurs les valeurs admissibles (l'ensemble fermé — chaque
 *        valeur est un « paramètre » de la signature).
 * @param valeurActive l'indice de la valeur EN COURS (celle que le
 *        préfixe tapé commence), `0` par défaut.
 */
public data class SignatureHelpXml(
    public val label: String,
    public val valeurs: List<String>,
    public val valeurActive: Int,
)

/** La borne de l'aperçu inlay (caractères). */
public const val CAP_APERCU_INLAY: Int = 30
