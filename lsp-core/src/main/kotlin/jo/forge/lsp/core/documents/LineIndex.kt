package jo.forge.lsp.core.documents

import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range

/**
 * L'index de lignes d'un document : conversion positions LSP (0-based,
 * unités de code UTF-16) ↔ décalages. Les chaînes Kotlin SONT des suites
 * d'unités UTF-16 : `String.length` est exactement l'unité LSP par défaut.
 *
 * Tolérant par conception (§7 : analyse tolérante) : une position hors
 * bornes est ramenée à la borne la plus proche — jamais d'exception pour
 * un client léger.
 */
public class LineIndex public constructor(texte: String) {

    private val lignes: IntArray // index de début de chaque ligne
    public val text: String = texte

    init {
        val debuts = mutableListOf(0)
        for (index in texte.indices) {
            if (texte[index] == '\n') debuts.add(index + 1)
        }
        lignes = debuts.toIntArray()
    }

    /** Le nombre de lignes (une dernière ligne vide compte). */
    public val lineCount: Int
        get() = lignes.size

    /** Position → décalage (borné). */
    public fun offsetOf(position: Position): Int {
        val ligne = position.line.coerceIn(0, lignes.size - 1)
        val debut = lignes[ligne]
        val fin = if (ligne + 1 < lignes.size) lignes[ligne + 1] else text.length
        // Le caractère de fin de ligne n'est pas une position de caractère.
        val finSansRetour = when {
            fin > debut && text[fin - 1] == '\n' -> fin - 1
            else -> fin
        }
        return debut + position.character.coerceIn(0, finSansRetour - debut)
    }

    /** Décalage → position (borné). */
    public fun positionOf(offset: Int): Position {
        val borne = offset.coerceIn(0, text.length)
        var ligne = 0
        for (index in lignes.indices.reversed()) {
            if (lignes[index] <= borne) {
                ligne = index
                break
            }
        }
        return Position(ligne, borne - lignes[ligne])
    }

    /** La plage → couple de décalages (bornés). */
    public fun offsetsOf(range: Range): IntRange =
        offsetOf(range.start)..offsetOf(range.end)

    /** Le texte de la ligne [ligne] (sans le saut de ligne), borné. */
    public fun lineText(ligne: Int): String {
        if (ligne < 0 || ligne >= lignes.size) return ""
        val debut = lignes[ligne]
        val fin = if (ligne + 1 < lignes.size) lignes[ligne + 1] else text.length
        var finSansRetour = fin
        if (finSansRetour > debut && text[finSansRetour - 1] == '\n') finSansRetour--
        if (finSansRetour > debut && text[finSansRetour - 1] == '\r') finSansRetour--
        return text.substring(debut, finSansRetour)
    }
}
