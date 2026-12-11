package jo.forge.lsp.engine.java.templates

/**
 * Un gabarit vivant (live template — étage N7, cahier fiche 029) : une
 * expansion d'instruction déclenchée par une clé tapée en position
 * d'INSTRUCTION.
 *
 * @property cle la clé de déclenchement (`sout`, `fori`…).
 * @property extrait le snippet inséré — tab stops `${1:nom}` liés et `$0`
 *   final (contrat snippet LSP).
 * @property position la POSITION LÉGALE du gabarit (chantier D du plan de
 *   parité Java : la garde PAR PLACE — jamais proposé hors de sa place).
 */
public data class TemplateLive(
    public val key: String,
    public val extracted: String,
    public val position: PositionTemplate = PositionTemplate.STATEMENT,
)

/**
 * La position légale d'un gabarit vivant (chantier D — la garde PAR
 * PLACE) : STATEMENT en tête d'instruction d'un corps de méthode,
 * MEMBER en position de membre de corps de classe (la famille
 * modificateurs `psf`…).
 */
public enum class PositionTemplate {

    /** Tête d'instruction d'un corps de méthode/constructeur. */
    STATEMENT,

    /** Position de membre de corps de classe (modificateurs, champs). */
    MEMBER,
}

/**
 * Un gabarit vivant PROPOSÉ : le gabarit et sa pertinence contractuelle.
 *
 * @property gabarit le gabarit proposé.
 * @property pertinence 2500 pour une clé EXACTE (en tête de liste),
 *   100 pour une clé partielle (discrète) — hiérarchie du cahier : les
 *   gabarits ne doivent pas écraser les items ordinaires sauf
 *   correspondance exacte.
 */
public data class ItemLive(
    public val template: TemplateLive,
    public val relevance: Int,
)

/**
 * Le contexte de DYNAMIQUE des gabarits (chantier D du plan de parité
 * Java) : les gabarits qui parlent de la MÉTHODE COURANTE (`soutm`,
 * `soutp`) ou de la CLASSE (`logt`) lisent leurs noms ICI — calculés à
 * l'enrichissement depuis l'arbre original, jamais devinés.
 *
 * @property nomMethode le nom de la méthode englobante du caret (null à
 *   l'extérieur de toute méthode — les gabarits dynamiques se taisent).
 * @property parametres les « nom : type » des paramètres de la méthode
 *   englobante (`n : int, nom : String`).
 * @property nomClasse le nom SIMPLE de la classe englobante (`Main`).
 */
public class ContexteGabarits(
    public val methodName: String?,
    public val parameters: List<String>,
    public val className: String?,
)

/**
 * Gabarits vivants (étage N7 — cahier fiche 029 ; chantier D du plan de
 * parité Java : la famille élargie) : `sout`, `soutv`, `souf`, `fori`,
 * `try`… servis UNIQUEMENT en position d'instruction et JAMAIS en
 * position d'expression ; la famille MODIFICATEURS (`psf`…) en position
 * de MEMBRE de corps de classe — jamais ailleurs.
 */
public object TemplatesLive {

    /** Pertinence d'une clé exacte — domine la liste de complétion. */
    public const val RELEVANCE_EXACT: Int = 2500

    /** Pertinence d'une clé partielle — reste discrète. */
    public const val RELEVANCE_PARTIAL: Int = 100

    /**
     * Le catalogue STATIQUE (clé → snippet) : les gabarits DYNAMIQUES
     * (`soutm`, `soutp`, `logt`…) naissent de [itemsFor] avec le
     * [ContexteGabarits] — jamais ici.
     *
     * Chantier G (14/11/2026) : extension aux gabarits vivants Java
     * standard d'IntelliJ (psvm/main, serr, ifn, inn, St, inst, lazy…).
     * CHANTIER D (plan de parité Java §5-D) : la famille élargie —
     * D1 modificateurs (psf/psfi/psfs/prsf — POSITION MEMBRE), D2
     * Android (logd/logi/logw/loge/logm, Toast), D3 impressions
     * (toar), D4 contrôles (whilet, itli, ritar).
     */
    private val CATALOG: List<TemplateLive> = listOf(
        // --- Instructions (position STATEMENT) ----------------------- //
        TemplateLive("sout", "System.out.println(\$0);"),
        TemplateLive("soutv", "System.out.println(\"${'$'}{1:var} = \" + ${'$'}{1:var});"),
        TemplateLive("souf", "System.out.printf(\$0);"),
        TemplateLive("fori", "for (int ${'$'}{1:i} = 0; ${'$'}{1:i} < ${'$'}{2:max}; ${'$'}{1:i}++) {\n    \$0\n}"),
        TemplateLive("try", "try {\n    \$0\n} catch (${'$'}{1:Exception} ${'$'}{2:e}) {\n}"),
        TemplateLive("psvm", "public static void main(String[] args) {\n    \$0\n}"),
        TemplateLive("main", "public static void main(String[] args) {\n    \$0\n}"),
        TemplateLive("serr", "System.err.println(\$0);"),
        TemplateLive("ifn", "if (${'$'}{1:var} == null) {\n    \$0\n}"),
        TemplateLive("inn", "if (${'$'}{1:var} != null) {\n    \$0\n}"),
        TemplateLive("St", "String ${'$'}{1:var} = \"\$0\";"),
        TemplateLive("inst", "if (${'$'}{1:obj} instanceof ${'$'}{2:Type}) {\n    \$0\n}"),
        TemplateLive("iter", "for (${'$'}{1:Type} ${'$'}{2:elem} : ${'$'}{3:collection}) {\n    \$0\n}"),
        TemplateLive("itar", "for (int ${'$'}{1:i} = 0; ${'$'}{1:i} < ${'$'}{2:array}.length; ${'$'}{1:i}++) {\n    \$0\n}"),
        TemplateLive("thr", "throw new \$0;"),
        // CHANTIER D2 (Android — impressions de log) : la famille `log*`
        // d'Android Studio ; `logm` journalise le point d'entrée AVEC ses
        // paramètres ; `Toast` l'instance de toast (l'import voyage en
        // édition additionnelle — [ServiceTemplates]).
        TemplateLive("logd", "Log.d(TAG, \"\$0\");"),
        TemplateLive("logi", "Log.i(TAG, \"\$0\");"),
        TemplateLive("logw", "Log.w(TAG, \"\$0\");"),
        TemplateLive("loge", "Log.e(TAG, \"\$0\");"),
        TemplateLive("Toast", "Toast.makeText(this, \"\$0\", Toast.LENGTH_SHORT).show();"),
        // CHANTIER D3 (impressions de méthode) : `toar` — le tableau
        // d'arguments de la méthode courante.
        TemplateLive("toar", "new Object[]{}\$0"),
        // CHANTIER D4 (contrôles) : `whilet` (while true), `itli`
        // (iterable liste), `ritar` (retour de la taille d'un tableau).
        TemplateLive("whilet", "while (true) {\n    \$0\n}"),
        TemplateLive("itli", "for (${'$'}{1:Type} ${'$'}{2:elem} : new java.util.ArrayList<${'$'}{1:Type}>()) {\n    \$0\n}"),
        TemplateLive("ritar", "return \$0.length;"),
        // --- Corps de classe (POSITION MEMBRE — D1 modificateurs) ----- //
        TemplateLive("psf", "public static final \$0", PositionTemplate.MEMBER),
        TemplateLive("psfi", "public static final int \$0", PositionTemplate.MEMBER),
        TemplateLive("psfs", "public static final String \$0", PositionTemplate.MEMBER),
        TemplateLive("prsf", "private static final \$0", PositionTemplate.MEMBER),
    )

    /**
     * Les gabarits DYNAMIQUES du contexte (chantier D) : leur snippet
     * parle de la MÉTHODE COURANTE ou de la CLASSE — le contexte porte
     * les noms, l'absence de méthode SE TAIT (honnête).
     */
    private fun dynamiques(context: ContexteGabarits): List<TemplateLive> {
        val result = mutableListOf<TemplateLive>()
        // D2 : le champ TAG de la classe, coupé à 23 (contrat Android) — il
        // vit en POSITION DE MEMBRE : il naît dès que la CLASSE est connue,
        // la méthode englobante n'y est pour rien (le caret est en corps
        // de classe).
        val tag = (context.className ?: context.methodName)?.let { nom ->
            if (nom.length > 23) nom.substring(0, 23) else nom
        }
        if (tag != null) {
            result.add(TemplateLive("logt", "private static final String TAG = \"$tag\";\$0", PositionTemplate.MEMBER))
        }
        val nomMethode = context.methodName
        if (nomMethode != null) {
            // D3 : le nom de la méthode courante.
            result.add(TemplateLive("soutm", "System.out.println(\"$nomMethode\");\$0"))
            // D3 : tous les paramètres « nom = valeur » — le contexte
            // porte les noms, les valeurs se posent au tab stop.
            val parametres = context.parameters.joinToString(" + \", \" + ") { nom -> "\"$nom = \" + $nom" }
            val corps = if (parametres.isEmpty()) "\"$nomMethode\"" else "\"$nomMethode : \" + $parametres"
            result.add(TemplateLive("soutp", "System.out.println($corps);\$0"))
        }
        return result
    }

    /**
     * Gabarits correspondant à un préfixe tapé — filtrés PAR PLACE.
     *
     * @param prefixe le préfixe (null ou vide → AUCUN gabarit : pas
     *   d'inondation du popup à préfixe nu — comportement contractuel).
     * @param position la POSITION du caret (statement/member) — la garde
     *   PAR PLACE du chantier D.
     * @param contexte le contexte dynamique (méthode/classe courantes) —
     *   null = repli sur le catalogue statique seul.
     * @return les gabarits proposés, la clé exacte EN TÊTE.
     */
    public fun itemsFor(
        prefix: String?,
        position: PositionTemplate = PositionTemplate.STATEMENT,
        context: ContexteGabarits? = null,
    ): List<ItemLive> {
        if (prefix.isNullOrEmpty()) return emptyList()
        val tous = CATALOG + (context?.let { dynamiques(it) } ?: emptyList())
        val exactes = ArrayList<ItemLive>()
        val partielles = ArrayList<ItemLive>()
        for (template in tous) {
            if (template.position != position) continue
            when {
                template.key == prefix -> exactes.add(ItemLive(template, RELEVANCE_EXACT))
                template.key.startsWith(prefix) -> partielles.add(ItemLive(template, RELEVANCE_PARTIAL))
            }
        }
        return exactes + partielles.sortedBy { it.template.key }
    }

    /**
     * Garde textuelle de position d'instruction (fiche 029) : vraie ssi le
     * mot qui précède la clé (blancs remontés, sauts de ligne compris)
     * termine un énoncé — début de fichier, `;`, `{` ou `}`. Après `=`,
     * dans des arguments (`(`), après un point (`.`) : position
     * d'EXPRESSION — les gabarits d'instruction n'y sortent jamais.
     *
     * @param source le texte source complet.
     * @param debutCle l'offset du premier caractère de la clé.
     * @return vrai ssi la clé vit en position d'instruction.
     */
    public fun isPositionInstruction(source: String, startKey: Int): Boolean {
        var i = startKey - 1
        while (i >= 0 && source[i].isWhitespace()) i--
        if (i < 0) return true
        return when (source[i]) {
            ';', '{', '}' -> true
            else -> false
        }
    }
}
