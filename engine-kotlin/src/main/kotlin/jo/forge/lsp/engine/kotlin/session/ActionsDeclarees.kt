// CodeIDE — plans d'action déclaratifs d'un document Kotlin (module
// :kotlin, étage 5 vague 5d — ADR 0115 option 1 : miroir ModCommand,
// ADR 0013 Java — le modèle, pas le code). Code NEUF jjoblab
// (clean-room — contrat : fiches 016/020/047 du cahier pour les
// quick-fixes ENROBÉS, ADR 0115 pour le modèle déclaratif ; les plans
// sont calculés en LECTURE, re-prouvés à la requête, exécution déléguée
// au client).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.EditFileKotlin
import jo.forge.lsp.engine.kotlin.api.EditTextKotlin
import jo.forge.lsp.engine.kotlin.api.KindActionKotlin
import jo.forge.lsp.engine.kotlin.api.PlanActionKotlin
import jo.forge.lsp.engine.kotlin.parse.kt.RangeText

/**
 * Calcul des PLANS D'ACTION déclaratifs au point demandé (pur — aucun
 * état, appelé sous verrou de lecture).
 *
 * ## Les familles (chacune RE-PROUVÉE à la requête — jamais un plan périmé)
 *
 * - **IMPORT** (fiche 047 — `importsCandidats`) : le nom sous le point
 *   est NON RÉSOLU et le classpath porte des classes homonymes → un
 *   plan PAR FQCN candidate, l'édition INSÉRANT la directive après la
 *   dernière existante (ou après le package, ou en tête) ;
 * - **DÉPENDANCE MANQUANTE** (lot L16) : l'import ÉCRIT sous le point
 *   ne résout dans AUCUN artefact du classpath → le plan SANS édition
 *   qui dit l'artefact manquant (le `data` porte le nom qualifié) ;
 * - **MEMBRES MANQUANTS** (fiche 020 — P1-C ADR 0229) : le point vit
 *   dans le nom d'une déclaration de type à supertypes abstraits → le
 *   plan d'insertion des stubs ;
 * - **CORRECTIFS DE TEXTE** (fiche 016) : le point vit dans la PLAGE
 *   d'un correctif prouvé (accès sûr, conversions fermées) → le plan de
 *   CE correctif.
 *
 * Le classement est STABLE (imports, puis membres manquants, puis
 * correctifs en ordre du document) — l'hôte affiche dans cet ordre.
 * Sans preuve au point : liste VIDE (D3).
 */
internal object ActionsDeclarees {

    /**
     * Calcule les plans d'action au point demandé.
     *
     * @param uri l'identifiant du document ;
     * @param deplacement l'offset du caret ;
     * @param importsCandidats les FQCN candidates du nom sous le point
     * (le moteur les a RE-PROUVÉES — liste vide si le nom résout déjà) ;
     * @param dependanceManquante le nom qualifié de l'import sous le
     * point quand l'ARTEFACT manque au classpath (lot L16 — null sinon :
     * la session a RE-PROUVÉ que l'index ne connaît pas la cible) ;
     * @param membresManquants les correctifs d'implémentation au point ;
     * @param correctifs les correctifs de texte du document (en ordre du
     * document — seuls ceux dont la plage COUVRE le point deviennent des
     * plans) ;
     * @param insertionImport la plage d'insertion d'une nouvelle
     * directive d'import du document (après la dernière directive, ou
     * après le package, ou en tête — calculée par la session) ;
     * @return les plans, en ordre stable (imports, dépendance, membres,
     * correctifs).
     */
    internal fun compute(
        uri: String,
        move: Int,
        importsCandidates: List<String>,
        dependanceManquante: String?,
        membersManquants: List<jo.forge.lsp.engine.kotlin.api.QuickfixTextKotlin>,
        quickfixes: List<jo.forge.lsp.engine.kotlin.api.QuickfixTextKotlin>,
        insertionImport: RangeText,
        prefixImport: String,
        suffixImport: String,
    ): List<PlanActionKotlin> {
        val plans = mutableListOf<PlanActionKotlin>()

        // 1. IMPORT — un plan PAR FQCN candidate (tri du moteur).
        for (fqcn in importsCandidates) {
            plans.add(
                PlanActionKotlin(
                    title = "Importer $fqcn",
                    kind = KindActionKotlin.FAST,
                    edits = listOf(
                        EditFileKotlin(
                            uri = uri,
                            edits = listOf(
                                EditTextKotlin(
                                    range = insertionImport,
                                    text = "$prefixImport$fqcn$suffixImport",
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }

        // 1bis. LE COLIS MANQUANT (lot L16) — l'import ÉCRIT dont
        // l'artefact manque au classpath : le plan ne porte AUCUNE
        // édition, le nom qualifié voyage au `data` — l'HÔTE ajoute la
        // dépendance au build, la résout, réindexe.
        if (dependanceManquante != null) {
            plans.add(
                PlanActionKotlin(
                    title = "Ajouter la dépendance qui fournit « $dependanceManquante »",
                    kind = KindActionKotlin.DEPENDENCY,
                    edits = emptyList(),
                    data = mapOf("fqcn" to dependanceManquante),
                ),
            )
        }

        // 2. MEMBRES MANQUANTS — le plan d'insertion des stubs.
        for (quickfix in membersManquants) {
            plans.add(
                PlanActionKotlin(
                    title = quickfix.title,
                    kind = KindActionKotlin.FAST,
                    edits = listOf(
                        EditFileKotlin(
                            uri = uri,
                            edits = listOf(
                                EditTextKotlin(range = quickfix.range, text = quickfix.text),
                            ),
                        ),
                    ),
                ),
            )
        }

        // 3. CORRECTIFS DE TEXTE — ceux dont la plage COUVRE le point.
        for (quickfix in quickfixes) {
            if (move < quickfix.range.start || move > quickfix.range.end) continue
            plans.add(
                PlanActionKotlin(
                    title = quickfix.title,
                    kind = KindActionKotlin.FAST,
                    edits = listOf(
                        EditFileKotlin(
                            uri = uri,
                            edits = listOf(
                                EditTextKotlin(range = quickfix.range, text = quickfix.text),
                            ),
                        ),
                    ),
                ),
            )
        }
        return plans
    }
}
