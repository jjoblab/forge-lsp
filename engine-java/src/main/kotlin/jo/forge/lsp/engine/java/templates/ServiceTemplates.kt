package jo.forge.lsp.engine.java.templates

import jo.forge.lsp.engine.java.completion.ContextCompletion
import jo.forge.lsp.engine.java.completion.KindContext
import jo.forge.lsp.engine.java.internal.ItemCompletion
import jo.forge.lsp.engine.java.internal.NatureItem
import jo.forge.lsp.engine.java.tools.EditText

/**
 * Intégration des gabarits dans le pipeline de complétion (étage N7 —
 * cahier fiche 029, niveau « intégration moteur »).
 *
 * Les gabarits s'injectent APRÈS l'arrangement D8 (la chaîne de peseurs et
 * le gel des têtes restent intacts — aucune régression de classement) :
 *  - VIVANTS : en genre NOM et position d'INSTRUCTION uniquement — la clé
 *    exacte (pertinence 2500) passe EN TÊTE de la liste, les clés
 *    partielles (100) restent DISCRÈTES en queue ; en genre CORPS_CLASSE
 *    (chantier D), la famille MODIFICATEURS (`psf`…) en position de
 *    MEMBRE — jamais ailleurs ;
 *  - POSTFIXES : en genre MEMBRE — l'item remplace le récepteur ET la clé
 *    (édition additionnelle de suppression), la conscience de type vient
 *    du binding du récepteur diagnostiqué par l'analyseur ;
 *  - ANTI-POLLUTION : préfixe vide, contexte d'import, position
 *    d'expression — AUCUN gabarit ne sort.
 */
public object ServiceTemplates {

    /** L'import du gabarit `Toast` (chantier D2 — l'insertion compilable). */
    private const val IMPORT_TOAST: String = "import android.widget.Toast;\n"

    /** L'import du gabarit `log*` (chantier D2 — la famille de logs). */
    private const val IMPORT_LOG: String = "import android.util.Log;\n"

    /**
     * Enrichit la liste ordonnée des items avec les gabarits du caret.
     *
     * @param items les items ordinaires, déjà arrangés (ordre D8, gel,
     *   plafond honnête).
     * @param contexte le contexte diagnostiqué au caret.
     * @param source la source ORIGINALE (les éditions additionnelles s'y
     *   expriment — jamais dans le système de la source marquée).
     * @param offset la position du caret dans la source originale.
     * @param contexteGabarits le contexte DYNAMIQUE des gabarits (méthode
     *   et classe courantes — chantier D) ; null = catalogue statique seul.
     * @return la liste enrichie (tête : postfixe ou vivante exacte ;
     *   queue : vivantes partielles).
     */
    public fun enrich(
        items: List<ItemCompletion>,
        context: ContextCompletion,
        source: String,
        offset: Int,
        contextTemplates: ContexteGabarits? = null,
    ): List<ItemCompletion> {
        val prefix = context.prefix
        if (prefix.isEmpty()) return items
        val startKey = (offset - prefix.length).coerceAtLeast(0)

        // Postfixes : `recepteur.cle` — genres de MEMBRE uniquement.
        if (context.kind == KindContext.MEMBER || context.kind == KindContext.MEMBER_STATIC) {
            val typeResolved = context.typeReceiver?.readableName()?.let { String(it) }
            val postfixes = TemplatesPostfixes.itemsFor(source, startKey, prefix, typeResolved)
            if (postfixes.isNotEmpty()) {
                val converted = postfixes.map { item ->
                    ItemCompletion(
                        label = item.key,
                        nature = NatureItem.EXTRACTED,
                        textInsertion = item.extracted,
                        extracted = true,
                        relevance = item.relevance,
                        editsAdditional = item.edits,
                    )
                }
                return converted + items
            }
            return items
        }

        // Vivants : genre NOM + position d'INSTRUCTION (garde textuelle).
        if (context.kind == KindContext.NAME && TemplatesLive.isPositionInstruction(source, startKey)) {
            val live = TemplatesLive.itemsFor(prefix, PositionTemplate.STATEMENT, contextTemplates)
            if (live.isEmpty()) return items
            val head = live.filter { it.relevance == TemplatesLive.RELEVANCE_EXACT }.map { item ->
                itemOfLive(item, source)
            }
            val queue = live.filter { it.relevance == TemplatesLive.RELEVANCE_PARTIAL }.map { item ->
                itemOfLive(item, source)
            }
            return head + items + queue
        }

        // CHANTIER D (plan de parité Java — D1 modificateurs) : genre
        // CORPS_CLASSE — la famille `psf`/`psfi`/`psfs`/`prsf` ET le
        // gabarit `logt` (champ TAG) vivent en position de MEMBRE —
        // jamais en position d'instruction (l'anti-pollution réciproque).
        if (context.kind == KindContext.BODY_CLASS) {
            val live = TemplatesLive.itemsFor(prefix, PositionTemplate.MEMBER, contextTemplates)
            if (live.isEmpty()) return items
            val head = live.filter { it.relevance == TemplatesLive.RELEVANCE_EXACT }.map { item ->
                itemOfLive(item, source)
            }
            val queue = live.filter { it.relevance == TemplatesLive.RELEVANCE_PARTIAL }.map { item ->
                itemOfLive(item, source)
            }
            return head + items + queue
        }

        return items
    }

    /**
     * L'item d'un gabarit vivant — les gabarits IMPORTATEURS (`Toast`,
     * `log*`) portent leur édition d'import additionnelle (l'insertion
     * compilable, P6).
     */
    private fun itemOfLive(item: ItemLive, source: String): ItemCompletion {
        val edits = when (item.template.key) {
            "Toast" -> listOf(EditText(AncreImport.ancre(source), 0, IMPORT_TOAST))
            "logd", "logi", "logw", "loge", "logm" -> listOf(EditText(AncreImport.ancre(source), 0, IMPORT_LOG))
            else -> emptyList()
        }
        return ItemCompletion(
            label = item.template.key,
            nature = NatureItem.EXTRACTED,
            textInsertion = item.template.extracted,
            extracted = true,
            relevance = item.relevance,
            editsAdditional = edits,
        )
    }
}
