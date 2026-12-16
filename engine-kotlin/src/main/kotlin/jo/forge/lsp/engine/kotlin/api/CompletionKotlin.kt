// CodeIDE — SPI du moteur Kotlin LSP : complétion (module :kotlin, étage 3
// vague 3a — le PIPELINE complet d'ADR 0113 : le germe membre de la vague
// 2a (libellé nu, fiche 022) s'étend en modèle RICHE — nature, détail,
// texte d'insertion, FQCN d'import auto — sans régression des contrats
// déjà verts : les libellés restent NUS, `completion()` rend la liste
// arrangée). Code NEUF jjoblab (clean-room).
package jo.forge.lsp.engine.kotlin.api

import jo.forge.lsp.engine.kotlin.parse.kt.RangeText

/**
 * La NATURE d'une proposition de complétion (étage 3 — ADR 0113) : la
 * classification de l'ENTITÉ proposée — présentation côté hôte (icône,
 * genre LSP `CompletionItemKind`) ET classement (le peseur de nature en
 * dépend, priorité par contexte).
 */
public enum class NatureProposalKotlin {

    /** Une LOCALE du document (`val compte = 1`). */
    VARIABLE,

    /** Un PARAMÈTRE en attente (argument nommé `nom =` compris). */
    PARAMETER,

    /** Une PROPRIÉTÉ membre (`val nom`, champ JVM, dérivée de getter). */
    PROPERTY,

    /** Une FONCTION (`fun afficher`, méthode JVM, extension comprise). */
    FUNCTION,

    /** Une CONSTANTE d'enum (`ROUGE`). */
    ENUM,

    /** Une CLASSE ou un OBJET. */
    CLASSE,

    /** Une INTERFACE. */
    INTERFACE,

    /** Une classe d'ANNOTATION. */
    ANNOTATION,

    /** Un PAQUET (`android.widget`). */
    PKG,

    /** Un MOT-CLÉ du langage (`class`, `return`). */
    WORD_KEY,
}

/**
 * Une proposition de complétion Kotlin (modèle neutre — l'hôte la traduit
 * en `CompletionItem` LSP).
 *
 * Le LIBELLÉ est le nom NU de l'entité proposée (`copy`, `somme`,
 * `requestLayout`) — convention du moteur depuis le germe vague 2a ; les
 * propositions à INSERTION ÉDITABLE (arguments nommés, attributs
 * d'annotation — fiche 043) portent le libellé AVEC sélecteur (`nom =`)
 * et le [texteInsertion] correspondant (`nom = `) : ces contextes sont
 * EXCLUSIFS, le mélange n'existe pas.
 *
 * @property libelle le libellé rendu (`copy`, `nom =`) ;
 * @property nature la nature de l'entité proposée ;
 * @property detail le détail de présentation (FQCN d'un type du classpath
 * `android.widget.TextView`, signature `creer(nom: String, age: Int)`,
 * propriétaire d'un membre hérité) — `null` sans détail démontrable ;
 * @property texteInsertion le texte À INSÉRER au caret quand il diffère
 * du libellé (arguments nommés, attributs d'annotation — insertion AVEC
 * séparateur ` = `) ; `null` = le libellé s'insère tel quel ;
 * @property plageRemplacement la plage REMPLACÉE par l'insertion quand
 * elle déborde du préfixe tapé (chantier I — postfixes de contrôle :
 * `valeur.if|` réécrit TOUTE l'expression en `if (valeur) …`) ;
 * `null` = l'insertion remplace le préfixe seul ;
 * @property fqcnImport le FQCN à IMPORTER côté hôte quand la proposition
 * exige un import auto-éditable (`android.widget.TextView`) ; `null`
 * sinon ;
 * @property fqnAffiche le FQN D'AFFICHAGE SOUS LE NOM (chantier Q — le
 * terrain : « En tapant `Arrangement.` End, Start… devrait aussi
 * afficher le fqn comme [l'éditeur de référence] ») : le FQN du
 * PROPRIÉTAIRE déclarant d'un membre (`exo.layout.Arrangement` sous
 * `End`) ou le PAQUET d'une extension (`kotlin.collections` sous `map`)
 * — DEVISE en points (le `$` binaire ne s'affiche jamais). Il ne
 * commande AUCUN import (c'est la face de l'affichage, la rangée à
 * deux lignes du client) ; `null` = la proposition puise son origine
 * dans [fqcnImport] ou n'en montre pas ;
 * @property poidsAppelable le POIDS D'APPELABLE (chantier C1 du plan de
 * parité Kotlin) : 0 = membre du récepteur (ou sans signal — les autres
 * régimes), 1 = extension DU PROJET, 2 = extension de BIBLIOTHÈQUE,
 * 3 = portée universelle (méthodes implicites d'`Any`) ; plus petit =
 * plus proche du récepteur, plus prioritaire au classement. Ne classe
 * RIEN quand toutes les candidates portent le même poids (les autres
 * régimes de collecte) ;
 * @property distanceReceveur la DISTANCE AU RÉCEPTEUR (chantier C2) : 0 =
 * membre déclaré par SA PROPRE classe (ou sans signal), 1 = membre
 * hérité d'un supertype — « le membre de sa classe avant celui du
 * parent » à égalité de poids d'appelable ;
 * @property inScope la proposition est-elle DÉJÀ EN PORTÉE (chantier C3
 * du plan de parité Kotlin) : `true` (défaut) quand son acceptation
 * n'ajoute AUCUN import — pas de FQCN à importer, FQCN déjà importé,
 * paquet par défaut ou paquet du document ; `false` quand accepter
 * ajouterait une directive d'import. À poids d'appelable et distance
 * égaux, la candidate EN PORTÉE précède celle qui exige un import.
 */
public class ProposalKotlin(
    public val label: String,
    public val nature: NatureProposalKotlin,
    public val detail: String? = null,
    public val textInsertion: String? = null,
    public val rangeReplacement: RangeText? = null,
    public val fqcnImport: String? = null,
    public val fqnAffiche: String? = null,
    public val poidsAppelable: Int = 0,
    public val distanceReceveur: Int = 0,
    public val inScope: Boolean = true,
)

/**
 * Le GENRE DE CONTEXTE de complétion au caret (étage 3 — ADR 0113) : la
 * classification produite par le moteur AVANT la collecte ; chaque genre
 * ouvre SON régime de collecte (et ses bornes conservatrices D3 — un
 * contexte non prouvable retombe sur [NOM] ou rend une liste vide,
 * jamais une invention).
 */
public enum class KindContextKotlin {

    /** Complétion de MEMBRES : `recepteur.prefixe|` (récepteur typé). */
    MEMBER,

    /** Complétion de NOM : identifiant en position d'expression/corps. */
    NAME,

    /** Contexte d'IMPORT : `import paquet.tape.prefixe|`. */
    IMPORT,

    /**
     * Arguments NOMMÉS d'un appel résolu : `appel(|` — les paramètres non
     * encore fournis, à insertion avec séparateur (fiche 043).
     */
    ARGUMENTS_NOMMES,

    /**
     * Constantes d'ENUM : condition d'une branche d'un `when` à sujet enum
     * typé — contexte EXCLUSIF (fiche 043).
     */
    CONSTANTES_ENUM,

    /**
     * Attributs d'ANNOTATION : arguments d'une entrée d'annotation résolue
     * — contexte EXCLUSIF (fiche 043).
     */
    ATTRIBUTES_ANNOTATION,

    /**
     * Membres OUVRABLES des supertypes (V-D — KC-05, ADR 0126) : le caret
     * vit juste après `override fun `/`override val `/`override var ` dans
     * le corps d'une classe qui déclare des supertypes — les membres
     * ouvrables (abstraits ou `open`) non déjà surchargés, les ABSTRAITS
     * devant les OUVERTS (déclassement par le contexte de classement).
     */
    OVERRIDE,

    /**
     * RÉFÉRENCE DE TYPE (chantier H4 du plan de parité Kotlin —
     * docs/plan-parite-kotlin.md §5-H4) : le caret vit DANS une
     * référence de type — le type ÉCRIT d'une déclaration (`val x: Str|`,
     * `fun f(): Int|`, paramètre `p: User|`), l'entrée d'une liste de
     * supertypes (`class C : Bas|`, `object : Runna|`), l'opérande d'un
     * `is`/`as` écrit, ou les arguments d'un type générique
     * (`Array<Lis|`). Le régime propose DES TYPES SEULES (jamais de
     * locales, d'appelables ni de mots-clés — une position de type
     * n'attend qu'un type).
     */
    TYPE_REFERENCE,

    /**
     * OPÉRATEUR INFIXE d'une expression BINAIRE (chantier H3 du plan de
     * parité Kotlin — docs/plan-parite-kotlin.md §5-H3) : le caret vit
     * dans le SEGMENT OPÉRATEUR d'une expression binaire nommée (`1 sh|`,
     * `recepteur un|` — l'opération écrite est un IDENTIFICATEUR, pas un
     * signe) — le régime propose les EXTENSIONS INFIXES du récepteur TYPÉ
     * (projet et classpath, le modificateur `infix` prouvé) et les
     * MOTS-CLÉS opérateurs binaires du langage (`in`, `is`, `as`) ;
     * jamais les locales, types ou modèles (la position attend un
     * opérateur).
     */
    INFIX,

    /** Contexte non classé (repli honnête : liste vide). */
    UNKNOWN,
}

/**
 * La réponse ARRANGÉE de complétion (étage 3 — ADR 0113 : l'arrangement
 * honnête d'IntelliJ transposé) : la liste ordonnée, plafonnée à
 * l'affichage, AVEC le total réel de l'espace de candidats — le plafond
 * ne ment JAMAIS sur la taille de l'espace.
 *
 * @property genre le genre du contexte au caret ;
 * @property propositions les propositions ordonnées (≤ limite
 * d'affichage) ;
 * @property totalDisponible le nombre RÉEL de candidats correspondants
 * AVANT plafond (l'honnêteté du trim).
 */
public class ResponseCompletionKotlin(
    public val kind: KindContextKotlin,
    public val proposals: List<ProposalKotlin>,
    public val totalAvailable: Int,
) {

    /** Vrai ssi la liste a été raccourcie par le plafond d'affichage. */
    public val tronquee: Boolean
        get() = totalAvailable > proposals.size
}
