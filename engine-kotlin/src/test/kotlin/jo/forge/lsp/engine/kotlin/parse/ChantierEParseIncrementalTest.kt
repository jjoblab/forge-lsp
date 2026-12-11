// forge-lsp — preuves de la re-parse incrémentale (chantier E du plan
// de parité Kotlin — docs/plan-parite-kotlin.md §5-E). Code NEUF jjoblab
// (clean-room). La preuve maîtresse est le CORPUS D'IDENTITÉ : sur les
// fichiers `.kt` du dépôt, la re-parse fenêtrée rend la MÊME forme rendue
// qu'une re-parse complète (genres, offsets, jetons propres, textes
// canoniques, commentaires de la racine) — les INDICES DE JETONS seuls en
// sont exclus (construction-interne, lus par aucun service — sondé) ;
// puis les preuves de MÉTHODE (la fenêtre ne couvre que la déclaration
// touchée) et de BANC AVANT/APRÈS (le coût d'une frappe sur les gros
// fichiers du dépôt).
package jo.forge.lsp.engine.kotlin.parse

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Le chantier E — la re-parse incrémentale par fenêtre de déclaration :
 * identité sur corpus (la preuve que l'incrémental ne change PAS l'arbre
 * rendu), méthodes (fenêtre bornée, repli honnête) et banc de latence.
 */
class ChantierEParseIncrementalTest {

    private companion object {
        /** Le parseur de la suite (sans état — une instance suffit). */
        private val PARSEUR = ParseurKotlin()

        /** Racine du corpus : le dépôt (même montage que la fiche 010). */
        private val ROOT: Path = run {
            var dir = Path.of(System.getProperty("user.dir")).toAbsolutePath()
            while (dir != null && !Files.isRegularFile(dir.resolve("settings.gradle.kts"))) {
                dir = dir.parent
            }
            checkNotNull(dir) { "settings.gradle.kts introuvable depuis ${Path.of(System.getProperty("user.dir"))}" }
        }

        /** Les exclusions de la fiche 010 (artefacts de build et de bancs). */
        private val EXCLUSIONS = setOf(
            ".git", "build", ".gradle", ".kotlin", ".oracle",
            "jarres", "bascule", "kit-bascule", "corpus-android-kotlin",
        )

        /** Tous les fichiers `.kt` du dépôt, en ordre stable. */
        private val CORPUS: List<Path> = run {
            Files.walk(ROOT).use { stream ->
                stream
                    .filter { it.toString().endsWith(".kt") }
                    .filter { path -> path.none { EXCLUSIONS.contains(it.toString()) } }
                    .sorted()
                    .toList()
            }
        }
    }

    // ------------------------------------------------------------------
    // La FORME RENDUE — la sérialisation comparée (indices de jetons
    // exclus : construction-interne, aucun service ne les lit).
    // ------------------------------------------------------------------

    /** La forme rendue d'un arbre : genres, offsets, jetons propres, textes canoniques, commentaires. */
    private fun rendered(node: NodeTree): String = buildString {
        append(node.kind.toString()).append('@').append(node.start).append("..").append(node.end)
        node.messageError?.let { append("!").append(it) }
        if (node.tokensPropres.isNotEmpty()) {
            append(" own=")
            node.tokensPropres.forEach { append(it.text).append("|") }
        }
        append(" can=").append(node.textCanonique)
        append(" comments=")
        node.comments.forEach { append(it.text).append("@").append(it.start).append("|") }
        append('\n')
        node.children.forEach { append(rendered(it)) }
    }

    /** La re-parse complète honnête (le chemin « AVANT » du banc). */
    private fun full(text: String): NodeTree = PARSEUR.tree(text, false).node

    /** L'édition : insère [char] à [offset] (frappe simulée). */
    private fun insert(text: String, offset: Int, char: Char): String =
        text.substring(0, offset) + char + text.substring(offset)

    /** L'édition : remplace 2 caractères par [offset, offset+2) par « yz ». */
    private fun replace(text: String, offset: Int): String =
        text.substring(0, offset) + "yz" + text.substring(minOf(offset + 2, text.length))

    /** L'édition : supprime le caractère à [offset]. */
    private fun delete(text: String, offset: Int): String =
        text.substring(0, offset) + text.substring(minOf(offset + 1, text.length))

    /** Le milieu de la PLUS GRANDE déclaration de premier niveau (l'intérieur STRICT). */
    private fun interiorOffset(node: NodeTree): Int {
        val child = node.children.filter { it.start < it.end }.maxByOrNull { it.end - it.start } ?: return -1
        return child.start + (child.end - child.start) / 2
    }

    // ------------------------------------------------------------------
    // L'IDENTITÉ SUR CORPUS — la preuve maîtresse du chantier.
    // ------------------------------------------------------------------

    /**
     * Le corpus d'identité : un fichier sur trois du dépôt, trois éditions
     * par fichier (insertion, remplacement, suppression au milieu de la
     * PLUS GRANDE déclaration de premier niveau) — la re-parse fenêtrée
     * rend la MÊME forme que la re-parse complète, la preuve que
     * l'incrémental ne déplace PAS un jeton.
     */
    @Test
    fun `identity - the windowed reparse renders the same tree as a full reparse`() {
        var checked = 0
        for (path in CORPUS.filterIndexed { index, _ -> index % 3 == 0 }) {
            val oldText = Files.readString(path)
            val oldTree = full(oldText)
            val offset = interiorOffset(oldTree)
            if (offset <= 0 || offset >= oldText.length) continue
            for (newText in listOf(insert(oldText, offset, 'x'), replace(oldText, offset), delete(oldText, offset))) {
                val expected = full(newText)
                val actual = IncrementalParse.reparse(oldText, oldTree, newText, false) { t, _ -> full(t.toString()) }
                assertEquals(rendered(expected), rendered(actual), "identity broken on ${path.fileName} at $offset")
                checked++
            }
        }
        assertTrue(checked > 100, "the corpus is large enough to be a proof : $checked")
    }

    /**
     * L'honnêté du REPLI : une édition FRONTIÈRE (à cheval sur deux
     * déclarations, dans les trivia du préambule) retombe sur la
     * re-parse complète — le résultat est IDENTIQUE de toute façon.
     */
    @Test
    fun `fallback - a boundary edit returns the full-reparse tree`() {
        val text = "class A {\n    fun one() = 1\n}\n\nfun two() = 2\n"
        val oldTree = full(text)
        // L'édition supprime le « } » de A et le saut de ligne : elle
        // touche la frontière (et la structure top-level peut changer).
        val newText = delete(text, text.indexOf("}"))
        val expected = full(newText)
        val actual = IncrementalParse.reparse(text, oldTree, newText, false) { t, _ -> full(t.toString()) }
        assertEquals(rendered(expected), rendered(actual))
    }

    // ------------------------------------------------------------------
    // LA MÉTHODE — la fenêtre ne re-parse QUE la déclaration touchée.
    // ------------------------------------------------------------------

    /**
     * La fenêtre bornée : cinq déclarations de premier niveau, une frappe
     * dans la DEUXIÈME — la re-parse ne consomme QUE la région de cette
     * déclaration (comptée de caractères re-parse's, le repli honnête
     * exclu par construction).
     */
    @Test
    fun `window - only the touched declaration is reparsed`() {
        val text = buildString {
            repeat(5) { index ->
                append("fun f$index(x: Int): Int {\n    val local = $index\n    return x + local\n}\n\n")
            }
        }
        val oldTree = full(text)
        val second = oldTree.children.first { it.start < it.end && it.textCanonique.startsWith("funf1") }
        // La frappe DANS LE CORPS de la deuxième déclaration (au milieu du
        // nom de sa locale — la tranche re-parse reste une déclaration valide).
        val offset = text.indexOf("local = 1") + 2

        var parsedChars = 0
        var calls = 0
        IncrementalParse.reparse(text, oldTree, insert(text, offset, 'x'), false) { content, _ ->
            calls++
            parsedChars += content.length
            full(content.toString())
        }
        assertEquals(1, calls, "the only reparse is the window slice")
        val windowSize = second.end - second.start
        assertTrue(
            parsedChars < text.length / 2,
            "the window is a fraction of the file : $parsedChars over ${text.length}",
        )
        assertEquals(windowSize + 1, parsedChars, "the slice is the declaration plus the inserted char")
    }

    // ------------------------------------------------------------------
    // LE BANC — la latence AVANT/APRÈS sur les gros fichiers du dépôt.
    // ------------------------------------------------------------------

    /**
     * Le banc de latence (mêmes protocole et bornes larges que la fiche
     * 021) : les CINQ plus gros `.kt` du dépôt, une frappe au milieu de
     * leur PLUS GRANDE déclaration — re-parse complète (« avant ») contre
     * re-parse fenêtrée (« après »). Les chiffres sont IMPRIMÉS pour le
     * journal ; la borne de santé (fenêtrée MOINS CHERE que complète) est
     * volontairement généreuse — le test chasse la régression, pas la microseconde.
     */
    @Test
    fun `bench - windowed reparse is cheaper than a full reparse on the biggest files`() {
        val bigFiles =
            CORPUS
                .filter { Files.size(it) > 40_000L }
                .sortedByDescending { Files.size(it) }
                .take(5)
        assertTrue(bigFiles.isNotEmpty(), "the depot has big Kotlin files")
        var fullNanos = 0L
        var windowedNanos = 0L
        for (path in bigFiles) {
            val oldText = Files.readString(path)
            val offset = interiorOffset(full(oldText))
            val newText = if (offset > 0) insert(oldText, offset, 'x') else oldText + 'x'
            val oldTree = full(oldText)

            // Échauffement JIT (un passage non compté de chaque voie).
            full(oldText)
            IncrementalParse.reparse(oldText, oldTree, newText, false) { t, _ -> full(t.toString()) }

            val t0 = System.nanoTime()
            repeat(3) { full(oldText) }
            fullNanos += System.nanoTime() - t0

            val t1 = System.nanoTime()
            repeat(3) {
                IncrementalParse.reparse(oldText, oldTree, newText, false) { t, _ -> full(t.toString()) }
            }
            windowedNanos += System.nanoTime() - t1
            println("[mesuré] ${path.fileName} (${oldText.length} chars) : full=${fullNanos / 1000} µs, windowed=${windowedNanos / 1000} µs (cumulés)")
        }
        println("[mesuré] chantier E — 3 re-parses par voie : full=$fullNanos ns, windowed=$windowedNanos ns")
        assertTrue(
            windowedNanos < fullNanos,
            "the windowed reparse is cheaper than the full reparse : $windowedNanos vs $fullNanos",
        )
    }
}
