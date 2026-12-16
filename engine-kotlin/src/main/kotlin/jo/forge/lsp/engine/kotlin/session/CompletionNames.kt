// CodeIDE — complétion de NOM au point (module :kotlin, étage 3 vague 3a —
// ADR 0113 : le régime de repli honnête du pipeline ; le germe de la vague
// 2e/2f s'étend en propositions RICHES — natures, détails, mots-clés,
// auto-import des types du classpath). Code NEUF jjoblab (clean-room).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.NatureProposalKotlin
import jo.forge.lsp.engine.kotlin.api.ProposalKotlin
import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.kt.KtFile
import jo.forge.lsp.engine.kotlin.resolve.KindMemberInherited
import jo.forge.lsp.engine.kotlin.resolve.KindTypeProject
import jo.forge.lsp.engine.kotlin.resolve.MarcheTypee
import jo.forge.lsp.engine.kotlin.resolve.StackThis
import jo.forge.lsp.engine.kotlin.resolve.UniversPreuves
import jo.forge.lsp.engine.kotlin.resolve.ViewJvmMembers
import jo.forge.lsp.engine.kotlin.index.ViewCallables
import org.jetbrains.kotlin.kmp.lexer.KtTokens
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * Le régime de NOM (étage 3 — ADR 0113) : le caret vit dans un
 * identifiant SANS sélecteur qualifié — le régime de repli honnête du
 * pipeline. Les sources, dans l'ordre de rencontre :
 *
 *  1. les PARAMÈTRES et LOCALES de la région porteuse (portée de frappe) ;
 *  2. les MEMBRES du récepteur IMPLICITE (pile des this — `with`/`apply`,
 *     classes englobantes, objets anonymes) ;
 *  3. les TYPES du projet (nom simple) ;
 *  4. le catalogue KP8 (types bien connus des paquets par défaut) ;
 *  5. les APPELABLES de premier niveau de l'index (par préfixe, bornés) ;
 *  6. les TYPES du classpath par préfixe (auto-import : FQCN en détail et
 *     en import éditable) ;
 *  7. les MODÈLES VIVANTS (chantier H5 du plan de parité Kotlin —
 *     [CompletionTemplates] : les squelettes `fun`, `main`, `ifn`,
 *     `inn` à insertion multi-lignes, le modèle OMBRE le mot-clé nu) ;
 *  8. les MOTS-CLÉS du langage PAR POSITION (chantier D du plan de
 *     parité Kotlin — [CompletionKeywords] : la grammaire seule décide
 *     du jeu, l'arbre dit la position — racine, membre, instruction,
 *     expression ; le témoin du repli reste visible à préfixe vide,
 *     honnête sur SA position, fiche 043).
 *
 * Les sources INFINIES (index, classpath) ne se consultent qu'à préfixe
 * NON VIDE (le germe 2e est resté honnête : jamais l'avalanche du préfixe
 * vide — les mots-clés seuls y vivent).
 */
internal object CompletionNames {

    /** La limite des propositions de l'index par préfixe (miroir du germe 2e). */
    private const val LIMIT_INDEX: Int = 24

    /**
     * CHANTIER A/M — la borne des PAQUETS par nom d'appelable : un nom
     * porté par plusieurs paquets (le `Modifier` d'androidx à côté de
     * celui de java.lang.reflect) y survit en propositions DISTINCTES
     * — la borne contient l'avalanche des noms très portés.
     */
    private const val LIMIT_PKGS_PAR_NOM: Int = 3

    /**
     * V-A — la borne du catalogue KP8 à préfixe VIDE (ordre alphabétique
     * déterministe) : le plafond d'affichage laisse vivre le TÉMOIN
     * mots-clés du régime de repli (fiche 043) quand le catalogue s'élargit.
     */
    private const val LIMIT_CATALOG_VIDE: Int = 80

    /**
     * Les MOTS-CLÉS PAR POSITION (chantier D du plan de parité Kotlin —
     * [CompletionKeywords] : la table des positions vit là, la grammaire
     * seule décide des jeux).
     */
    private fun wordsKeysAt(tree: KtFile, move: Int): List<String> =
        CompletionKeywords.wordsAtPosition(tree, move)

    /**
     * Collecte les propositions du régime de NOM au point.
     *
     * @param arbre l'arbre du document ;
     * @param univers l'univers des preuves (document + scan + index) ;
     * @param liaison la liaison de la région porteuse ;
     * @param pile la pile des this au caret ;
     * @param deplacement l'offset du caret ;
     * @param index la vue des appelables (`null` = guichet muet) ;
     * @param vueJvm la vue JVM (`null` = pas d'annuaire de types) ;
     * @return les propositions (non filtrées par plafond — le pipeline
     * arrange) ; liste vide sans sources.
     */
    internal fun collect(
        tree: KtFile,
        univers: UniversPreuves,
        link: MarcheTypee.Link,
        stack: StackThis,
        move: Int,
        index: ViewCallables?,
        viewJvm: ViewJvmMembers?,
    ): List<ProposalKotlin> {
        val prefix = CompletionContexts.prefixAuPoint(tree.node, move)
        val proposals = LinkedHashMap<String, ProposalKotlin>()

        // CHANTIER C3 (plan de parité Kotlin) : les FQCN DÉJÀ EN
        // PORTÉE du document — les directives d'import écrites (chemins
        // qualifiés exacts) et le PAQUET du document ; les paquets par
        // DÉFAUT (kotlin.* et ses sous-paquets, java.lang.*) s'y
        // ajoutent (une classe de ces paquets s'accept SANS import).
        val importedPaths = tree.imports()
            .mapNotNull { it.nameQualifie() }
            .toSet()

        fun place(label: String, nature: NatureProposalKotlin, detail: String? = null, fqcnImport: String? = null) {
            if (label.isEmpty()) return
            if (prefix.isNotEmpty() && !label.startsWith(prefix, ignoreCase = true)) return
            // CHANTIER M — la CLÉ de déduplication distingue l'HOMONYME
            // par son FQCN d'import (le `Modifier` d'androidx.compose.ui
            // et celui de java.lang.reflect vivent ENSEMBLE — la référence
            // les montre tous deux, chacun avec son paquet sous le nom)
            // ; sans FQCN, le libellé seul demeure (l'ombre locale
            // l'emporte comme avant).
            val key = if (fqcnImport == null) label else "$label\u0000$fqcnImport"
            if (key in proposals) return
            // CHANTIER M — la portée par défaut suit la LISTE EXACTE des
            // paquets importés par défaut de la spécification (le
            // préfixe large « kotlin. » d'avant y rangeait kotlin.system
            // à tort — exitProcess EXIGE son import, le sortText du
            // client le dit hors portée).
            val candidatePackage = fqcnImport?.substringBeforeLast('.')
            val defaultImported = candidatePackage != null &&
                candidatePackage in UniversPreuves.PKGS_DEFAUT
            proposals[key] = ProposalKotlin(
                label = label,
                nature = nature,
                detail = detail,
                fqcnImport = fqcnImport,
                inScope = fqcnImport == null ||
                    fqcnImport in importedPaths ||
                    candidatePackage == univers.pkg ||
                    defaultImported,
            )
        }

        // 1. Les paramètres et locales de la région porteuse.
        for ((label, nature, detail) in localesAndParameters(tree.node, move)) {
            place(label, nature, detail)
        }

        // 2. Les membres du récepteur IMPLICITE (pile des this).
        for (member in stack.membersDetaillesSomeCouches) {
            when (member.kind) {
                KindMemberInherited.FUNCTION -> place(member.name, NatureProposalKotlin.FUNCTION)
                KindMemberInherited.PROPERTY ->
                    place(member.name, NatureProposalKotlin.PROPERTY, member.typeEcrit)
                KindMemberInherited.TYPE_NESTED -> place(member.name, NatureProposalKotlin.CLASSE)
            }
        }

        // 3. Les types du projet (nom simple — la nature fine se lit du
        // modèle par consultation : un nom simple peut être interface,
        // classe, objet ou enum).
        for (nameSimple in univers.model.typesPerNameSimple()) {
            place(nameSimple, natureOfTypeProject(univers, nameSimple))
        }

        // 3-bis. Les APPELABLES de premier niveau du projet (fiche 025 : la
        // complétion de nom dans un corps propose les déclarés par préfixe
        // — `charg` propose `chargerDonnees`).
        for (name in univers.model.namesCallables()) {
            place(name, NatureProposalKotlin.FUNCTION)
        }

        // 4. Le catalogue KP8 (types bien connus des paquets par défaut).
        //    V-A — à préfixe VIDE, la source se BORNE (ordre alphabétique
        //    déterministe, LIMITE_CATALOGUE_VIDE) : le plafond d'affichage
        //    doit laisser vivre le TÉMOIN mots-clés du régime de repli
        //    (fiche 043 — l'élargissement du catalogue par la vague V-A
        //    repoussait les mots-clés au-delà de la coupe).
        val catalog = if (prefix.isEmpty()) {
            UniversPreuves.CATALOG_TYPES_DEFAUT.sorted().take(LIMIT_CATALOG_VIDE)
        } else {
            UniversPreuves.CATALOG_TYPES_DEFAUT
        }
        for (name in catalog) {
            place(name, NatureProposalKotlin.CLASSE)
        }

        // Les sources INFINIES ne se consultent qu'à préfixe NON VIDE
        // (jamais l'avalanche du préfixe vide — miroir du germe 2e).
        if (prefix.isNotEmpty()) {
            // 5. Les appelables de premier niveau de l'index (bornés) —
            //    CHANTIER A/M : le FQCN D'IMPORT voyage avec la proposition
            //    (`androidx.compose.material3.Text`) : l'acceptation insère
            //    la directive (le resolve rend l'édition — le comportement
            //    « choisir Text ajoute l'import » de l'IDE), et CHAQUE
            //    PAQUET porte sa proposition (l'homonyme d'un autre paquet
            //    survit, son paquet se lit sous le nom).
            //    CHANTIER R — la FORME DE FONCTION de la référence (le
            //    terrain : « J'ai tapé Row il devrait afficher les
            //    fonctions comme dans [l'éditeur de référence] ») : le
            //    détail d'un APPELABLE DE FONCTION y porte ses PARAMÈTRES
            //    nommés décodés de @Metadata puis le type de retour
            //    (`(action: (Int) -> Unit): Unit` sous `repeat`) — le
            //    nom de la fonction seule ne suffit plus, la FACTURE
            //    complète se lit à droite de la rangée.
            if (index != null) {
                for (name in index.namesTopPerPrefix(prefix, LIMIT_INDEX)) {
                    val callables = index.topPerName(name)
                    val nature = when (callables.firstOrNull()?.kind) {
                        jo.forge.lsp.engine.kotlin.index.KindCallable.PROPERTY ->
                            NatureProposalKotlin.PROPERTY
                        else -> NatureProposalKotlin.FUNCTION
                    }
                    val paquetsVus = mutableSetOf<String>()
                    for (callable in callables) {
                        if (!paquetsVus.add(callable.pkg)) continue
                        place(name, nature, formeDAppelable(callable), "${callable.pkg}.$name")
                        if (paquetsVus.size >= LIMIT_PKGS_PAR_NOM) break
                    }
                }
            }

            // 6. Les types du classpath (auto-import : FQCN en détail ET en
            // import éditable — l'hôte arbitre par import).
            if (viewJvm != null) {
                for (fqcn in viewJvm.fqcnPerPrefix(prefix, LIMIT_INDEX)) {
                    place(fqcn.substringAfterLast('.'), NatureProposalKotlin.CLASSE, fqcn, fqcn)
                }
            }
        }

        // 7. Les MODÈLES VIVANTS (chantier H5 du plan de parité Kotlin) :
        //    les squelettes de frappe (`fun`, `main`, `ifn`, `inn`) se
        //    posent AVANT les mots-clés — le modèle OMBRE le mot-clé nu
        //    de son libellé (accepter `fun` rend le SQUELETTE : le nom,
        //    les parenthèses, le corps, le caret au nom).
        CompletionTemplates.place(tree, move, prefix, proposals)

        // 8. Les mots-clés PAR POSITION (le témoin du repli reste visible
        // à préfixe vide — le jeu dépend de la position : racine, membre,
        // instruction, expression ; fiche 043 + chantier D).
        wordsKeysAt(tree, move).forEach { place(it, NatureProposalKotlin.WORD_KEY) }

        return proposals.values.toList()
    }

    /**
     * La NATURE d'un type du projet par nom simple (interface ou classe —
     * objet, enum et classe Java se proposent comme classes).
     */
    private fun natureOfTypeProject(univers: UniversPreuves, nameSimple: String): NatureProposalKotlin {
        val type = univers.typeProjectOfNameEcrit(nameSimple) ?: return NatureProposalKotlin.CLASSE
        return if (type.kind == KindTypeProject.INTERFACE) {
            NatureProposalKotlin.INTERFACE
        } else {
            NatureProposalKotlin.CLASSE
        }
    }

    /**
     * La FORME D'AFFICHAGE d'un appelable de premier niveau (CHANTIER R —
     * la facture de fonction de la référence : « J'ai tapé Row il
     * devrait afficher les fonctions comme dans [l'éditeur de
     * référence] ») : les PARAMÈTRES nommés décodés de @Metadata puis
     * le type de retour — `(action: (Int) -> Unit): Unit` sous
     * `repeat`, la facture Compose `(content: @Composable () -> Unit)`
     * sous `Row`. Une PROPRIÉTÉ garde son type seul ; une FONCTION
     * sans paramètres décodés garde le type de retour seul (le
     * conservatisme D3 : un paramètre non démontrable ne s'invente
     * pas).
     *
     * @param appelable l'appelable de l'index ;
     * @return la forme de droite de la rangée ; `null` sans rien
     * démontrable.
     */
    private fun formeDAppelable(
        appelable: jo.forge.lsp.engine.kotlin.index.CallableKotlin,
    ): String? {
        val typeSeul = appelable.typeResult
        val parametres = appelable.parameters
        if (appelable.kind != jo.forge.lsp.engine.kotlin.index.KindCallable.FUNCTION ||
            parametres.isEmpty()
        ) {
            return typeSeul
        }
        val liste = parametres.joinToString(", ") { parametre ->
            val nom = parametre.name
            val type = parametre.type
            when {
                nom != null && type != null -> "$nom: $type"
                type != null -> type
                nom != null -> nom
                else -> ""
            }
        }
        val retour = typeSeul?.let { ": $it" } ?: ""
        return "($liste)$retour"
    }

    /**
     * Les LOCALES et PARAMÈTRES de la région porteuse du caret : les
     * paramètres de la fonction porteuse (toujours en portée) et les
     * propriétés LOCALES déclarées AVANT le caret (l'ombre interne gagne —
     * miroir de la liaison).
     *
     * @param racine la racine de l'arbre ;
     * @param deplacement l'offset du caret ;
     * @return les (libellé, nature, détail) en ordre du document.
     */
    private fun localesAndParameters(root: NodeTree, move: Int): List<Triple<String, NatureProposalKotlin, String?>> {
        val region = regionContenant(root, move) ?: return emptyList()
        val found = mutableListOf<Triple<String, NatureProposalKotlin, String?>>()

        // V-D — les paramètres des fonctions ENGLOBANTES : une propriété
        // LOCALE est une région propre, mais la portée Kotlin garde les
        // paramètres de la fonction porteuse visibles dans l'initialiseur
        // (KC-01 T3 : `val principale: Ecran = |` propose les paramètres
        // `accueil`/`titre` de la fonction). Les paramètres se lisent de
        // la plus profonde fonction englobante (l'ombre interne gagne).
        var functionPorteuse: NodeTree? = null
        fun findFunction(node: NodeTree, inRegion: Boolean) {
            if (inRegion && node.kind == KtNodeTypes.FUN) functionPorteuse = node
            if (move < node.start || move > node.end) return
            for (child in node.children) {
                findFunction(child, inRegion || node === region)
            }
        }
        // La marche depuis la racine : la dernière FUN couvrant le caret
        // (la plus profonde) gagne.
        fun walkFunctions(node: NodeTree) {
            if (move >= node.start && move <= node.end && node.kind == KtNodeTypes.FUN) {
                functionPorteuse = node
            }
            node.children.forEach(::walkFunctions)
        }
        walkFunctions(root)
        val porteuse = functionPorteuse
        val listParameters = porteuse?.children?.firstOrNull { it.kind == KtNodeTypes.VALUE_PARAMETER_LIST }
        for (parameter in listParameters?.children.orEmpty()) {
            if (parameter.kind != KtNodeTypes.VALUE_PARAMETER) continue
            val name = nameOfDeclaration(parameter) ?: continue
            found.add(Triple(name, NatureProposalKotlin.PARAMETER, typeEcritOf(parameter)))
        }

        // Les propriétés locales déclarées avant le caret (dans la région
        // OU dans la fonction porteuse — la portée de frappe).
        fun walk(node: NodeTree) {
            if (node.kind == KtNodeTypes.PROPERTY && node.end <= move) {
                nameOfDeclaration(node)?.let { name ->
                    found.add(Triple(name, NatureProposalKotlin.VARIABLE, typeEcritOf(node)))
                }
            }
            node.children.forEach(::walk)
        }
        if (porteuse != null) walk(porteuse) else walk(region)
        return found
    }

    /** Le nom déclaré d'un nœud (premier IDENTIFIER propre). */
    private fun nameOfDeclaration(node: NodeTree): String? =
        node.tokensPropres.firstOrNull { it.kind == KtTokens.IDENTIFIER }?.text

    /** Le type ÉCRIT d'une déclaration paramètre/propriété (`null` sinon). */
    private fun typeEcritOf(node: NodeTree): String? =
        node.children
            .firstOrNull { it.kind == KtNodeTypes.TYPE_REFERENCE }
            ?.textCanonique
            ?.takeIf { it.isNotEmpty() }

    /**
     * La RÉGION contenant le point : la plus profonde déclaration de
     * fonction ou de propriété (miroir du germe 2a — les paramètres et les
     * locales y vivent).
     */
    private fun regionContenant(root: NodeTree, move: Int): NodeTree? {
        var found: NodeTree? = null
        fun walk(node: NodeTree) {
            if (move < node.start || move > node.end) return
            if (node.kind == KtNodeTypes.FUN || node.kind == KtNodeTypes.PROPERTY) {
                found = node
            }
            node.children.forEach(::walk)
        }
        walk(root)
        return found
    }
}
