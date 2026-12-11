// CodeIDE — SPI du moteur Kotlin LSP : diagnostics neutres (module :kotlin,
// étage 1 vague 1b ; étage 2 vague 2b — les familles K4 de la fiche 046).
// Code NEUF jjoblab (clean-room — contrat : fiches 049/017/022/006/046 du
// cahier + cadrage LSP_KOTLIN.md §5 K2 « diagnostics NEUTRES, le moteur ne
// voit pas LSP4J » ; les tags et informations liées reprennent la demande
// KP15 du plan de stabilisation ancien — l'hôte les traduit en
// DiagnosticTag/RelatedInformation LSP).
package jo.forge.lsp.engine.kotlin.api

import jo.forge.lsp.engine.kotlin.parse.kt.RangeText

/**
 * La sévérité d'un diagnostic Kotlin, en vocabulaire neutre (l'hôte la
 * traduit en `DiagnosticSeverity` LSP).
 */
public enum class SeverityKotlin {
    /** Une faute certaine (erreur de syntaxe du parseur). */
    ERROR,

    /** Un signalement utile mais non bloquant (imports). */
    WARNING,

    /** Une information (aucun usage à cet étage). */
    INFORMATION,
}

/**
 * Le code d'un diagnostic Kotlin — le vocabulaire `kt.*` conservateur du
 * catalogue (fiche 049 : `kt.syntax`, `kt.unusedImport`,
 * `kt.conflictingImport` ; étage 2 : `kt.unresolved`, `kt.missingReturn` —
 * fiches 017/022/006 ; vague 2b : les familles sémantiques K4 de la fiche
 * 046 — `kt.typeMismatch`, `kt.argumentCount`, `kt.unsafeNullable`,
 * `kt.unreachable`, `kt.valReassign`).
 *
 * @property code la forme LSP du code (voyage tel quel vers l'hôte).
 */
public enum class CodeDiagnosticKotlin(public val code: String) {
    /** Erreur de syntaxe : marqueur d'erreur du parseur, message amont repris. */
    SYNTAX("kt.syntax"),

    /** V-G (ADR 0130 G6) : clé `libs.…` inconnue du catalogue de versions (preuve par parse, jamais sans catalogue). */
    KEY_CATALOG_UNKNOWN("kt.cleCatalogueInconnue"),

    /** Import inutilisé : nom effectif absent des identifiants du fichier. */
    IMPORT_INUTILISE("kt.unusedImport"),

    /** Imports conflictuels : même nom effectif, chemins qualifiés distincts. */
    IMPORT_CONFLICTUEL("kt.conflictingImport"),

    /**
     * Référence non résolue (étage 2, fiches 017/022/006/046) : preuve
     * d'ABSENCE — un nom introuvable de TOUTES les portées (noms nus) ou un
     * sélecteur absent du jeu de membres COMPLET d'un récepteur typé du
     * projet (ADR 0223 : la sélection par types complets). Émise seulement
     * quand l'univers des preuves est établi (classpath posé et couvert,
     * scan non partiel — le régime dégradé ne prouve rien).
     */
    REFERENCE_NON_RESOLVED("kt.unresolved"),

    /**
     * Retour manquant (étage 2, fiches 017/046) : un corps de BLOC sans
     * `return` ni `throw` pour un type de retour écrit autre que `Unit`.
     */
    RESULT_MISSING("kt.missingReturn"),

    /**
     * Type incompatible (étage 2 vague 2b, fiche 046) : un LITTÉRAL de
     * famille connue affecté à un type ÉCRIT d'une autre famille (chaîne
     * vers `Int`…) — décidable sur l'arbre seul, jamais émis pour une
     * initialisation non littérale ou un type inconnu (preuve ou silence).
     */
    TYPE_INCOMPATIBLE("kt.typeMismatch"),

    /**
     * Nombre d'arguments (étage 2 vague 2b, fiches 017/046) : un appel dont
     * l'arité ne cadre avec AUCUN témoin PROPRE du projet (fonction de
     * premier niveau ou constructeur primaire) — les défauts, `vararg`, les
     * arguments nommés et les cibles non témoins restent muets (D3).
     */
    NOMBRE_ARGUMENTS("kt.argumentCount"),

    /**
     * Accès non sûr (étage 2 vague 2b, fiche 046) : un POINT sur un
     * récepteur de type écrit NULLABLE sans raffinement de non-nullité en
     * position (l'accès sûr `?.` et les gardes `!= null` éteignent).
     */
    ACCES_NON_ON("kt.unsafeNullable"),

    /**
     * Code inatteignable (étage 2 vague 2b, fiche 046) : la DÉCLARATION qui
     * suit directement un `return` ou un `throw` FRÈRE dans le même bloc
     * (un `return` imbriqué n'est pas un terminal — sous-rapport assumé).
     */
    CODE_INATTEIGNABLE("kt.unreachable"),

    /**
     * Réaffectation d'un `val` (étage 2 vague 2b, fiche 046) : une
     * affectation (`=`) dont la cible est un nom lié à un `val` PROPRE
     * (locale, paramètre, propriété) ; `var` et cibles introuvables
     * restent muets (D3).
     */
    REAFFECTATION_VAL("kt.valReassign"),

    /**
     * `when` NON EXHAUSTIF (vague V-C — ADR 0125, famille sans inférence)
     * : un `when` utilisé en EXPRESSION sur un sujet ENUM typé dont les
     * entrées ne sont pas toutes couvertes et sans branche `else`.
     */
    WHEN_NON_EXHAUSTIVE("kt.whenNonExhaustif"),

    /**
     * Appel SUSPEND hors contexte (vague V-C — ADR 0125) : l'appel d'une
     * fonction `suspend` PROUVÉE du projet hors d'une fonction `suspend`.
     */
    SUSPEND_OUTSIDE_CONTEXT("kt.suspendHorsContexte"),

    /**
     * Appel COMPOSABLE hors contexte (chantier H2 du plan de parité
     * Kotlin — docs/plan-parite-kotlin.md §5-H2) : l'appel d'une fonction
     * `@Composable` PROUVÉE du document courant (l'annotation résolue par
     * import EXACT du runtime) hors d'une fonction composable — le CORPS
     * DIRECT de la porteuse (une frontière de LAMBDA coupe la preuve : le
     * contexte composable d'un trailing lambda est une INFÉRENCE du
     * type attendu, jamais un fait d'arbre — silence D3).
     */
    COMPOSABLE_INVOCATION("kt.composableInvocation"),

    /**
     * Assertion `!!` REDONDANTE (famille null — plan de parité Kotlin,
     * chantier B1) : un `!!` sur un récepteur NOMINAL au type ÉCRIT d'une
     * classe CONNUE NON NULLABLE (catalogue KP8 ou type du projet) —
     * l'assertion ne peut jamais échouer. Un type non écrit, un type
     * inconnu du modèle (un paramètre de type `T` peut s'instancier
     * nullable) ou un récepteur non nominal reste muet (D3).
     */
    ASSERTION_NON_ON_REDONDANTE("kt.redundantNotNull"),

    /**
     * Appel sûr `?.` REDONDANT (famille null — plan de parité Kotlin,
     * chantier B1) : un `?.` sur un récepteur NOMINAL au type ÉCRIT
     * d'une classe CONNUE NON NULLABLE — la branche nulle ne peut jamais
     * être prise. Les mêmes bornes que l'assertion (D3 : preuve ou
     * silence).
     */
    APPEL_SUR_REDONDANT("kt.redundantSafeCall"),

    /**
     * Elvis INUTILE (famille null — plan de parité Kotlin, chantier B1) :
     * un `?:` dont le côté GAUCHE est un récepteur NOMINAL au type ÉCRIT
     * d'une classe CONNUE NON NULLABLE — la valeur de droite ne peut
     * jamais servir. Les mêmes bornes (D3).
     */
    ELVIS_INUTILE("kt.uselessElvis"),

    /**
     * Variable LOCALE inutilisée (famille inutilisé — plan de parité
     * Kotlin, chantier B2) : un `val`/`var` LOCAUX (déclarés dans un
     * bloc) dont le nom n'est JAMAIS référencé dans leur bloc de
     * déclaration (les références imbriquées — gabarits de chaîne,
     * lambdas capturantes, sélecteurs — comptent ; les noms `_` et les
     * déclarations par déstructuration restent muets ; un bloc porteur
     * d'erreur suspend sa famille — D3).
     */
    UNUSED_LOCAL("kt.unusedLocal"),

    /**
     * Paramètre inutilisé (famille inutilisé — plan de parité Kotlin,
     * chantier B2) : un paramètre EXPLICITE (fonction nommée ou lambda)
     * que son corps ne référence jamais — les fonctions à signature
     * CONTRACTUELLE sont exemptées (`override`, `open`, `abstract`,
     * `operator`, `external`, `expect`, `actual`, les membres
     * d'interface), `main` est épargné, les paramètres annotés (cadres de
     * traitement) et `_` restent muets (D3).
     */
    UNUSED_PARAMETER("kt.unusedParameter"),

    /**
     * Déclaration PRIVÉE inutilisée (famille inutilisé — plan de parité
     * Kotlin, chantier B2) : une fonction ou propriété `private` de
     * premier niveau ou de corps de classe dont le nom n'apparaît comme
     * référence NULLE PART du fichier (un `private` vit au fichier ou à
     * la classe — le balayage fichier entier est sain) ; `operator`
     * (conventions d'appel invisibles) et les classes/objets (usages
     * qualifiés) restent muets ; un fichier porteur d'erreur suspend la
     * famille (D3).
     */
    UNUSED_PRIVATE("kt.unusedPrivate"),

    /**
     * `override` SANS CIBLE (famille héritage — plan de parité Kotlin,
     * chantier B3) : un membre marqué `override` dont le nom ne se
     * retrouve CHEZ AUCUN supertype (la clôture des supertypes SEULS,
     * socle implicite `Any` compris) — la chaîne doit être FERMÉE
     * (chaque clause résout), sinon silence (D3) ; l'appariement est au
     * NOM (un homonyme éteint la preuve — faux négatif de bon aloi).
     */
    NOTHING_TO_OVERRIDE("kt.nothingToOverride"),

    /**
     * ABSTRAIT NON IMPLÉMENTÉ (famille héritage — plan de parité Kotlin,
     * chantier B3) : une classe CONCRÈTE (ni interface, ni abstraite, ni
     * enum) ou un objet dont la chaîne de supertypes FERMÉE déclare un
     * membre ABSTRAIT que ni son corps ni aucun maillon
     * intermédiaire n'implémente ; le correctif « implémenter les
     * membres manquants » (fiche 020) existe déjà — le diagnostic le
     * signale désormais à la frappe.
     */
    OVERRIDE_REQUIRED("kt.overrideRequired"),

    /**
     * Variable NON INITIALISÉE (famille flux de contrôle — plan de parité
     * Kotlin, chantier B4) : une référence à une LOCALE qui précède
     * TEXTUELLEMENT sa déclaration dans le même bloc (la portée hisse le
     * nom, seule l'initialisation est positionnelle) — les noms qui
     * pourraient lier un membre du document ou un paramètre restent
     * muets (D3 : jamais un faux positif).
     */
    VARIABLE_NOT_INITIALIZED("kt.uninitializedVariable"),

    /**
     * `break`/`continue` HORS BOUCLE (famille flux de contrôle — plan de
     * parité Kotlin, chantier B4) : un saut nu sans boucle
     * `for`/`while`/`do-while` englobante — la profondeur se
     * réinitialise aux frontières qui ne transmettent pas le saut
     * (lambda, fonction locale) ; un saut ÉTIQUETÉ reste muet (sa cible
     * peut être un bloc étiqueté légal).
     */
    JUMP_OUTSIDE_LOOP("kt.breakOrContinueOutsideLoop"),

    /**
     * Nombre d'ARGUMENTS DE TYPE (famille génériques — plan de parité
     * Kotlin, chantier B5) : un appel NU portant des arguments de type
     * (`f<Int>(…)`, `Boite<String, Int>(…)`) dont le compte ne cadre
     * avec AUCUN témoin PROPRE — le compte de paramètres de type d'une
     * fonction de premier niveau du document courant ou de la CLASSE du
     * projet du même nom ; un membre ou une locale homonyme PRIME
     * (silence, D3), sans témoin : silence.
     */
    TYPE_ARGUMENT_COUNT("kt.typeArgumentCount"),
}

/**
 * Un tag de diagnostic Kotlin (demande KP15) — l'hôte le traduit en
 * `DiagnosticTag` LSP.
 */
public enum class TagDiagnosticKotlin {
    /**
     * Le diagnostic porte sur du code INUTILE (import jamais référencé) —
     * l'hôte le rend en `DiagnosticTag.Unnecessary` : l'élément se grise.
     */
    USELESS,
}

/**
 * Une information liée à un diagnostic (demande KP15) : l'emplacement d'un
 * AUTRE point du document qui participe au problème — l'hôte la traduit en
 * `DiagnosticRelatedInformation` LSP.
 *
 * @property plage l'emplacement lié dans le document diagnostiqué ;
 * @property message le message rendu à cet emplacement.
 */
public class InformationLieeKotlin(
    public val range: RangeText,
    public val message: String,
)

/**
 * Un diagnostic de session Kotlin, en modèle neutre (D6 : aucune forme LSP
 * ici — l'hôte convertit les offsets en positions UTF-16 et élargit les
 * plages vides).
 *
 * Les plages sont en OFFSETS du texte du document ([PlageTexte.debut] inclus,
 * [PlageTexte.fin] exclu) ; une plage VIDE est fidèle au marqueur du parseur
 * (l'élargissement est un soin d'hôte).
 *
 * @property code le code du diagnostic (vocabulaire `kt.*`) ;
 * @property severite la sévérité neutre ;
 * @property plage l'emplacement du problème dans le texte du document ;
 * @property message le message lisible (français de la maison, ou message
 * amont repris tel quel pour `kt.syntax`) ;
 * @property tags les tags portés (KP15) — liste vide si aucun ;
 * @property informationsLiees les informations liées (KP15) — liste vide si
 * aucune (un import inutilisé n'en porte JAMAIS, un import conflictuel porte
 * la PREMIÈRE directive).
 */
public class DiagnosticKotlin(
    public val code: CodeDiagnosticKotlin,
    public val severity: SeverityKotlin,
    public val range: RangeText,
    public val message: String,
    public val tags: List<TagDiagnosticKotlin>,
    public val informationsLiees: List<InformationLieeKotlin>,
)
