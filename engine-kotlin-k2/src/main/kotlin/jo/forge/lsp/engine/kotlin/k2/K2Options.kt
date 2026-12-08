// engine-kotlin-k2 — forge-lsp (lot L9, ADR 0011).
package jo.forge.lsp.engine.kotlin.k2

/**
 * Les réglages de l'étage 2 Kotlin (mission §7.4 : « délai d'activation
 * configurable ; interruption propre » et « budget mémoire respecté »).
 *
 * Les défauts dérivent des OPTIONS DU SERVEUR ([depuisServeur]) : le
 * budget du sous-processus est la MOITIÉ du plafond demandé (plancher
 * 256 Mo — le compilateur ne tient pas en dessous), réduit en mode basse
 * mémoire ; le délai d'activation coalesce les sauvegardes rapprochées
 * (une seule consultation par salve) ; le délai d'expiration borne chaque
 * consultation (interruption propre du sous-processus).
 *
 * @property budgetMemoireMo le tas du SOUS-PROCESSUS (-Xmx, en Mo) ;
 * @property delaiActivationMs le délai avant consultation après la
 *           sauvegarde (les sauvegardes rapprochées se coalescent) ;
 * @property delaiExpirationSecondes le délai au-delà duquel le
 *           sous-processus est interrompu (destroyForcibly).
 */
public data class K2Options(
    public val budgetMemoireMo: Int = 512,
    public val delaiActivationMs: Long = 200,
    public val delaiExpirationSecondes: Long = 90,
) {
    public companion object {
        /**
         * Les réglages dérivés des options du serveur (`--max-heap`,
         * `--low-memory`) : le compilateur vit dans un FILS, son budget
         * est distinct du tas du serveur — la moitié du plafond demandé
         * (plancher 256 Mo), 256 Mo en basse mémoire.
         */
        public fun depuisServeur(maxHeapMb: Int, lowMemory: Boolean): K2Options =
            K2Options(
                budgetMemoireMo = when {
                    lowMemory -> 256
                    maxHeapMb > 0 -> maxOf(256, maxHeapMb / 2)
                    else -> 512
                },
                delaiActivationMs = if (lowMemory) 500 else 200,
                delaiExpirationSecondes = if (lowMemory) 60 else 90,
            )
    }
}
