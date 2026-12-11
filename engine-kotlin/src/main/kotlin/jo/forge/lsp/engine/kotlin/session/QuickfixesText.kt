// CodeIDE — correctifs de TEXTE d'un document (module :kotlin, étage 2
// vague 2f — fiche 016 du cahier). Code NEUF jjoblab (clean-room) : les
// familles « accès non sûr » (`?.`, `!!`, entourage `if (x != null)`) et
// « conversion de littéral » (changement de type + conversion fermée par
// famille). Le moteur RE-PROUVE le document — un correctif existe si et
// seulement si le diagnostic correspondant existe (alignement par
// construction, jamais un diagnostic périmé).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.QuickfixTextKotlin
import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.TokenRaw
import jo.forge.lsp.engine.kotlin.parse.kt.KtFile
import jo.forge.lsp.engine.kotlin.parse.kt.RangeText
import jo.forge.lsp.engine.kotlin.resolve.MarcheTypee
import jo.forge.lsp.engine.kotlin.resolve.TypingBound
import jo.forge.lsp.engine.kotlin.resolve.UniversPreuves
import org.jetbrains.kotlin.kmp.lexer.KtTokens
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * Les correctifs de texte (pur — aucun état, appelé sous verrou de
 * lecture) : chaque famille dérive SES diagnostics par les MÊMES
 * prédicats que la passe typée ([DiagnosticsTypage]) — l'alignement
 * « un correctif si et seulement si le diagnostic correspondant » tient
 * par construction (les deux marchent le même arbre avec les mêmes
 * gardes).
 *
 * ## Les familles (fiche 016)
 *
 * - **Accès non sûr** (`x.foo` à récepteur nominal nullable, hors garde)
 *   : « Accès sûr » remplace le POINT du segment par `?.` ; « Assertion
 *   non nulle » INSÈRE `!!` après le récepteur ; « Entourer » remplace
 *   l'INSTRUCTION entière par `if (x != null) { … }` (multi-ligne quand
 *   l'instruction s'étend sur plusieurs lignes, EN LIGNE quand elle
 *   partage sa ligne) — l'entourage n'est pas proposé au PREMIER NIVEAU
 *   sans bloc (D3).
 * - **Conversion de littéral** (propriété à type écrit d'une autre
 *   famille que son littéral) : « Changer le type » remplace le type
 *   écrit par la famille du littéral ; « Convertir » insère la
 *   conversion FERMÉE par famille (`.toInt()`, `.toString()`…) après le
 *   littéral — une cible NON PRIMITIVE ne reçoit que le changement de
 *   type, un type NULLABLE ou une conversion numérique légitime ne
 *   reçoivent RIEN (la passe n'émet pas, le correctif non plus).
 */
internal object QuickfixesText {

    /** Les conversions FERMÉES par famille (fiche 016 — matrice close). */
    private val CONVERSIONS: Map<String, String> = mapOf(
        "String to Int" to "toInt",
        "String to Long" to "toLong",
        "String to Double" to "toDouble",
        "Int to String" to "toString",
        "Long to String" to "toString",
        "Double to String" to "toString",
        "Boolean to String" to "toString",
        "Char to String" to "toString",
    )

    /** Les types PRIMITIFS (les autres cibles : changement de type seul). */
    private val PRIMITIFS: Set<String> = setOf(
        "String", "Int", "Long", "Double", "Float", "Boolean", "Char", "Short", "Byte",
    )

    /**
     * Calcule les correctifs du document.
     *
     * @param document le document ouvert (texte + arbre) ;
     * @param uri l'identifiant du document ;
     * @param univers l'univers des preuves (la même matière que la passe) ;
     * @return les correctifs en ordre du document ; liste vide sans
     * diagnostic corrigeable.
     */
    internal fun compute(
        document: DocumentOpened,
        uri: String,
        univers: UniversPreuves,
    ): List<QuickfixTextKotlin> {
        val quickfixes = mutableListOf<QuickfixTextKotlin>()
        val linkDocument = MarcheTypee.Link(tree = univers.tree, univers = univers, region = null)
        walk(document.tree.node, univers, linkDocument, document.text, document.tree.node, null, quickfixes)
        return quickfixes
    }

    /**
     * Les correctifs de la famille INUTILISÉ (chantier B2 du plan de
     * parité) — par SYNTAXE SEULE : la famille est servie même au régime
     * dégradé (sans guichet d'index, comme les imports), chaque candidat
     * de [DiagnosticsUnused.candidates] reçoit SON édition (un correctif
     * existe si et seulement si le diagnostic existe : la même liste, les
     * mêmes gardes — fiche 016).
     *
     * - **Local** : la déclaration se retire ENTIÈREMENT (granularité
     *   ligne — la ligne ne reste pas vide) ; si l'initialiseur PORTE UN
     *   APPEL (effet de bord possible), il DEMEURE en instruction : la
     *   déclaration se remplace par son initialiseur seul ; une propriété
     *   PAR DÉLÉGATION se retire entièrement (l'initialiseur d'un
     *   délégué n'est pas une instruction).
     * - **Paramètre** : le nom se renomme `_` (la convention d'intention
     *   de Kotlin — le paramètre demeure, la signature aussi).
     * - **Privé** : la déclaration se retire (granularité ligne) ET son
     *   KDoc ÉVENTUEL part avec elle (un commentaire de documentation
     *   orphelin n'a pas de raison d'être).
     */
    internal fun computeUnused(document: DocumentOpened): List<QuickfixTextKotlin> {
        val quickfixes = mutableListOf<QuickfixTextKotlin>()
        for (candidate in DiagnosticsUnused.candidates(document)) {
            when (candidate) {
                is DiagnosticsUnused.UnusedCandidate.Local -> {
                    val name = candidate.nameToken.text
                    if (initializerSideEffectFree(candidate.declaration)) {
                        quickfixes.add(
                            QuickfixTextKotlin(
                                title = "Retirer la variable « $name »",
                                range = removalRange(document.text, candidate.declaration, kdoc = null),
                                text = "",
                            ),
                        )
                    } else {
                        val initializer = initializerOf(candidate.declaration) ?: continue
                        quickfixes.add(
                            QuickfixTextKotlin(
                                title = "Retirer la variable « $name » (garder son initialiseur)",
                                range = RangeText(candidate.declaration.start, candidate.declaration.end),
                                text = document.text.substring(initializer.start, initializer.end),
                            ),
                        )
                    }
                }
                is DiagnosticsUnused.UnusedCandidate.Parameter -> {
                    // Le renommage en `_` n'est proposé que pour les
                    // paramètres de LAMBDA : un paramètre de fonction
                    // nommée peut être visé par un argument nommé à
                    // l'appel (« f(x = 1) ») — le renommer casserait
                    // l'appel (le diagnostic demeure seul).
                    if (!candidate.lambda) continue
                    val name = candidate.nameToken.text
                    quickfixes.add(
                        QuickfixTextKotlin(
                            title = "Renommer le paramètre « $name » en _",
                            range = RangeText(candidate.nameToken.start, candidate.nameToken.end),
                            text = "_",
                        ),
                    )
                }
                is DiagnosticsUnused.UnusedCandidate.Private -> {
                    val name = candidate.nameToken.text
                    val kind = if (candidate.isFunction) "fonction" else "propriété"
                    quickfixes.add(
                        QuickfixTextKotlin(
                            title = "Retirer la $kind privée « $name »",
                            range = removalRange(
                                document.text,
                                candidate.declaration,
                                kdoc = kdocAbove(document, candidate.declaration),
                            ),
                            text = "",
                        ),
                    )
                }
            }
        }
        return quickfixes
    }

    /**
     * L'INITIALISEUR d'une propriété : le dernier enfant significatif —
     * NI type écrit, NI liste de modificateurs, NI délégué, NI accesseur
     * (le miroir de [quickfixesConversion], fiche 016).
     */
    private fun initializerOf(declaration: NodeTree): NodeTree? {
        return declaration.children.lastOrNull {
            it.kind != KtNodeTypes.TYPE_REFERENCE &&
                it.kind != KtNodeTypes.MODIFIER_LIST &&
                it.kind != KtNodeTypes.PROPERTY_DELEGATE &&
                it.kind != KtNodeTypes.PROPERTY_ACCESSOR
        }
    }

    /**
     * L'initialiseur est-il SANS EFFET DE BORD VISIBLE : aucun APPEL dans
     * son sous-arbre (un appel peut muter, journaliser, lever — le
     * retrait d'une lecture pure est sûr, celui d'un appel ne l'est
     * pas). Une propriété PAR DÉLÉGATION se retire entière (l'initialiseur
     * d'un délégué n'est pas une instruction autonome).
     */
    private fun initializerSideEffectFree(declaration: NodeTree): Boolean {
        if (declaration.children.any { it.kind == KtNodeTypes.PROPERTY_DELEGATE }) return true
        val initializer = initializerOf(declaration) ?: return true
        return !containsKind(initializer, KtNodeTypes.CALL_EXPRESSION)
    }

    /** Le sous-arbre contient-il une production du genre donné ? */
    private fun containsKind(node: NodeTree, kind: com.intellij.platform.syntax.SyntaxElementType): Boolean {
        if (node.kind == kind) return true
        return node.children.any { containsKind(it, kind) }
    }

    /**
     * La plage de RETRAIT d'une déclaration (granularité LIGNE) : la
     * ligne entière part quand la déclaration y est SEULE (le retour à
     * la ligne avalé), la déclaration seule sinon ; le KDoc ÉVENTUEL
     * [kdoc] précède (parti avec elle).
     */
    private fun removalRange(text: CharSequence, declaration: NodeTree, kdoc: TokenRaw?): RangeText {
        var start = declaration.start
        var end = declaration.end
        if (kdoc != null) start = kdoc.start
        var lineStart = start
        while (lineStart > 0 && text[lineStart - 1] != '\n') lineStart--
        if (text.subSequence(lineStart, start).all { it.isWhitespace() }) start = lineStart
        var lineEnd = end
        while (lineEnd < text.length && text[lineEnd] != '\n') lineEnd++
        if (text.subSequence(end, lineEnd).all { it.isWhitespace() } && lineEnd < text.length) {
            end = lineEnd + 1
        }
        return RangeText(start, end)
    }

    /**
     * Le KDoc QUI PRÉCÈDE directement une déclaration : le dernier
     * commentaire de documentation (ouverture « slash-star-star ») du
     * document tel que SEUL du blanc sépare sa fin du début de la
     * déclaration (un commentaire ordinaire, une autre déclaration entre
     * les deux le détache — il ne part pas).
     */
    private fun kdocAbove(document: DocumentOpened, declaration: NodeTree): TokenRaw? {
        var found: TokenRaw? = null
        for (comment in document.tree.node.comments) {
            if (!comment.text.startsWith("/**")) continue
            if (comment.end > declaration.start) continue
            if (!document.text.subSequence(comment.end, declaration.start).all { it.isWhitespace() }) continue
            if (found == null || comment.end > found!!.end) found = comment
        }
        return found
    }

    /**
     * La marche des nœuds (les deux familles se rencontrent en profondeur).
     * La RÉGION suivie est la PREMIÈRE fonction/propriété ENGLOBANTE
     * (l'outermost — miroir de la passe typée : la liaison d'une fonction
     * couvre ses propriétés locales, les paramètres y vivent).
     */
    private fun walk(
        node: NodeTree,
        univers: UniversPreuves,
        link: MarcheTypee.Link,
        text: CharSequence,
        root: NodeTree,
        region: NodeTree?,
        quickfixes: MutableList<QuickfixTextKotlin>,
    ) {
        val regionCurrent = region ?: node.takeIf {
            it.kind == KtNodeTypes.FUN || it.kind == KtNodeTypes.PROPERTY
        }
        val linkCurrent = if (regionCurrent != null && regionCurrent !== region) {
            MarcheTypee.Link(tree = univers.tree, univers = univers, region = regionCurrent)
        } else {
            link
        }
        if (node.kind == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
            quickfixesAccesNonOn(node, univers, linkCurrent, text, root, quickfixes)
        }
        // Le chantier B1 (plan de parité Kotlin) : les trois RETRAITS de la
        // nullabilité redondante — les MÊMES gardes que la passe typée
        // (miroir exact : un plan n'existe que là où le diagnostic existe,
        // fiche 016).
        if (node.kind == KtNodeTypes.POSTFIX_EXPRESSION) {
            quickfixAssertionRedondante(node, univers, linkCurrent, quickfixes)
        }
        if (node.kind == KtNodeTypes.SAFE_ACCESS_EXPRESSION) {
            quickfixAppelSurRedondant(node, univers, linkCurrent, quickfixes)
        }
        if (node.kind == KtNodeTypes.BINARY_EXPRESSION) {
            quickfixElvisInutile(node, univers, linkCurrent, quickfixes)
        }
        if (node.kind == KtNodeTypes.PROPERTY) {
            quickfixesConversion(node, text, quickfixes)
        }
        node.children.forEach { walk(it, univers, linkCurrent, text, root, regionCurrent, quickfixes) }
    }

    // ------------------------------------------------------------------
    // Famille 1 : l'accès non sûr.
    // ------------------------------------------------------------------

    /** Les correctifs d'un accès non sûr (les MÊMES gardes que la passe). */
    private fun quickfixesAccesNonOn(
        node: NodeTree,
        univers: UniversPreuves,
        link: MarcheTypee.Link,
        text: CharSequence,
        root: NodeTree,
        quickfixes: MutableList<QuickfixTextKotlin>,
    ) {
        val receiver = node.children.firstOrNull() ?: return
        if (receiver.kind != KtNodeTypes.REFERENCE_EXPRESSION) return
        val name = receiver.textCanonique
        if (name.isEmpty()) return

        // Le type ÉCRIT nullable (miroir de [DiagnosticsTypage]) et les
        // gardes de non-nullité (un accès sûr ou une garde ne reçoit
        // RIEN, D3 — la passe n'émet pas, le correctif non plus).
        val typeEcrit = link(name, receiver.start)?.trim() ?: return
        if (!typeEcrit.substringBefore('<').trimEnd().endsWith("?")) return
        val raffinement = TypingBound.raffinementAuPoint(univers.tree, receiver.start, name)
        if (raffinement != null && (raffinement.nonNul || raffinement.typeName != null)) return

        // 1. « Accès sûr » : le POINT du segment (le plus profond porté
        //    par ce récepteur) devient `?.`.
        if (receiver.end < node.end) {
            quickfixes.add(
                QuickfixTextKotlin(
                    title = "Accès sûr : $name?.",
                    range = RangeText(receiver.end, receiver.end + 1),
                    text = "?.",
                ),
            )
        }

        // 2. « Assertion non nulle » : `!!` inséré après le récepteur.
        quickfixes.add(
            QuickfixTextKotlin(
                title = "Assertion non nulle : $name!!",
                range = RangeText(receiver.end, receiver.end),
                text = "!!",
            ),
        )

        // 3. « Entourer » : l'INSTRUCTION entière — seulement dans un
        //    BLOC (le premier niveau sans bloc n'est pas entourable, D3).
        instructionContenant(root, node)?.let { instruction ->
            // L'entourage MULTI-LIGNE est la FORME PAR DÉFAUT ; il est EN
            // LIGNE quand l'instruction PARTAGE SA LIGNE avec du contenu
            // voisin (frères sur la même ligne — le `;` du test de la
            // fiche) : le bloc généré épargne alors la ligne.
            val sharingSaLine = sharingSaLine(text, instruction)
            val entoure = if (sharingSaLine) {
                "if ($name != null) { " + extracted(text, instruction) + " }"
            } else {
                "if ($name != null) {\n" + extracted(text, instruction) + "\n}"
            }
            quickfixes.add(
                QuickfixTextKotlin(
                    title = "Entourer d'une garde de nullité : if ($name != null)",
                    range = RangeText(instruction.start, instruction.end),
                    text = entoure,
                ),
            )
        }
    }

    // ------------------------------------------------------------------
    // Famille 4 (chantier B1) : les RETRAITS de nullabilité redondante.
    // ------------------------------------------------------------------

    /**
     * Le retrait du `!!` redondant (miroir EXACT de
     * [DiagnosticsTyping.verifyAssertionRedondante] — mêmes gardes) :
     * l'OPÉRATION seule se retire, le récepteur demeure.
     */
    private fun quickfixAssertionRedondante(
        node: NodeTree,
        univers: UniversPreuves,
        link: MarcheTypee.Link,
        quickfixes: MutableList<QuickfixTextKotlin>,
    ) {
        val operation = node.children
            .firstOrNull { it.kind == KtNodeTypes.OPERATION_REFERENCE } ?: return
        if (operation.children.none { it.kind == KtTokens.EXCLEXCL }) return
        val receiver = node.children
            .firstOrNull { it.kind == KtNodeTypes.REFERENCE_EXPRESSION } ?: return
        val typeEcrit = DiagnosticsTyping.typeEcritNonNullConnu(receiver, univers, link) ?: return
        quickfixes.add(
            QuickfixTextKotlin(
                title = "Retirer l'assertion redondante (« $typeEcrit » est non nullable)",
                range = RangeText(operation.start, operation.end),
                text = "",
            ),
        )
    }

    /**
     * Le retrait du `?.` redondant (miroir EXACT de
     * [DiagnosticsTyping.verifyAppelSurRedondant]) : le JETON devient un
     * POINT simple.
     */
    private fun quickfixAppelSurRedondant(
        node: NodeTree,
        univers: UniversPreuves,
        link: MarcheTypee.Link,
        quickfixes: MutableList<QuickfixTextKotlin>,
    ) {
        val sur = node.children.firstOrNull { it.kind == KtTokens.SAFE_ACCESS } ?: return
        val receiver = node.children
            .firstOrNull { it.kind == KtNodeTypes.REFERENCE_EXPRESSION } ?: return
        val typeEcrit = DiagnosticsTyping.typeEcritNonNullConnu(receiver, univers, link) ?: return
        quickfixes.add(
            QuickfixTextKotlin(
                title = "Remplacer l'appel sûr par un point (« $typeEcrit » est non nullable)",
                range = RangeText(sur.start, sur.end),
                text = ".",
            ),
        )
    }

    /**
     * Le retrait du `?:` inutile (miroir EXACT de
     * [DiagnosticsTyping.verifyElvisInutile]) : l'OPÉRATION et la valeur
     * de DROITE se retirent — le binaire entier se remplace par sa seule
     * GAUCHE (une édition unique : de l'opération à la fin du nœud).
     */
    private fun quickfixElvisInutile(
        node: NodeTree,
        univers: UniversPreuves,
        link: MarcheTypee.Link,
        quickfixes: MutableList<QuickfixTextKotlin>,
    ) {
        val operation = node.children
            .firstOrNull { it.kind == KtNodeTypes.OPERATION_REFERENCE } ?: return
        if (operation.children.none { it.kind == KtTokens.ELVIS }) return
        val gauche = node.children
            .firstOrNull { it.kind == KtNodeTypes.REFERENCE_EXPRESSION } ?: return
        val typeEcrit = DiagnosticsTyping.typeEcritNonNullConnu(gauche, univers, link) ?: return
        quickfixes.add(
            QuickfixTextKotlin(
                title = "Retirer l'elvis inutile (« $typeEcrit » est non nullable)",
                range = RangeText(operation.start, node.end),
                text = "",
            ),
        )
    }

    /**
     * L'INSTRUCTION (l'enfant direct d'un BLOC) contenant le nœud ; `null`
     * au premier niveau sans bloc (D3 — pas d'entourage) : la marche
     * descend depuis la racine en gardant le DERNIER enfant de BLOC qui
     * couvre la cible.
     */
    private fun instructionContenant(root: NodeTree, target: NodeTree): NodeTree? {
        var result: NodeTree? = null
        fun descendre(node: NodeTree) {
            if (target.start < node.start || target.end > node.end) return
            if (node.kind == KtNodeTypes.BLOCK) {
                for (child in node.children) {
                    if (target.start >= child.start && target.end <= child.end) {
                        result = child
                        descendre(child)
                    }
                }
            } else {
                node.children.forEach(::descendre)
            }
        }
        descendre(root)
        return result
    }

    // ------------------------------------------------------------------
    // Famille 2 : la conversion de littéral.
    // ------------------------------------------------------------------

    /** Les correctifs d'une propriété à littéral hors famille (fiche 016). */
    private fun quickfixesConversion(
        property: NodeTree,
        text: CharSequence,
        quickfixes: MutableList<QuickfixTextKotlin>,
    ) {
        val reference = property.children.firstOrNull { it.kind == KtNodeTypes.TYPE_REFERENCE } ?: return
        val typeEcrit = nameTypeEcritOf(reference) ?: return
        val initializer = property.children.lastOrNull {
            it.kind != KtNodeTypes.TYPE_REFERENCE &&
                it.kind != KtNodeTypes.MODIFIER_LIST &&
                it.kind != KtNodeTypes.PROPERTY_DELEGATE &&
                it.kind != KtNodeTypes.PROPERTY_ACCESSOR
        } ?: return
        val familleLiteral = TypingBound.familleLiteral(initializer) ?: return
        if (familleLiteral == familleOfTypeEcrit(typeEcrit)) return
        if (familleOfTypeEcrit(typeEcrit) == "NUMERIQUE" && familleOfTypeEcrit(familleLiteral) == "NUMERIQUE") return

        // 1. « Changer le type » : le type écrit devient la famille du
        //    littéral (toujours proposé — cible primitive ou non).
        quickfixes.add(
            QuickfixTextKotlin(
                title = "Changer le type en $familleLiteral",
                range = RangeText(reference.start, reference.end),
                text = familleLiteral,
            ),
        )

        // 2. « Convertir » : la conversion FERMÉE par famille — cible
        //    PRIMITIVE seule (une cible non primitive reçoit le
        //    changement de type seul, D3).
        if (typeEcrit in PRIMITIFS) {
            CONVERSIONS["$familleLiteral to $typeEcrit"]?.let { conversion ->
                quickfixes.add(
                    QuickfixTextKotlin(
                        title = "Convertir le littéral : .$conversion()",
                        range = RangeText(initializer.end, initializer.end),
                        text = ".$conversion()",
                    ),
                )
            }
        }
    }

    /** Le nom simple du type écrit d'une référence (nullable déballée). */
    private fun nameTypeEcritOf(reference: NodeTree): String? {
        var holder: NodeTree = reference.children.firstOrNull { it.kind == KtNodeTypes.NULLABLE_TYPE } ?: reference
        if (holder.kind == KtNodeTypes.NULLABLE_TYPE) {
            holder = holder.children.firstOrNull { it.kind == KtNodeTypes.USER_TYPE } ?: return null
        }
        val user = holder.children.firstOrNull { it.kind == KtNodeTypes.USER_TYPE } ?: holder
        return user.textCanonique.substringBefore('<').substringBefore('?').trim().ifEmpty { null }
    }

    /** La famille d'un type écrit (miroir borné de la passe typée). */
    private fun familleOfTypeEcrit(name: String): String? = when (name) {
        "String" -> "String"
        "Int", "Long", "Short", "Byte", "Double", "Float" -> "NUMERIQUE"
        "Boolean" -> "Boolean"
        "Char" -> "Char"
        else -> null
    }

    /**
     * L'instruction PARTAGE-T-ELLE SA LIGNE : du contenu non blanc avant
     * elle sur sa ligne (après le retour précédent) ou après elle (avant
     * le retour suivant) — un point-virgule voisin, une accolade.
     */
    private fun sharingSaLine(text: CharSequence, instruction: NodeTree): Boolean {
        val bound = text.length
        var startLine = instruction.start
        while (startLine > 0 && text[startLine - 1] != '\n') startLine--
        if (text.substring(startLine, instruction.start).any { !it.isWhitespace() }) return true
        var endLine = instruction.end.coerceAtMost(bound)
        while (endLine < bound && text[endLine] != '\n') endLine++
        if (text.substring(instruction.end.coerceAtMost(bound), endLine).any { !it.isWhitespace() }) return true
        return false
    }

    /** L'extrait texte d'un nœud. */
    private fun extracted(text: CharSequence, node: NodeTree): String =
        text.substring(node.start.coerceIn(0, text.length), node.end.coerceIn(0, text.length))
}
