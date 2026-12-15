// CodeIDE — aide à la signature d'un document Kotlin (module :kotlin, étage
// 6 vague 6d). Code NEUF jjoblab (contrat : fiches 051 et 018 du cahier
// lsp-kotlin/docs/cahier-specifications-kotlin/ — l'aide à la signature S1 : l'appel
// englobant le plus profond, les candidates projet ET classpath, l'arité
// compatible, le paramètre actif, la KDoc qui accompagne).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.AideSignatureKotlin
import jo.forge.lsp.engine.kotlin.api.SignatureKotlin
import jo.forge.lsp.engine.kotlin.documentation.DocumentationKotlin
import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.kt.KtClass
import jo.forge.lsp.engine.kotlin.parse.kt.KtDeclaration
import jo.forge.lsp.engine.kotlin.parse.kt.KtFile
import jo.forge.lsp.engine.kotlin.parse.kt.KtFunction
import jo.forge.lsp.engine.kotlin.parse.kt.KtObject
import jo.forge.lsp.engine.kotlin.resolve.CallableProject
import jo.forge.lsp.engine.kotlin.resolve.DescriptorsJvm
import jo.forge.lsp.engine.kotlin.resolve.Couches
import jo.forge.lsp.engine.kotlin.resolve.MarcheTypee
import jo.forge.lsp.engine.kotlin.resolve.MemberChainJvm
import jo.forge.lsp.engine.kotlin.resolve.TypeValue
import jo.forge.lsp.engine.kotlin.resolve.TypingBound
import jo.forge.lsp.engine.kotlin.resolve.UniversPreuves
import org.jetbrains.kotlin.kmp.lexer.KtTokens
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * Calcul de l'AIDE À LA SIGNATURE (pur — consulte les documents ouverts et
 * le snapshot du scan, appelé sous verrou de lecture).
 *
 * ## L'appel englobant (fiche 051)
 *
 * Le caret désigne une place dans une liste d'arguments : la chaîne des
 * appels ANCESTRES se parcourt du PLUS PROFOND au plus externe — le
 * premier qui porte des candidates gagne (l'appel niché prime). Un caret
 * HORS liste (avant la parenthèse, après l'appel FERMÉ) ne désigne rien :
 * silence (D3).
 *
 * ## Le paramètre actif (fiche 051)
 *
 * Zéro après la parenthèse ouvrante, +1 après chaque virgule (le compte
 * des arguments ÉCRITS avant le caret) ; un lambda FINAL en position
 * compte pour l'argument SUIVANT (le caret dans le littéral désigne la
 * place après les arguments de la liste).
 *
 * ## Les candidates (fiches 051/018)
 *
 * Le MEMBRE VIF de la classe englobante d'abord (le membre ombrage), puis
 * les FONCTIONS du projet (surcharges comprises — la signature ACTIVE est
 * l'arité compatible : assez de paramètres pour servir la place du caret,
 * les défauts élargissant l'arité légale), le CONSTRUCTEUR PRIMAIRE, puis
 * le CLASSPATH (appelables de premier niveau par l'index réel). Un appel
 * QUALIFIÉ (`v.setText(…)`) résout par le type du RÉCEPTEUR : la méthode
 * JVM de la vue (le bytecode ne nomme pas ses paramètres — types seuls).
 *
 * ## La KDoc des candidates (fiche 018)
 *
 * La candidate du document COURANT porte la KDoc de son arbre VIF ; une
 * candidate d'un fichier tiers OUVERT porte celle de l'arbre VIVANT (le
 * disque périmé n'est jamais consulté) ; une candidate d'un fichier FERMÉ
 * porte celle du PORT (lecture bornée au scan) ; la candidate du
 * CLASSPATH reste MUETTE (le bytecode ne porte pas de documentation, D3).
 */
internal object SignatureDocuments {

    /**
     * Rend l'aide à la signature au point demandé.
     *
     * @param cible le document ouvert visé ;
     * @param autres les autres documents ouverts (arbres VIVANTS) ;
     * @param scan le snapshot du scan publié (`null` sans rafraîchissement) ;
     * @param deplacement l'offset du caret ;
     * @param univers l'univers des preuves (modèle + index + vue JVM) ;
     * @return l'aide ; `null` hors appel ou sans candidate (silence D3).
     */
    internal fun signature(
        target: DocumentOpened,
        others: List<Pair<String, DocumentOpened>>,
        scan: ScanSources?,
        move: Int,
        univers: UniversPreuves?,
    ): AideSignatureKotlin? {
        // La chaîne des ancêtres du caret, du plus profond à la racine :
        // les APPELS s'y lisent dans l'ordre de priorité (le niché gagne).
        val chain = chainAncestors(target.tree.node, move).asReversed()
        for (node in chain) {
            if (node.kind != KtNodeTypes.CALL_EXPRESSION) continue
            val activeParam = parameterActive(node, move) ?: continue
            val candidates = candidates(target, others, scan, node, univers) ?: continue
            if (candidates.isEmpty()) continue
            // CHANTIER N — la signature ACTIVE écoute les arguments NOMMÉS :
            // les noms déjà fournis (`text = "Title"`) écartent les surcharges
            // qui ne les portent pas, le littéral de chaîne tranche les types
            // (`text: String` devant `text: AnnotatedString`), la PLUS COMPLÈTE
            // des survivantes l'emporte (la facture Compose : la surcharge
            // longue porte les paramètres nommés) — sans nom fourni, l'arité
            // tranche comme avant (la règle de la fiche 051).
            //
            // CHANTIER P — le paramètre actif suit le NOM : l'argument NOMMÉ
            // qui porte le caret (« color = Color.Black| ») désigne SON
            // paramètre dans la signature élue, même quand l'ordre d'écriture
            // diffère de l'ordre de la déclaration (l'index ORDINAL — la
            // place dans la liste — y montrait le mauvais : le caret sur
            // « color » en troisième position surlignait « modifier », le
            // terrain de l'éditeur de référence ne s'y trompe jamais). Le
            // nom en cours dit aussi le CHOIX de la surcharge : une candidate
            // sans ce nom s'écarte déjà.
            val nomCourant = nomArgumentAuCaret(target.text, node, move)
            val noms = nomsArgumentsNommes(target.text, node, move)
            val nomsChoix = if (nomCourant != null) noms + (nomCourant to false) else noms
            val active = signatureActive(candidates, activeParam, nomsChoix)
            return AideSignatureKotlin(
                signatures = candidates,
                signatureActive = active,
                parameterActive = parametreActifExact(
                    candidates,
                    active,
                    activeParam,
                    nomCourant,
                    noms,
                ),
            )
        }
        // Niveau 4 — L'APPEL OUVERT au caret (le miroir du moteur Java,
        // fiche 023) : le terrain de JoIDE (« Scaffold( sans signature » —
        // le caret vient de taper l'ouvrante, la récupération du parseur
        // ne dit pas encore la liste d'arguments). La fenêtre bornée en
        // amont lit l'ouvrante NON FERMÉE à profondeur nulle, le nom avant
        // elle, les virgules de profondeur nulle depuis — les candidates
        // se résolvent pareil (jamais une signature inventée hors appel).
        return signatureOuverte(target, others, scan, move, univers)
    }

    /** La fenêtre en amont du caret pour y lire l'appel ouvert (caractères). */
    private const val FENETRE_APPEL = 512

    /**
     * L'aide RÉPARÉE d'un APPEL OUVERT au caret (niveau 4, fiche 023 — le
     * miroir de `AideSignatures.variantsReparees` du moteur Java) : en
     * remontant du caret (fenêtre bornée — jamais le document entier),
     * l'ouvrante NON FERMÉE à profondeur nulle dit l'appel ; un
     * finisseur d'instruction avant elle coupe. Le nom de l'appel se lit
     * AVANT l'ouvrante (le mot, les quotes creusées comprises), le
     * paramètre actif compte les virgules de profondeur nulle depuis
     * l'ouvrante. Les candidates NUes se résolrent pareil — le membre
     * englobant, la fonction du projet, le constructeur primaire,
     * l'appelable de premier niveau du classpath.
     *
     * @param cible le document ouvert visé ;
     * @param autres les autres documents ouverts (arbres VIVANTS) ;
     * @param scan le snapshot du scan publié (`null` sans rafraîchissement) ;
     * @param deplacement l'offset du caret ;
     * @param univers l'univers des preuves (modèle + index + vue JVM) ;
     * @return l'aide ; `null` hors appel ouvert ou sans candidate (silence D3).
     */
    private fun signatureOuverte(
        target: DocumentOpened,
        others: List<Pair<String, DocumentOpened>>,
        scan: ScanSources?,
        move: Int,
        univers: UniversPreuves?,
    ): AideSignatureKotlin? {
        if (univers == null) return null
        val text = target.text
        if (move <= 0 || move > text.length) return null
        // L'APPEL OUVERT AU CARET — UNE SEULE PASSE AVANT (fenêtre bornée)
        // : les chaînes, caractères et commentaires ne comptent JAMAIS (la
        // virgule de « "Title, Body" » n'est pas un séparateur, la
        // parenthèse d'un littéral ne s'ouvre pas), la PILE des cadres
        // vivants garde l'ouvrante « ( » la plus INTERNE (le miroir de la
        // chaîne des ancêtres : l'appel niché gagne), les virgules ne
        // comptent que pour le cadre du DESSUS (celle d'un lambda ou
        // d'une collection imbriquée ne décale pas la place de l'appel),
        // les crochets et accolades poussent leurs cadres à eux (un
        // appel fermé sort de la pile — le caret après lui ne le sert
        // plus).
        val fenetre = maxOf(0, move - FENETRE_APPEL)
        var dansChaine = false
        var dansChar = false
        var dansLigne = false
        var dansBloc = false
        // Les cadres vivants : l'OUVRANTE des « ( » (−1 pour « [ », −2
        // pour « { » — seules les « ( » désignent un appel), les
        // VIRGULES comptées pour le cadre du dessus ET LEURS POSITIONS
        // (chantier P — le segment courant de l'appel ouvert s'y découpe
        // pour y lire l'argument nommé en cours).
        val pileOuvrante = ArrayDeque<Int>()
        val pileVirgule = ArrayDeque<Int>()
        val pilePositionsVirgule = ArrayDeque<MutableList<Int>>()
        var at = fenetre
        while (at < move) {
            val signe = text[at]
            val precedent = if (at > fenetre) text[at - 1] else ' '
            when {
                dansLigne -> if (signe == '\n') dansLigne = false
                dansBloc -> if (signe == '/' && precedent == '*') dansBloc = false
                dansChaine -> if (signe == '"' && precedent != '\\') dansChaine = false
                dansChar -> if (signe == '\'' && precedent != '\\') dansChar = false
                signe == '/' && at + 1 < move && text[at + 1] == '/' -> dansLigne = true
                signe == '/' && at + 1 < move && text[at + 1] == '*' -> dansBloc = true
                signe == '"' -> dansChaine = true
                signe == '\'' -> dansChar = true
                else -> when (signe) {
                    '(' -> {
                        pileOuvrante.addLast(at)
                        pileVirgule.addLast(0)
                        pilePositionsVirgule.addLast(mutableListOf())
                    }
                    '[' -> {
                        pileOuvrante.addLast(-1)
                        pileVirgule.addLast(0)
                        pilePositionsVirgule.addLast(mutableListOf())
                    }
                    '{' -> {
                        pileOuvrante.addLast(-2)
                        pileVirgule.addLast(0)
                        pilePositionsVirgule.addLast(mutableListOf())
                    }
                    ')', ']', '}' -> {
                        if (pileOuvrante.isNotEmpty()) {
                            pileOuvrante.removeLast()
                            pileVirgule.removeLast()
                            pilePositionsVirgule.removeLast()
                        }
                    }
                    ',' -> if (pileVirgule.isNotEmpty()) {
                        pileVirgule.addLast(pileVirgule.removeLast() + 1)
                        pilePositionsVirgule.last().add(at)
                    }
                }
            }
            at++
        }
        // L'ouvrante « ( » vivante la plus INTERNE (les cadres au-dessus
        // d'elle disent un lambda ou une collection — leurs virgules n'ont
        // pas compté pour l'appel).
        var ouvrante = -1
        var actif = 0
        var virgulesCadre: List<Int> = emptyList()
        for (cadre in pileOuvrante.indices.reversed()) {
            val ouvranteCadre = pileOuvrante[cadre]
            if (ouvranteCadre >= 0) {
                ouvrante = ouvranteCadre
                actif = pileVirgule[cadre]
                virgulesCadre = pilePositionsVirgule[cadre]
                break
            }
        }
        if (ouvrante < 0) return null
        // Le NOM de l'appel : le mot avant l'ouvrante (les espaces
        // sautés, les quotes creusées dépouillées).
        var finNom = ouvrante
        while (finNom > fenetre && text[finNom - 1].isWhitespace()) finNom--
        var debutNom = finNom
        while (debutNom > fenetre && (text[debutNom - 1].isLetterOrDigit()
                    || text[debutNom - 1] == '_' || text[debutNom - 1] == '`')) {
            debutNom--
        }
        if (debutNom == finNom) return null
        val nom = text.substring(debutNom, finNom).removeSurrounding("`")
        if (nom.isEmpty()) return null
        // LES CANDIDATES NUes de l'appel ouvert (la classe englobante du
        // CARET y porte le membre — la même portée que l'appel).
        val candidates = candidatesNues(target, others, scan, nom, univers, move) ?: return null
        if (candidates.isEmpty()) return null
        // CHANTIER P — l'appel ouvert écoute LUI AUSSI les arguments nommés
        // : le segment COURANT (depuis la dernière virgule de profondeur
        // nulle, ou l'ouvrante) porte le nom en cours (« color = Co| » →
        // « color »), les segments d'AVANT portent les noms déjà écrits —
        // la surcharge active s'y choisit, le paramètre surligné s'y
        // trouve par NOM (le miroir exact du chemin PARSÉ).
        val segmentCourant = text.substring(
            (virgulesCadre.lastOrNull()?.plus(1) ?: (ouvrante + 1)).coerceIn(0, move),
            move,
        )
        val nomSegment = nomArgumentNommeOf(segmentCourant)
        val nomsOuverts = LinkedHashMap<String, Boolean>()
        var borne = ouvrante + 1
        for (virgule in virgulesCadre) {
            val segment = text.substring(borne.coerceIn(0, virgule), virgule)
            nomArgumentNommeOf(segment)?.let { nomEcrit ->
                nomsOuverts[nomEcrit] = litteralChaineNu(segment.substringAfter('=', ""))
            }
            borne = virgule + 1
        }
        val nomsChoix = if (nomSegment != null) nomsOuverts + (nomSegment to false) else nomsOuverts
        val active = signatureActive(candidates, actif, nomsChoix)
        return AideSignatureKotlin(
            signatures = candidates,
            signatureActive = active,
            parameterActive = parametreActifExact(candidates, active, actif, nomSegment, nomsOuverts),
        )
    }

    /** Le nom d'un SEGMENT d'argument nommé (« color = Co » → « color » ; `null` sinon). */
    private fun nomArgumentNommeOf(segment: CharSequence): String? {
        // `name =` à l'OUVERTURE du segment, jamais `==` (la comparaison
        // « a == b » n'est pas un argument nommé) ni `=>` (la flèche).
        val match = Regex("^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*=(?!=|>)").find(segment) ?: return null
        val nom = match.groupValues[1]
        // Un mot-clé au début du segment n'est JAMAIS un nom d'argument
        // (« return = … » n'existe pas) — les mots du langage s'écartent.
        if (nom in MOTS_CLEFS_ARGUMENT) return null
        return nom
    }

    /** Le segment est-il un LITTÉRAL DE CHAÎNE NU (sans interpolation `$`) ? */
    private fun litteralChaineNu(valeur: CharSequence): Boolean =
        valeur.length >= 2 && valeur.startsWith("\"") && valeur.endsWith("\"") &&
            !valeur.contains('$')

    /** Les mots du langage qui ne sont jamais des noms d'argument. */
    private val MOTS_CLEFS_ARGUMENT: Set<String> = setOf(
        "return", "if", "for", "while", "when", "is", "as", "in", "throw", "object",
    )

    // ------------------------------------------------------------------
    // La signature ACTIVE (chantier N — les arguments nommés écoutent).
    // ------------------------------------------------------------------

    /**
     * Les ARGUMENTS NOMMÉS DÉJÀ ÉCRITS dans la liste d'arguments de
     * l'appel avant le caret (chantier N) : le nom de chacun, et si sa
     * valeur est un LITTÉRAL DE CHAÎNE (« text = "Title" ») — le
     * littéral tranche les types des surcharges (`text: String` devant
     * `text: AnnotatedString`).
     *
     * @param texte le texte VIVANT du document (la valeur d'un argument
     * s'y découpe à ses offsets EXACTS) ;
     * @param appel le nœud `CALL_EXPRESSION` ;
     * @param deplacement l'offset du caret ;
     * @return le nom de chaque argument nommé écrit vers son littéral
     * de chaîne (faux sinon, valeur absente comprise).
     */
    private fun nomsArgumentsNommes(texte: CharSequence, call: NodeTree, move: Int): Map<String, Boolean> {
        val list = call.children
            .firstOrNull { it.kind == KtNodeTypes.VALUE_ARGUMENT_LIST }
            ?: return emptyMap()
        val noms = LinkedHashMap<String, Boolean>()
        for (argument in list.children) {
            if (argument.kind != KtNodeTypes.VALUE_ARGUMENT) continue
            if (argument.end > move) continue
            val nameEcrit = argument.children
                .firstOrNull { it.kind == KtNodeTypes.VALUE_ARGUMENT_NAME }
                ?.textCanonique?.takeIf { it.isNotEmpty() } ?: continue
            val value = argument.children.lastOrNull {
                it.kind != KtNodeTypes.VALUE_ARGUMENT_NAME
            }
            // Le littéral de chaîne NU (sans interpolation `$`) : sa
            // valeur ne peut remplir qu'un paramètre `String` — le
            // texte se découpe à ses offsets EXACTS dans le document.
            val valueText = if (value != null && value.end > value.start &&
                value.end <= texte.length) {
                texte.subSequence(value.start, value.end).toString()
            } else {
                ""
            }
            val litteralChaine = valueText.length >= 2 &&
                valueText.startsWith("\"") && valueText.endsWith("\"") &&
                !valueText.contains('$')
            noms[nameEcrit] = litteralChaine
        }
        return noms
    }

    /**
     * La candidate ACTIVE de l'appel (chantier N) : SANS argument nommé
     * écrit, l'ARITÉ tranche comme toujours (la règle de la fiche 051 —
     * assez de paramètres pour servir la place du caret). AVEC des
     * arguments nommés, les surcharges qui ne portent pas TOUS les noms
     * écrits s'écartent, le littéral de chaîne écarte les types contraires
     * (`text = "Title"` ne remplit pas un `text: AnnotatedString`), et la
     * PLUS COMPLÈTE des survivantes l'emporte — la facture Compose : la
     * surcharge longue porte les paramètres nommés qui restent (le
     * terrain de l'éditeur de référence : « Text(text = "Title", mo… » y
     * montre la surcharge longue de Text).
     *
     * @param candidates les candidates de l'appel ;
     * @param activeParam l'index du paramètre actif ;
     * @param noms les arguments nommés écrits vers leur littéral de chaîne ;
     * @return l'index de la candidate active dans la liste.
     */
    private fun signatureActive(
        candidates: List<SignatureKotlin>,
        activeParam: Int,
        noms: Map<String, Boolean>,
    ): Int {
        if (noms.isEmpty()) {
            return candidates.indexOfFirst { it.parameters.size > activeParam }
                .takeIf { it >= 0 } ?: 0
        }
        fun porteLeNom(candidate: SignatureKotlin, nom: String): Boolean =
            candidate.parameters.any { parameterNameOf(it) == nom }
        fun porteLeTypeChaine(candidate: SignatureKotlin, nom: String): Boolean {
            val parameter = candidate.parameters.firstOrNull { parameterNameOf(it) == nom }
                ?: return false
            return parameterTypeOf(parameter) == "String"
        }
        // 1. Les candidates qui portent TOUS les noms écrits.
        val parNoms = candidates.filter { candidate ->
            noms.keys.all { porteLeNom(candidate, it) }
        }
        var pool = if (parNoms.isNotEmpty()) parNoms else candidates
        // 2. Le littéral de chaîne tranche les types.
        val litteraux = noms.filterValues { it }.keys
        if (litteraux.isNotEmpty()) {
            val parLitteral = pool.filter { candidate ->
                litteraux.all { porteLeTypeChaine(candidate, it) }
            }
            if (parLitteral.isNotEmpty()) pool = parLitteral
        }
        // 3. La place se sert (l'arité), puis 4. la PLUS COMPLÈTE.
        val parArity = pool.filter { it.parameters.size > activeParam }
        if (parArity.isNotEmpty()) pool = parArity
        val elue = pool.maxByOrNull { it.parameters.size } ?: return 0
        return candidates.indexOfFirst { it === elue }.takeIf { it >= 0 } ?: 0
    }

    /** Le NOM d'un paramètre rendu (« text: String » → « text »). */
    private fun parameterNameOf(rendered: String): String =
        rendered.substringBefore(':').trim()

    /**
     * Le NOM de l'argument NOMMÉ au caret (chantier P — le paramètre actif
     * suit le nom écrit) : l'argument de la liste qui CONTIENT le caret
     * (le premier qui ne finit pas avant lui) et qui porte un nom
     * (« color = Color.Black| » → « color »).
     *
     * @param texte le texte VIVANT du document ;
     * @param appel le nœud `CALL_EXPRESSION` ;
     * @param deplacement l'offset du caret ;
     * @return le nom de l'argument au caret ; `null` si le caret vit hors
     * argument (entre deux, sur la virgule) ou dans un argument positionnel.
     */
    private fun nomArgumentAuCaret(texte: CharSequence, call: NodeTree, move: Int): String? {
        val list = call.children
            .firstOrNull { it.kind == KtNodeTypes.VALUE_ARGUMENT_LIST }
            ?: return null
        val arguments = list.children.filter { it.kind == KtNodeTypes.VALUE_ARGUMENT }
        val courant = arguments.firstOrNull { it.end >= move } ?: return null
        if (courant.start > move) return null
        return courant.children
            .firstOrNull { it.kind == KtNodeTypes.VALUE_ARGUMENT_NAME }
            ?.textCanonique?.takeIf { it.isNotEmpty() }
    }

    /**
     * L'index EXACT du paramètre actif dans la signature élue (chantier P).
     *
     * L'ordre de préférence :
     *  1. le NOM au caret (« color = …| » → l'index de `color` dans la
     *     signature élue) — l'ordre d'écriture ne s'y compte pas, le nom
     *     tranche seul ;
     *  2. sans nom au caret mais avec des arguments nommés DÉJÀ ÉCRITS, la
     *     PROCHAINE PLACE : le premier paramètre qu'aucun argument écrit ne
     *     sert — les positionnels remplissent les places dans l'ordre, les
     *     nommés la leur (la sémantique Kotlin : le caret sur la virgule
     *     après `color = Red` attend le premier paramètre non servi, pas
     *     la position ordinale suivante) ;
     *  3. l'index ORDINAL d'avant (le repli de la fiche 051 — l'appel
     *     positionnel pur).
     *
     * @param candidates les candidates de l'appel ;
     * @param active l'index de la signature élue ;
     * @param activeParam l'index ordinal (le repli) ;
     * @param nomCourant le nom de l'argument au caret (`null` sinon) ;
     * @param noms les arguments nommés écrits avant le caret ;
     * @return l'index du paramètre à surligner dans la signature élue.
     */
    private fun parametreActifExact(
        candidates: List<SignatureKotlin>,
        active: Int,
        activeParam: Int,
        nomCourant: String?,
        noms: Map<String, Boolean>,
    ): Int {
        val signature = candidates.getOrNull(active) ?: return activeParam
        // 1. Le nom au caret tranche.
        if (nomCourant != null) {
            val index = signature.parameters.indexOfFirst { parameterNameOf(it) == nomCourant }
            if (index >= 0) return index
        }
        // 2. La prochaine place : le premier paramètre non servi.
        if (noms.isNotEmpty()) {
            val positionnels = (activeParam - noms.size).coerceAtLeast(0)
            val servis = HashSet<Int>()
            for (index in 0 until minOf(positionnels, signature.parameters.size)) {
                servis.add(index)
            }
            for (nom in noms.keys) {
                val index = signature.parameters.indexOfFirst { parameterNameOf(it) == nom }
                if (index >= 0) servis.add(index)
            }
            val libre = (0 until signature.parameters.size).firstOrNull { it !in servis }
            if (libre != null) return libre
        }
        // 3. Le repli ordinal.
        return activeParam
    }

    /** Le TYPE d'un paramètre rendu (« text: String » → « String » ; `null` sans deux-points). */
    private fun parameterTypeOf(rendered: String): String? =
        if (rendered.contains(':')) rendered.substringAfter(':').trim() else null

    // ------------------------------------------------------------------
    // La place du caret dans la liste d'arguments.
    // ------------------------------------------------------------------

    /**
     * Le paramètre ACTIF de l'appel au point demandé.
     *
     * @param appel le nœud `CALL_EXPRESSION` ;
     * @param deplacement l'offset du caret ;
     * @return l'index du paramètre actif ; `null` si le caret est HORS de
     * la liste (avant la parenthèse, après l'appel fermé).
     */
    private fun parameterActive(call: NodeTree, move: Int): Int? {
        val list = call.children.firstOrNull { it.kind == KtNodeTypes.VALUE_ARGUMENT_LIST } ?: return null
        val callee = call.children.firstOrNull { it.kind == KtNodeTypes.REFERENCE_EXPRESSION }
        val endCallee = callee?.end ?: call.start
        val lambda = call.children.firstOrNull { it.kind == KtNodeTypes.LAMBDA_ARGUMENT }
        // La liste est OUVERTE en (finCallee, fin) — le caret sur la
        // parenthèse fermante désigne ENCORE la dernière place, le caret
        // APRÈS l'appel fermé ne désigne plus rien (fiche 051 : silence).
        val inList = move > endCallee && move < list.end
        val inLambda = lambda != null && move >= lambda.start && move < lambda.end
        if (!inList && !inLambda) return null
        val arguments = list.children.filter { it.kind == KtNodeTypes.VALUE_ARGUMENT }
        return if (inLambda && !inList) {
            // Le lambda FINAL compte pour l'argument SUIVANT : la place
            // active est celle d'après les arguments de la liste.
            arguments.size
        } else {
            arguments.count { it.end <= move }
        }
    }

    // ------------------------------------------------------------------
    // Les candidates de l'appel.
    // ------------------------------------------------------------------

    /**
     * Les candidates de l'appel : QUALIFIÉ (le sélecteur d'un récepteur
     * typé — la méthode JVM ou le membre projet du récepteur) ou NU (le
     * membre vif de la classe englobante, la fonction du projet, le
     * constructeur primaire, l'appelable de premier niveau du classpath).
     */
    private fun candidates(
        target: DocumentOpened,
        others: List<Pair<String, DocumentOpened>>,
        scan: ScanSources?,
        call: NodeTree,
        univers: UniversPreuves?,
    ): List<SignatureKotlin>? {
        val name = call.children
            .firstOrNull { it.kind == KtNodeTypes.REFERENCE_EXPRESSION }
            ?.textCanonique.orEmpty()
        if (name.isEmpty()) return null
        if (univers == null) return null

        // Un appel QUALIFIÉ : le sélecteur d'une expression qualifiée — le
        // RÉCEPTEUR marche (son type porte la candidate).
        val qualifie = qualifieeCouvrante(target.tree.node, call)
        if (qualifie != null) {
            candidatesQualifies(target, call, name, qualifie, univers)?.let { return it }
        }
        return candidatesNues(target, others, scan, name, univers, call.start)
    }

    /**
     * Les candidates d'un appel NU (non qualifié) : le membre vif de la
     * classe englobante (la portée y vit — l'appel OUVERT du niveau 4 y
     * passe le CARET), les fonctions du projet, le constructeur primaire,
     * l'appelable de premier niveau du classpath.
     */
    private fun candidatesNues(
        target: DocumentOpened,
        others: List<Pair<String, DocumentOpened>>,
        scan: ScanSources?,
        name: String,
        univers: UniversPreuves,
        positionPortee: Int,
    ): List<SignatureKotlin>? {
        // Le MEMBRE VIF de la classe englobante (le membre ombrage le
        // premier niveau — `ranger()` dans sa classe).
        membersEnglobants(target, univers, positionPortee, name)?.let { return it }

        // Les FONCTIONS du projet (surcharges comprises).
        val functions = univers.model.callables(name, univers.pkg)
        if (functions.isNotEmpty()) {
            return functions.map { callable ->
                signatureOf(
                    name = name,
                    parameters = callable.parameters.map(::renderedParameter),
                    result = callable.typeResultNomme,
                    documentation = kdocCandidate(target, others, scan, callable.name, callable.uri, callable.isFunction),
                )
            }
        }

        // Le CONSTRUCTEUR PRIMAIRE d'une classe du projet.
        val type = univers.typeProjectEcrit(name)
        if (type != null && type.parametersPrimaire.isNotEmpty()) {
            return listOf(
                signatureOf(name, type.parametersPrimaire.map(::renderedParameter), null, null),
            )
        }
        if (type != null) {
            return listOf(
                signatureOf(name, type.parametersPrimaire.map(::renderedParameter), null, null),
            )
        }

        // Les APPELABLES de premier niveau du CLASSPATH (index réel — le
        // stdlib `listOf` ; la documentation reste MUETTE, bytecode D3).
        // La visibilité suit la PORTÉE Kotlin : le paquet du document,
        // les paquets IMPORTÉS par le document (`androidx.compose
        // .material3.Text` — l'import écrit rend l'appelable visible,
        // miroir du comportement IDE) et les paquets par défaut.
        val visible = pkgsVisible(target.tree, univers)
        val top = univers.index?.topPerName(name)
            ?.filter { it.pkg in visible }
            .orEmpty()
        if (top.isNotEmpty()) {
            return top.map { callable ->
                val parameters = callable.parameters.map { parameter ->
                    when {
                        parameter.name != null && parameter.type != null -> "${parameter.name}: ${parameter.type}"
                        parameter.type != null -> parameter.type
                        else -> parameter.name.orEmpty()
                    }
                }
                signatureOf(name, parameters, callable.typeResult, null)
            }
        }
        return null
    }

    /**
     * Les candidates d'un appel QUALIFIÉ : le type du RÉCEPTEUR porte la
     * candidate — projet (la clôture d'héritage) ou bibliothèque (la vue
     * JVM, descripteurs seuls).
     */
    private fun candidatesQualifies(
        target: DocumentOpened,
        call: NodeTree,
        name: String,
        qualifie: NodeTree,
        univers: UniversPreuves,
    ): List<SignatureKotlin>? {
        val receiver = qualifie.children.firstOrNull() ?: return null
        if (receiver.end > call.start) return null
        val region = regionContenant(target.tree.node, call.start)
        val link = MarcheTypee.Link(tree = target.tree, univers = univers, region = region)
        val stack = Couches.aPosition(target.tree, univers, link, call.start)
        val type = TypingBound.typeOfLexpression(receiver, univers, link, stack) ?: return null
        return when (type) {
            is TypeValue.Project -> {
                // Le membre DÉCLARÉ du type du projet (les paramètres y
                // sont portés) ; un membre seulement HÉRITÉ (clôture sans
                // paramètres lisibles) reste muet — jamais une signature
                // inventée (D3).
                val member = type.type.member(name) ?: return null
                if (member.kind != jo.forge.lsp.engine.kotlin.resolve.KindMemberProject.FUNCTION) return null
                listOf(
                    signatureOf(
                        name = name,
                        parameters = member.parameters.map(::renderedParameter),
                        result = member.typeResultNomme,
                        documentation = kdocOfDocument(target, name),
                    ),
                )
            }
            is TypeValue.Jvm -> {
                val view = univers.viewJvm ?: return null
                val chain = view.memberChain(univers.mapeJvm(type.fqcn), name) ?: return null
                // Le rendu EXACT depuis les descripteurs BRUTS du
                // PROPRIÉTAIRE DÉCLARANT : le `V` du void s'y rend
                // `Unit` (fiche 018 : `setText(CharSequence): Unit`) —
                // le dépouillement standard muet le void, la signature
                // ne se tait jamais sur lui.
                val methods = view.membersDeclares(chain.owner)
                    ?.members
                    ?.filter { !it.isField && it.name == name }
                    .orEmpty()
                if (methods.isNotEmpty()) {
                    return methods.map { method ->
                        val parameters = method.parameters().orEmpty().map(::nameSimple)
                        val result = resultJvm(method.descriptor)
                        signatureOf(name, parameters, result, null)
                    }
                }
                listOf(renderedJvm(chain, name))
            }
        }
    }

    /**
     * Le RETOUR d'un descripteur de méthode : `V` (void) se rend `Unit`
     * (fiche 018), un type d'objet son nom simple, un TABLEAU reste muet
     * (D3 — jamais un type inventé).
     */
    private fun resultJvm(descriptor: String): String? {
        val closing = descriptor.indexOf(')')
        if (closing < 0) return null
        return when (val reste = descriptor.substring(closing + 1)) {
            "V" -> "Unit"
            "" -> null
            else -> DescriptorsJvm.typeNu(reste)?.let(::nameSimple)
        }
    }

    /** Le rendu d'une méthode JVM : types SEULS (le bytecode ne nomme pas). */
    private fun renderedJvm(chain: MemberChainJvm, name: String): SignatureKotlin {
        val first = chain.signatures.firstOrNull()
            ?: return SignatureKotlin(name, emptyList(), null)
        return signatureOf(
            name = name,
            parameters = first.parameters.orEmpty().map(::nameSimple),
            result = first.result?.let(::nameSimple),
            documentation = null,
        )
    }

    /**
     * Les MEMBRES VIFS de la classe englobante de l'appel : la classe (ou
     * l'objet) la plus proche dans la chaîne des ancêtres porte le membre
     * du nom — le membre ombrage le premier niveau.
     */
    private fun membersEnglobants(
        target: DocumentOpened,
        univers: UniversPreuves,
        positionPortee: Int,
        name: String,
    ): List<SignatureKotlin>? {
        val englobante = chainAncestors(target.tree.node, positionPortee)
            .lastOrNull { it.kind == KtNodeTypes.CLASS || it.kind == KtNodeTypes.OBJECT_DECLARATION }
            ?: return null
        val nameClass = englobante.tokensPropres.firstOrNull { it.kind == KtTokens.IDENTIFIER }?.text ?: return null
        val type = univers.typeProjectEcrit(nameClass) ?: return null
        val members = type.members.filter { it.name == name && it.kind == jo.forge.lsp.engine.kotlin.resolve.KindMemberProject.FUNCTION }
        if (members.isEmpty()) return null
        return members.map { member ->
            signatureOf(
                name = name,
                parameters = member.parameters.map(::renderedParameter),
                result = member.typeResultNomme,
                documentation = kdocMemberEnglobant(target, name),
            )
        }
    }

    // ------------------------------------------------------------------
    // Les rendus.
    // ------------------------------------------------------------------

    /** L'étiquette d'une candidate du projet : `nom(params): Retour?`. */
    private fun labelProject(name: String, parameters: List<String>, result: String?): String =
        "$name(${parameters.joinToString(", ")})" + (result?.let { ": $it" } ?: "")

    /**
     * LA CANDIDATE COMPLÈTE (chantier N) : l'étiquette rendue ET les
     * décalages `[début, fin)` de chaque paramètre DANS l'étiquette —
     * calculés à la CONSTRUCTION (l'arithmétique du joint «, » — jamais
     * une recherche dans la chaîne qui se tromperait sur un type
     * sous-chaîne d'un autre) ; le client y lit l'étiquette LSP
     * `[start, end]` du paramètre et surligne l'actif sans re-découper
     * la ligne.
     */
    private fun signatureOf(
        name: String,
        parameters: List<String>,
        result: String?,
        documentation: String?,
    ): SignatureKotlin {
        val label = labelProject(name, parameters, result)
        val spans = mutableListOf<Pair<Int, Int>>()
        var cursor = name.length + 1
        for (parameter in parameters) {
            if (parameter.isNotEmpty()) {
                spans.add(cursor to cursor + parameter.length)
            }
            cursor += parameter.length + 2
        }
        return SignatureKotlin(label, parameters, documentation, spans)
    }

    /** Le rendu d'un paramètre du projet : `nom: Type` (le type écrit seul sinon). */
    private fun renderedParameter(parameter: jo.forge.lsp.engine.kotlin.resolve.ParameterProject): String = when {
        parameter.name != null && parameter.typeEcrit != null -> "${parameter.name}: ${parameter.typeEcrit}"
        parameter.typeEcrit != null -> parameter.typeEcrit
        parameter.name != null -> parameter.name
        else -> ""
    }

    /** Le nom SIMPLE d'un FQCN (`java.lang.CharSequence` → `CharSequence`). */
    private fun nameSimple(fqcn: String): String =
        fqcn.substringAfterLast('.').substringAfterLast('$')

    // ------------------------------------------------------------------
    // La visibilité des appelables du classpath.
    // ------------------------------------------------------------------

    /**
     * Les PAQUETS VISIBLES du document pour un appelable de premier
     * niveau du classpath : le paquet du document, les paquets IMPORTÉS
     * (directs et jokers — `import androidx.compose.material3.Text`
     * rend `androidx.compose.material3` visible, `import java.util.*`
     * rend `java.util` visible) et les paquets importés PAR DÉFAUT de la
     * spécification Kotlin.
     *
     * @param arbre l'arbre du document (ses directives d'import) ;
     * @param univers l'univers des preuves (le paquet du document) ;
     * @return l'ensemble des paquets où un appelable est visible.
     */
    internal fun pkgsVisible(tree: KtFile, univers: UniversPreuves): Set<String> {
        val visible = HashSet<String>(UniversPreuves.PKGS_DEFAUT)
        visible.add(univers.pkg)
        for (directive in tree.imports()) {
            val path = directive.nameQualifie() ?: continue
            if (directive.isJoker()) {
                // `import androidx.compose.material3.*` : le PAQUET est
                // visible tout entier.
                visible.add(path)
            } else {
                // `import androidx.compose.material3.Text` : le paquet
                // PORTEUR (le chemin moins la feuille) devient visible
                // pour SES appelables — la feuille peut être une fonction
                // top-level (`Text`), pas seulement un type.
                visible.add(path.substringBeforeLast('.', ""))
            }
        }
        return visible
    }

    // ------------------------------------------------------------------
    // La KDoc des candidates (fiche 018).
    // ------------------------------------------------------------------

    /**
     * La KDoc d'une candidate du projet : le document COURANT par son
     * arbre VIF, un fichier tiers OUVERT par son arbre VIVANT (le disque
     * périmé n'est jamais consulté), un fichier FERMÉ par le PORT (la KDoc
     * du scan).
     */
    private fun kdocCandidate(
        target: DocumentOpened,
        others: List<Pair<String, DocumentOpened>>,
        scan: ScanSources?,
        name: String,
        uri: String,
        isFunction: Boolean,
    ): String? {
        if (!isFunction) return null
        // Le document COURANT (l'URI vide de sa contribution).
        if (uri.isEmpty()) return kdocOfDocument(target, name)
        // Un fichier tiers OUVERT : l'arbre VIVANT évince le disque
        // périmé (fiche 018 — la KDoc vient de l'arbre vif).
        val tiers = others.firstOrNull { (uriDocument, _) -> uriDocument == uri }
        if (tiers != null) return kdocOfDocument(tiers.second, name)
        // Un fichier FERMÉ : la KDoc du PORT (lecture bornée au scan).
        return scan?.declaration(name)?.documentation
    }

    /** La KDoc d'une FONCTION NOMMÉE d'un arbre VIVANT (la plus proche). */
    private fun kdocOfDocument(document: DocumentOpened, name: String): String? {
        val declaration = HoverDocuments.declarationsRecursives(document.tree)
            .filterIsInstance<KtFunction>()
            .firstOrNull { it.name() == name }
            ?: return null
        return DocumentationKotlin.kdocOf(declaration, document.tree.node.comments)
    }

    /**
     * La KDoc du MEMBRE de la classe englobante : la déclaration VIVE de
     * la fonction nommée dans le document courant (la classe la plus
     * proche porte le membre — la KDoc vive de la fiche 018).
     */
    private fun kdocMemberEnglobant(target: DocumentOpened, name: String): String? =
        kdocOfDocument(target, name)

    // ------------------------------------------------------------------
    // La navigation.
    // ------------------------------------------------------------------

    /**
     * La chaîne des ancêtres du point (de la racine au plus profond).
     */
    private fun chainAncestors(root: NodeTree, position: Int): List<NodeTree> {
        val chain = mutableListOf<NodeTree>()
        var current: NodeTree = root
        chain.add(current)
        while (position >= current.start && position < current.end) {
            val child = current.children.firstOrNull {
                it.start <= position && position < it.end
            } ?: break
            chain.add(child)
            current = child
        }
        return chain
    }

    /**
     * L'expression QUALIFIÉE couvrante d'un appel (le sélecteur en
     * DERNIER enfant d'un `DOT_QUALIFIED_EXPRESSION`/
     * `SAFE_ACCESS_EXPRESSION`).
     */
    private fun qualifieeCouvrante(root: NodeTree, call: NodeTree): NodeTree? {
        val chain = chainAncestors(root, call.start)
        val index = chain.indexOf(call)
        if (index <= 0) return null
        val parent = chain[index - 1]
        if (parent.kind != KtNodeTypes.DOT_QUALIFIED_EXPRESSION &&
            parent.kind != KtNodeTypes.SAFE_ACCESS_EXPRESSION
        ) {
            return null
        }
        if (parent.children.lastOrNull() != call) return null
        return parent
    }

    /**
     * La RÉGION de portée contenant le point (miroir de la marche typée —
     * la fonction englobante dont les locales lient).
     */
    private fun regionContenant(root: NodeTree, position: Int): NodeTree? =
        chainAncestors(root, position).lastOrNull { it.kind == KtNodeTypes.FUN }
}
