// forge-lsp — mémoïsation des diagnostics PAR DÉCLARATION (chantier G du
// plan de parité Kotlin — docs/plan-parite-kotlin.md §5-G). Code NEUF
// jjoblab (clean-room) : une frappe ne re-parcourt que les déclarations
// TOUCHÉES — les autres sont RÉ-ANCRÉES (les plages glissent du décalage
// de l'édition, les faits demeurent). Aucune citation de la référence de
// l'atelier dans le code (règle du propriétaire).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.DiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.SeverityKotlin
import jo.forge.lsp.engine.kotlin.api.TagDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.InformationLieeKotlin
import jo.forge.lsp.engine.kotlin.index.ViewCallables
import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.kt.RangeText
import jo.forge.lsp.engine.kotlin.resolve.ContributionFile
import jo.forge.lsp.engine.kotlin.resolve.StackThis
import jo.forge.lsp.engine.kotlin.resolve.StateScan
import jo.forge.lsp.engine.kotlin.resolve.ViewJvmMembers

/**
 * La passe SÉMANTIQUE mémoïsée PAR DÉCLARATION (chantier G) : le
 * multiplicateur du catalogue — trente codes ne coûtent plus une passe
 * complète à chaque frappe. Une déclaration INTACTE (même clé de forme,
 * mêmes noms déclarés au document, même univers) ne se re-VISITE pas :
 * ses diagnostics sont REPORTÉS avec leurs plages ré-ancrées (les
 * offsets relatifs au début de la déclaration glissent avec lui).
 *
 * ## Les trois gardes du memo (l'honnêteté d'abord)
 *
 * - **La SIGNATURE DU DOCUMENT** : les noms DÉCLARÉS n'importe où
 *   (la garde « jamais signalé » de la fiche 017), le paquet et la
 *   santé des directives d'import — un nom qui naît ou meurt dans une
 *   déclaration quelconque ré-ouvre TOUTE la passe (il peut taire un
 *   `kt.unresolved` d'une autre déclaration).
 * - **La VERSION DE L'UNIVERS** : le classpath, l'état du scan, les
 *   contributions des AUTRES documents ouverts — la session la
 *   avance à chaque mutation de son monde, un memo périmé ne sert
 *   jamais.
 * - **La CLÉ DE FORME PAR DÉCLARATION** : le genre, la structure
 *   relative (offsets au début de la déclaration, textes canoniques,
 *   messages d'erreur de syntaxe) — une déclaration touchée par
 *   l'édition change de clé et se re-visite ; une déclaration
 *   simplement DÉPLACÉE (l'édition au-dessus) garde sa clé : ses
 *   diagnostics se ré-ancrent.
 *
 * ## Ce que le memo assume (le même pari que la référence)
 *
 * Une édition qui change les MEMBRES d'une déclaration (un membre
 * ajouté à une classe) peut nourrir les sélecteurs d'une AUTRE
 * déclaration — le memo ne le voit pas tant que les gardes ne
 * bougent pas (le membre nouveau ne change ni les noms déclarés du
 * DOCUMENT, ni la clé de l'AUTRE déclaration) : la preuve s'y
 * guérit à la prochaine ré-ouverture (version, signature). C'est le
 * pari du rapport §2.3 : la mémoïsation par déclaration, ré-ancrage
 * des non-touchées — le même échange que la référence, assumé.
 *
 * Le compteur de visites ([visits]) sert la preuve du plan (« une
 * frappe dans un corps ne re-parcourt pas les autres déclarations »).
 */
internal class DiagnosticsByDeclaration {

    /**
     * Le mémo D'UN DOCUMENT : sa signature (noms + directives), la
     * version d'univers observée, et les diagnostics RELATIFS par clé
     * de forme de déclaration.
     */
    internal class MemoDocument {
        internal var signature: String? = null
        internal var versionUnivers: Long = -1L

        /** Le snapshot du scan OBSERVÉ (l'identité seule suffit — le scanneur publie des instantanés immuables). */
        internal var scanVu: Any? = null
        internal val parDeclaration = LinkedHashMap<String, List<DiagnosticRelative>>()
    }

    /**
     * Un diagnostic RELATIF au début de SA déclaration : le report
     * ré-ancre la plage au début courant de la déclaration (l'édition
     * au-dessus ne change que ça).
     */
    internal class DiagnosticRelative(
        val code: CodeDiagnosticKotlin,
        val severity: SeverityKotlin,
        val start: Int,
        val end: Int,
        val message: String,
        val tags: List<TagDiagnosticKotlin>,
        val linked: List<Triple<Int, Int, String>>,
    )

    /** Le compteur de visites de la DERNIÈRE passe (la preuve du plan). */
    internal var visits: Int = 0
        private set

    /**
     * Calcule les diagnostics sémantiques du document, chaque
     * déclaration visitée UNE SEULE FOIS tant que ses gardes tiennent.
     *
     * @param document le document ouvert (texte + arbre) ;
     * @param uri l'identifiant du document ;
     * @param contributionsScan les contributions du scan (le document
     * courant exclu) ;
     * @param etatScan l'état du scan des racines ;
     * @param index la vue des appelables du classpath (null : régime
     * dégradé, la passe se tait — le memo ne se bâtirait sur rien) ;
     * @param vueJvm la vue JVM des membres du classpath ;
     * @param memo le mémo DU DOCUMENT (la session le garde par URI) ;
     * @param versionUnivers la version courante de l'univers de la
     * session (le memo ne sert que s'il l'a OBSERVÉE) ;
     * @param scanVu le snapshot du scan COURANT au consult (son
     * identité — une publication fraîche du scanneur est un monde
     * neuf, le memo ne sert plus) ;
     * @return les diagnostics sémantiques en ordre du document ; liste
     * vide en régime dégradé (jamais d'exception).
     */
    internal fun compute(
        document: DocumentOpened,
        uri: String,
        contributionsScan: List<ContributionFile>,
        stateScan: StateScan,
        index: ViewCallables?,
        viewJvm: ViewJvmMembers?,
        memo: MemoDocument,
        versionUnivers: Long,
        scanVu: Any?,
    ): List<DiagnosticKotlin> {
        // Régime dégradé : le guichet est muet — AUCUNE preuve (le memo
        // ne se bâtit pas sur rien).
        if (index == null) return emptyList()

        val tree = document.tree
        val declarations = DiagnosticsSemantic.declarationsHighLevel(tree)
        val signature = signatureDocument(tree)

        visits = 0
        // Le memo ne sert que si SES gardes tiennent (signature et
        // univers) — sinon il se REBÂTIT entièrement (les clés
        // d'avant parlent d'un autre monde).
        val memoValable = memo.signature == signature &&
            memo.versionUnivers == versionUnivers &&
            memo.scanVu === scanVu
        val ancien = if (memoValable) LinkedHashMap(memo.parDeclaration) else LinkedHashMap()

        // La passe ne se paie que si une déclaration MANQUE — les
        // autres sont reportées, plages ré-ancrées.
        val cles = declarations.associateWith(::cleDeclaration)
        val manquantes = declarations.filter { ancien[cles.getValue(it)] == null }

        val reportes = mutableListOf<DiagnosticKotlin>()
        if (manquantes.isEmpty()) {
            for (declaration in declarations) {
                for (relative in ancien.getValue(cles.getValue(declaration))) {
                    reportes.add(relative.reancreer(anchorOf(declaration)))
                }
            }
            // Les gardes se posent pour la suite (le memo servait ou
            // le document est vide : rien à re-visiter).
            memo.signature = signature
            memo.versionUnivers = versionUnivers
            memo.scanVu = scanVu
        } else {
            // Les déclarations TOUCHÉES se re-visiten — et SEULES
            // elles : c'est le multiplicateur du catalogue (une frappe
            // dans un corps ne re-parcourt que ce corps).
            val contexts = DiagnosticsSemantic.contextsDocument(
                document, uri, contributionsScan, stateScan, index, viewJvm,
            )
            memo.parDeclaration.clear()
            memo.signature = signature
            memo.versionUnivers = versionUnivers
            memo.scanVu = scanVu
            for (declaration in declarations) {
                val cle = cles.getValue(declaration)
                val reportees = ancien[cle]
                if (reportees != null && declaration !in manquantes) {
                    memo.parDeclaration[cle] = reportees
                    for (relative in reportees) {
                        reportes.add(relative.reancreer(anchorOf(declaration)))
                    }
                    continue
                }
                val buffer = mutableListOf<DiagnosticKotlin>()
                DiagnosticsSemantic.visitDeclaration(
                    declaration, contexts, buffer,
                    stack = StackThis.VIDE,
                    path = emptyList(),
                    namesZone = emptySet(),
                    enteteBrisee = false,
                )
                visits++
                memo.parDeclaration[cle] = buffer.map { diagnostic ->
                    relativeOf(diagnostic, anchorOf(declaration))
                }
                reportes.addAll(buffer)
            }
        }

        // V-C — `@Suppress` SERVI (GK-021) : le filtre ne lit QUE
        // l'arbre — les diagnostics reportés s'y re-filtrent sans
        // rebâtir l'univers.
        return reportes
            .filterNot { DiagnosticsElargis.removedAt(tree, it.range.start, it.code.code) }
            .sortedBy { it.range.start }
    }

    // ------------------------------------------------------------------
    // Les gardes du memo.
    // ------------------------------------------------------------------

    /**
     * La signature du document : les noms DÉCLARÉS (la garde « jamais
     * signalé » — un nom qui naît ou meurt n'importe où ré-ouvre la
     * passe), le paquet et les DIRECTIVES d'import (une zone brisée
     * coupe la preuve d'absence pour tout le document — fiche 017).
     */
    private fun signatureDocument(tree: jo.forge.lsp.engine.kotlin.parse.kt.KtFile): String {
        val names = sortedSetOf<String>()
        collectNames(tree.node, names)
        val imports = tree.imports().joinToString(",") {
            it.nameQualifie().orEmpty() + "=" + it.alias()
        }
        return tree.directivePackage()?.nameQualifie().orEmpty() +
            "|" + imports +
            "|" + names.joinToString(",")
    }

    /** Les noms déclarés (toute profondeur — la garde de la fiche 017). */
    private fun collectNames(node: NodeTree, names: MutableSet<String>) {
        if (node.kind in jo.forge.lsp.engine.kotlin.resolve.UniversPreuves.KINDS_DECLARATION) {
            node.tokensPropres.firstOrNull {
                it.kind == org.jetbrains.kotlin.kmp.lexer.KtTokens.IDENTIFIER
            }?.text?.let { names.add(it) }
        }
        node.children.forEach { collectNames(it, names) }
    }

    /**
     * L'ANCRE DE CONTENU d'une déclaration : le début de son PREMIER
     * jeton propre — PAS le début de sa plage (le liant de la
     * grammaire COLLE les trivia de tête à la production suivante :
     * un commentaire au-dessus étend la plage de la déclaration SANS
     * changer son contenu — l'ancre de contenu, elle, ne bouge pas).
     */
    private fun anchorOf(node: NodeTree): Int {
        node.tokensPropres.firstOrNull()?.let { return it.start }
        node.children.firstOrNull()?.let { return anchorOf(it) }
        return node.start
    }

    /**
     * La clé de forme d'une déclaration : genres, offsets RELATIFS À
     * L'ANCRE DE CONTENU, textes canoniques et messages d'erreur —
     * tout ce que la passe lit de la déclaration. Une déclaration
     * intacte (même texte, même forme) garde sa clé à travers les
     * déplacements ET à travers les trivia de tête ; une déclaration
     * touchée la change.
     */
    private fun cleDeclaration(node: NodeTree): String {
        val sb = StringBuilder()
        val ancre = anchorOf(node)
        // La LIGNE PROPRE de la racine ne porte PAS ses offsets : le
        // liant de la grammaire colle les trivia de TÊTE à la
        // production (un commentaire au-dessus étend sa plage sans
        // toucher son contenu) — ses enfants relatifs à l'ancre de
        // contenu disent seuls la forme.
        fun walk(current: NodeTree, root: Boolean) {
            sb.append(current.kind.toString())
            if (!root) {
                sb.append('@').append(current.start - ancre)
                    .append("..").append(current.end - ancre)
            }
            current.messageError?.let { sb.append('!').append(it) }
            if (current.tokensPropres.isNotEmpty()) {
                sb.append('~')
                current.tokensPropres.forEach { sb.append(it.text).append('|') }
            }
            sb.append('\n')
            current.children.forEach { walk(it, false) }
        }
        walk(node, true)
        return sb.toString()
    }

    /** Le diagnostic relatif re-ancré à l'ancre de contenu COURANTE de sa déclaration. */
    private fun DiagnosticRelative.reancreer(anchor: Int): DiagnosticKotlin {
        return DiagnosticKotlin(
            code = code,
            severity = severity,
            range = RangeText(start = anchor + start, end = anchor + end),
            message = message,
            tags = tags,
            informationsLiees = linked.map {
                InformationLieeKotlin(
                    range = RangeText(start = anchor + it.first, end = anchor + it.second),
                    message = it.third,
                )
            },
        )
    }

    /** Le diagnostic absolu rendu RELATIF à l'ancre de contenu de sa déclaration. */
    private fun relativeOf(
        diagnostic: DiagnosticKotlin,
        anchor: Int,
    ): DiagnosticRelative {
        return DiagnosticRelative(
            code = diagnostic.code,
            severity = diagnostic.severity,
            start = diagnostic.range.start - anchor,
            end = diagnostic.range.end - anchor,
            message = diagnostic.message,
            tags = diagnostic.tags,
            linked = diagnostic.informationsLiees.map {
                Triple(
                    it.range.start - anchor,
                    it.range.end - anchor,
                    it.message,
                )
            },
        )
    }
}
