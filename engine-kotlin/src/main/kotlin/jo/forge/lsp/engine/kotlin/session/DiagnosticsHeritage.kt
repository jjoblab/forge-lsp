// forge-lsp — diagnostics d'HÉRITAGE (chantier B3 du plan de parité
// Kotlin — docs/plan-parite-kotlin.md §5-B3). Code NEUF jjoblab
// (clean-room) : `kt.nothingToOverride` et `kt.overrideRequired` — les
// deux codes par la CLÔTURE des supertypes (le modèle du projet pour
// les liens écrits, la vue JVM pour les liens binaires). La discipline
// « preuve ou silence » (D3) gouverne chaque borne : un supertype écrit
// qui ne résout pas, un maillon binaire illisible, un enum — la chaîne
// est OUVERTE et la famille se TAIT (jamais un faux positif sur des
// membres inconnus).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.DiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.SeverityKotlin
import jo.forge.lsp.engine.kotlin.parse.NodeTree
import jo.forge.lsp.engine.kotlin.parse.kt.RangeText
import jo.forge.lsp.engine.kotlin.resolve.Clotures
import jo.forge.lsp.engine.kotlin.resolve.KindMemberProject
import jo.forge.lsp.engine.kotlin.resolve.TypeProject
import jo.forge.lsp.engine.kotlin.resolve.TypeValue
import jo.forge.lsp.engine.kotlin.resolve.UniversPreuves
import org.jetbrains.kotlin.kmp.lexer.KtTokens
import org.jetbrains.kotlin.kmp.parser.KtNodeTypes

/**
 * La passe HÉRITAGE d'une déclaration de type (pure — aucun état, appelée
 * sous verrou de lecture) : les deux familles du chantier B3.
 *
 * ## `kt.nothingToOverride` — le `override` qui ne trouve rien
 *
 * Un membre marqué `override` (dans le corps d'une classe, d'une
 * interface ou d'un objet) dont le nom ne se retrouve CHEZ AUCUN
 * supertype (la clôture des SUPERTYPES SEULS — le socle implicite
 * `Any` : `equals`, `hashCode`, `toString` — y compris au-delà des
 * clauses) : le `override` ne peut rien atteindre. Les bornes : la
 * chaîne de supertypes doit être FERMÉE (chaque clause écrite résout —
 * projet, import exact ou catalogue KP8 — sinon silence, D3) ;
 * l'appariement est au NOM (un homonyme dans un supertype éteint la
 * preuve — un faux NÉGATIF est toujours l'erreur de bon aloi) ; le
 * membre lui-même doit être sain (une erreur dans son sous-arbre le
 * tait).
 *
 * ## `kt.overrideRequired` — l'abstract non implémenté
 *
 * Une classe CONCRÈTE (ni interface — ses membres sont contractuels —
 * ni abstraite — l'implémenteur la fournira, ni enum — les constantes
 * implémentent dans leur propre corps) ou un objet (toujours concret)
 * dont la chaîne de supertypes déclare un membre ABSTRAIT (projet :
 * sans corps ; classpath : ACC_ABSTRACT du bytecode) que NI le corps de
 * la classe NI AUCUN maillon de la chaîne n'implémente (un
 * implémenteur intermédiaire le ferait — miroir kotlinc). Le
 * diagnostic frappe le NOM de la classe et liste les membres
 * manquants ; le correctif « implémenter les membres manquants »
 * (fiche 020) existe déjà à l'caret — le chantier ne lui touche pas.
 * Les bornes : la chaîne entière doit se FERMER (un maillon non résolu
 * ou illisible ouvre — silence) ; le CORPS de la classe doit être sain
 * (la liste des membres propres serait indigne) ; les membres
 * `TYPE_NESTED` (des types, pas des implémentations) sont ignorés ; le
 * socle binaire `java.lang.Object` est TERMINAL (ses membres concrets
 * sont connus — il n'ouvre pas la chaîne).
 */
internal object DiagnosticsHeritage {

    /** Le socle implicite d'`Any` — chaque type Kotlin en hérite. */
    private val SOCLE_ANY: Set<String> = setOf("equals", "hashCode", "toString")

    /** La borne de profondeur de la fermeture transitive. */
    private const val DEPTH_MAX: Int = 24

    /**
     * Calcule les diagnostics d'héritage de la déclaration de type.
     *
     * @param node la déclaration (CLASS nommée ou OBJECT_DECLARATION nommé) ;
     * @param univers l'univers des preuves (modèle + vue JVM) ;
     * @param diagnostics l'accumulateur des émissions.
     */
    internal fun verify(node: NodeTree, univers: UniversPreuves, diagnostics: MutableList<DiagnosticKotlin>) {
        val nameToken = node.tokensPropres.firstOrNull { it.kind == KtTokens.IDENTIFIER } ?: return
        val name = nameToken.text
        // Le corps est ABSENT pour la forme brève (`class C : I` — corps
        // VIDE par construction, la preuve y court pareil).
        val body = node.children.firstOrNull { it.kind == KtNodeTypes.CLASS_BODY }
        val clauses = clausesSuperTypes(node)
        val isInterface = node.tokensPropres.any { it.kind == KtTokens.INTERFACE_KEYWORD }
        val isEnum = node.tokensPropres.any { it.kind == KtTokens.ENUM_MODIFIER }
        val isAbstract = node.children
            .filter { it.kind == KtNodeTypes.MODIFIER_LIST }
            .any { list -> list.children.any { it.kind == KtTokens.ABSTRACT_MODIFIER } }

        // La chaîne : TOUTES les clauses écrites doivent résoudre (une
        // clause introuvable ouvre l'univers des preuves — D3, silence).
        val resolved = clauses.map { univers.supertypeResolved(it) }
        if (clauses.isNotEmpty() && resolved.any { it == null }) return

        // ── kt.nothingToOverride : la clôture des SUPERTYPES SEULS.
        if (!isEnum) {
            val superClosure = Clotures.clotureOfSupertypes(
                univers,
                resolved.filterNotNull(),
                emptyList(),
            ) ?: return
            val superNames = superClosure.members.keys + SOCLE_ANY
            for (member in body?.children.orEmpty()) {
                if (member.kind != KtNodeTypes.FUN && member.kind != KtNodeTypes.PROPERTY) continue
                if (!subTreeClean(member)) continue
                if (!memberOverride(member)) continue
                val memberName = member.tokensPropres
                    .firstOrNull { it.kind == KtTokens.IDENTIFIER } ?: continue
                if (memberName.text in superNames) continue
                diagnostics.add(
                    DiagnosticKotlin(
                        code = CodeDiagnosticKotlin.NOTHING_TO_OVERRIDE,
                        severity = SeverityKotlin.ERROR,
                        range = RangeText(memberName.start, memberName.end),
                        message = "« ${memberName.text} » ne remplace rien : aucun supertype ne déclare " +
                            "un membre de ce nom — retirez le modificateur `override` ou résolvez le supertype",
                        tags = emptyList(),
                        informationsLiees = emptyList(),
                    ),
                )
            }
        }

        // ── kt.overrideRequired : les abstraits non implémentés d'un type CONCRET.
        if (isInterface || isEnum || isAbstract) return
        if (body != null && !subTreeClean(body)) return
        val ownMembers = body?.children.orEmpty()
            .filter { it.kind == KtNodeTypes.FUN || it.kind == KtNodeTypes.PROPERTY }
            .mapNotNull { it.tokensPropres.firstOrNull { t -> t.kind == KtTokens.IDENTIFIER }?.text }
            .toSet()

        // La marche des drapeaux (abstrait / concret) sur la chaîne entière.
        val flags = HashMap<String, MemberFlags>()
        for (link in resolved.filterNotNull()) {
            if (!walkLink(link, univers, flags, HashSet(), 0)) return
        }
        val missing = flags.entries
            .filter { (memberName, memberFlags) ->
                memberFlags.isAbstract && !memberFlags.isConcrete && memberName !in ownMembers
            }
            .map { it.key }
            .sorted()
        if (missing.isEmpty()) return
        val rendered = missing.joinToString(", ") { memberName ->
            if (flags[memberName]!!.isFunction) "$memberName()" else memberName
        }
        diagnostics.add(
            DiagnosticKotlin(
                code = CodeDiagnosticKotlin.OVERRIDE_REQUIRED,
                severity = SeverityKotlin.ERROR,
                range = RangeText(nameToken.start, nameToken.end),
                message = "La classe « $name » doit implémenter le(s) membre(s) abstrait(s) : " +
                    "$rendered (override exigé)",
                tags = emptyList(),
                informationsLiees = emptyList(),
            ),
        )
    }

    /** Le `override` est-il écrit dans la liste de modificateurs du membre ? */
    private fun memberOverride(member: NodeTree): Boolean {
        return member.children
            .filter { it.kind == KtNodeTypes.MODIFIER_LIST }
            .any { list -> list.children.any { it.kind == KtTokens.OVERRIDE_MODIFIER } }
    }

    /** Les CLAUSES de supertypes écrites d'une déclaration de type. */
    private fun clausesSuperTypes(node: NodeTree): List<String> {
        val result = mutableListOf<String>()
        val list = node.children.firstOrNull { it.kind == KtNodeTypes.SUPER_TYPE_LIST } ?: return result
        for (entry in list.children) {
            if (entry.kind != KtNodeTypes.SUPER_TYPE_ENTRY &&
                entry.kind != KtNodeTypes.SUPER_TYPE_CALL_ENTRY
            ) {
                continue
            }
            // Le nom écrit : le TYPE_REFERENCE (l'entrée d'appel porte le
            // sien dans le callee du constructeur) puis le USER_TYPE —
            // le miroir de la lecture du correctif « membres manquants ».
            val reference = entry.children
                .firstOrNull { it.kind == KtNodeTypes.CONSTRUCTOR_CALLEE }
                ?.children?.firstOrNull { it.kind == KtNodeTypes.TYPE_REFERENCE }
                ?: entry.children.firstOrNull { it.kind == KtNodeTypes.TYPE_REFERENCE }
                ?: continue
            val user = reference.children.firstOrNull { it.kind == KtNodeTypes.USER_TYPE } ?: continue
            val name = user.textCanonique.substringBefore('<').trim().removeSuffix("?").trim()
            if (name.isNotEmpty()) result.add(name)
        }
        return result
    }

    /** Un drapeau PAR NOM : un maillon déclare-t-il le membre ABSTRAIT ? un autre le fournit-il CONCRET ? */
    private class MemberFlags {
        var isAbstract: Boolean = false
        var isConcrete: Boolean = false
        var isFunction: Boolean = false
    }

    /**
     * La marche des drapeaux sur un maillon résolu : PROJET (membres du
     * modèle + récursion sur les clauses écrites) ou CLASSPATH (bytecode :
     * ACC_ABSTRACT des méthodes, propriétés dérivées CONCRÈTES, chaîne de
     * la superclasse et des interfaces). Toute clause non résolue, tout
     * maillon illisible : la chaîne est OUVERTE (`false` — silence, D3).
     */
    private fun walkLink(
        link: TypeValue,
        univers: UniversPreuves,
        flags: HashMap<String, MemberFlags>,
        visited: HashSet<String>,
        depth: Int,
    ): Boolean {
        if (depth > DEPTH_MAX) return false
        return when (link) {
            is TypeValue.Project -> walkProject(link.type, univers, flags, visited, depth)
            is TypeValue.Jvm -> walkJvmLink(link.fqcn, univers, flags, visited, depth)
        }
    }

    /** La marche d'un maillon PROJET. */
    private fun walkProject(
        type: TypeProject,
        univers: UniversPreuves,
        flags: HashMap<String, MemberFlags>,
        visited: HashSet<String>,
        depth: Int,
    ): Boolean {
        if (depth > DEPTH_MAX) return false
        if (!visited.add("p:${type.fqcn}")) return true
        for (member in type.members) {
            if (member.kind == KindMemberProject.TYPE_NESTED) continue
            val entry = flags.getOrPut(member.name) { MemberFlags() }
            entry.isFunction = member.kind == KindMemberProject.FUNCTION
            if (member.isAbstrait) entry.isAbstract = true else entry.isConcrete = true
        }
        for (nameWritten in type.supertypesEcrits) {
            val link = univers.supertypeResolved(nameWritten) ?: return false
            if (!walkLink(link, univers, flags, visited, depth + 1)) return false
        }
        return true
    }

    /** La marche d'un maillon CLASSPATH (bytecode par la vue JVM). */
    private fun walkJvmLink(
        fqcn: String,
        univers: UniversPreuves,
        flags: HashMap<String, MemberFlags>,
        visited: HashSet<String>,
        depth: Int,
    ): Boolean {
        if (depth > DEPTH_MAX) return false
        if (!visited.add("j:$fqcn")) return true
        val view = univers.viewJvm ?: return false
        val declares = view.membersDeclares(fqcn)
            ?: view.membersDeclares(univers.mapeJvm(fqcn))
            ?: return false
        for (member in declares.members) {
            if (member.isField) continue // un champ n'implémente pas un abstrait
            val entry = flags.getOrPut(member.name) { MemberFlags() }
            entry.isFunction = true
            if (member.isAbstrait) entry.isAbstract = true else entry.isConcrete = true
        }
        for (property in declares.propertiesDerivees) {
            // Une propriété dérivée (getter) — toujours CONCRÈTE.
            val entry = flags.getOrPut(property.name) { MemberFlags() }
            entry.isConcrete = true
        }
        // Le socle binaire est TERMINAL : ses membres concrets sont
        // universellement connus — il n'ouvre pas la chaîne.
        val superFqcn = declares.superFqcn
        if (superFqcn != null && superFqcn != "java.lang.Object") {
            if (!walkJvmLink(superFqcn, univers, flags, visited, depth + 1)) return false
        }
        for (interfaceFqcn in declares.interfaces) {
            if (!walkJvmLink(interfaceFqcn, univers, flags, visited, depth + 1)) return false
        }
        return true
    }

    /** Le sous-arbre est-il SAIN (le miroir de la famille inutilisée) ? */
    private fun subTreeClean(node: NodeTree): Boolean {
        if (node.messageError != null) return false
        return node.children.all { subTreeClean(it) }
    }
}
