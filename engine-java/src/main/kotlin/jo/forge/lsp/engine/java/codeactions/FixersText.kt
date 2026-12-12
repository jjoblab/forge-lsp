package jo.forge.lsp.engine.java.codeactions

import jo.forge.lsp.engine.java.diagnostics.Diagnostic
import jo.forge.lsp.engine.java.templates.AncreImport
import jo.forge.lsp.engine.java.tools.EditText

/**
 * Les correcteurs TEXTuels (étage N6 — cahier fiche 063) : chaque correcteur
 * est une FONCTION PURE du texte et du diagnostic STRUCTURÉ — aucune
 * résolution, aucune dépendance au classpath — exécutable tel quel sur
 * Android/ART (le montage « service TEXTE pur » de la fiche : fixes sans
 * index, sans environnement).
 *
 * Les règles de prudence verrouillées par la fiche 063 (notes de
 * réécriture) :
 *  - JAMAIS de suppression hors ligne d'import (garde « import » en tête
 *    de ligne), sur multi-fragments (garde virgule profondeur 0), ou sur
 *    un paramètre (garde parenthèse ouvrante en remontant) ;
 *  - le try-catch cible le type EXACT de l'argument structuré ;
 *  - le throws traverse les blocs de contrôle (scan d'accolades) ;
 *  - le cast cible le type ATTENDU (deuxième argument) ;
 *  - l'insertion d'import est une insertion PURE (début = fin) en
 *    « import …;\n », juste après le dernier import (ancre N7, fiche 029 —
 *    réutilisé ici par les correcteurs comme prévu).
 *
 * Chaque fonction rend une action COMPLÈTE ou NULL — jamais d'action
 * coquille vide (fiche 063 : « toutes les actions rendues portent des édits
 * non-null et non vides »).
 */
internal object FixersText {

    /** L'ID ecj d'UndefinedType — seul ID de la famille non-résolus qui reçoit des candidats d'import. */
    internal const val ID_UNDEFINED_TYPE: Long = 16777218L

    /** L'ID ecj de LocalVariableIsNeverUsed — seul ID « inutilisé » dont la suppression est offerte. */
    internal const val ID_LOCAL_NEVER_USED: Long = 536870973L

    /** L'ID ecj de MissingSemiColon (montage synthétique du cahier). */
    internal const val ID_MISSING_SEMICOLON: Long = 1610612960L

    /** L'ID ecj réellement émis pour un point-virgule manquant (découverte N6). */
    internal const val ID_INSERT_TO_COMPLETE: Long = 1610612976L

    // ------------------------------------------------------------------ //
    // Suppression d'import inutilisé — « quickfix.remove.import »
    // ------------------------------------------------------------------ //

    /**
     * Supprime la LIGNE d'import entière portant le diagnostic (fiche 063 :
     * « la LIGNE d'import entière a disparu et l'autre import survit »).
     *
     * Garde : la ligne doit ÊTRE une ligne d'import (l'import en tête après
     * coupe des blancs) — un diagnostic UnusedImport dont la plage vit sur
     * une déclaration ne produit AUCUNE action (fiche 063 : « pas de
     * suppression hors ligne d'import »).
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic UnusedImport (plage sur l'import).
     * @return l'action, ou null (hors ligne d'import).
     */
    internal fun removalImportInutilise(source: String, diagnostic: Diagnostic): ActionCode? {
        val (startLine, endLine) = AnalysisText.boundsLine(source, diagnostic.range.startOffset)
        val line = source.substring(startLine, endLine).trimStart()
        if (!line.startsWith("import ") && !line.startsWith("import\t")) return null
        // Le saut de ligne final est CONSOMMÉ avec la ligne (aucune ligne
        // vide résiduelle) ; en fin de fichier, la coupe s'arrête au texte.
        val end = if (endLine < source.length) endLine + 1 else endLine
        val arguments = diagnostic.arguments
        val name = arguments.firstOrNull()?.substringAfterLast('.') ?: ""
        val title = if (name.isNotEmpty()) {
            "Supprimer l'import inutilisé $name"
        } else {
            "Supprimer l'import inutilisé"
        }
        return action(
            kind = "quickfix.remove.import",
            title = title,
            edits = listOf(EditText(offset = startLine, length = end - startLine, text = "")),
            diagnostic = diagnostic,
        )
    }

    // ------------------------------------------------------------------ //
    // Point-virgule manquant — « quickfix.semicolon »
    // ------------------------------------------------------------------ //

    /**
     * Insère le point-virgule en fin d'instruction (fiche 063 : « le « ; »
     * se retrouve en fin d'instruction ») — insertion pure juste APRÈS le
     * jeton porté par la plage du diagnostic.
     *
     * Découverte figée N6 : un point-virgule manquant émet
     * `ParsingErrorInsertToComplete` avec le JETON à insérer en argument 0
     * — l'action ne sort que si ce jeton EST un « ; » (les autres
     * insertions syntaxiques ne sont pas des points-virgules). La constante
     * `MissingSemiColon` (montages synthétiques) insère sans condition.
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic de point-virgule manquant.
     * @return l'action, ou null (jeton à insérer différent de « ; »).
     */
    internal fun pointVirguleMissing(source: String, diagnostic: Diagnostic): ActionCode? {
        val id = diagnostic.code?.toLongOrNull() ?: return null
        if (id == ID_INSERT_TO_COMPLETE && diagnostic.arguments.firstOrNull() != ";") return null
        val position = diagnostic.range.endOffset.coerceIn(0, source.length)
        return action(
            kind = "quickfix.semicolon",
            title = "Insérer le point-virgule manquant",
            edits = listOf(EditText(offset = position, length = 0, text = ";")),
            diagnostic = diagnostic,
        )
    }

    // ------------------------------------------------------------------ //
    // Déclaration locale inutilisée — « quickfix.remove.unused »
    // ------------------------------------------------------------------ //

    /**
     * Supprime la déclaration locale inutilisée (fiche 063 : « la
     * déclaration disparaît ; l'instruction suivante survit »).
     *
     * Trois gardes de prudence (fiche 063) :
     *  1. l'ID doit ÊTRE LocalVariableIsNeverUsed — les PARAMÈTRES
     *     (ArgumentIsNeverUsed) ne se suppriment pas, les membres privés ne
     *     relèvent pas du correcteur texte ;
     *  2. une parenthèse ouvrante rencontrée en remontant vers la borne
     *     précédente écarte la position (liste de paramètres, en-tête de
     *     for, lambda) ;
     *  3. une virgule de profondeur 0 dans l'instruction écarte la
     *     déclaration multi-fragments (« int a = 1, b = 2; » — risque de
     *     supprimer la variable sœur).
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic LocalVariableIsNeverUsed.
     * @return l'action, ou null (une garde s'est fermée).
     */
    internal fun removalDeclarationInutilise(source: String, diagnostic: Diagnostic): ActionCode? {
        if (diagnostic.code?.toLongOrNull() != ID_LOCAL_NEVER_USED) return null
        val start = AnalysisText.startInstruction(source, diagnostic.range.startOffset)
        if (start >= source.length) return null
        // Garde paramètre : parenthèse ouvrante entre la borne précédente
        // et la déclaration.
        val boundPrevious = positionBoundPrevious(source, start)
        if (AnalysisText.inParenthesesBefore(source, diagnostic.range.startOffset, boundPrevious)) return null
        val pointVirgule = AnalysisText.pointVirguleFollowing(source, start) ?: return null
        // Garde multi-fragments : virgule de profondeur 0 dans l'instruction.
        if (AnalysisText.virgulesDepthZero(source, start, pointVirgule) > 0) return null
        // La coupe : l'instruction ET son point-virgule ; le saut de ligne
        // qui suit immédiatement (blancs TAB/ESPACE seuls) est consommé si
        // la déclaration occupait seule sa fin de ligne.
        var end = pointVirgule + 1
        var i = end
        while (i < source.length && (source[i] == ' ' || source[i] == '\t')) i++
        if (i < source.length && source[i] == '\n') end = i + 1
        val name = diagnostic.arguments.firstOrNull() ?: source.substring(
            diagnostic.range.startOffset,
            diagnostic.range.endOffset.coerceAtMost(source.length),
        )
        return action(
            kind = "quickfix.remove.unused",
            title = "Supprimer la déclaration inutilisée $name",
            edits = listOf(EditText(offset = start, length = end - start, text = "")),
            diagnostic = diagnostic,
        )
    }

    /** La position de la borne précédente (« ; », « { » ou « } ») avant [debut]. */
    private fun positionBoundPrevious(source: String, start: Int): Int {
        var i = start - 1
        while (i >= 0) {
            val c = source[i]
            if (c == ';' || c == '{' || c == '}') return i
            i--
        }
        return 0
    }

    // ------------------------------------------------------------------ //
    // Entourage try-catch — « quickfix.surround.trycatch »
    // ------------------------------------------------------------------ //

    /**
     * Entoure l'instruction fautive d'un try-catch ciblant le type EXACT de
     * l'exception (fiche 063 : « un bloc try { … } catch
     * (FileNotFoundException e) { »).
     *
     * Le type exact vient de l'ARGUMENT STRUCTURÉ (arguments[0] — FQN de
     * l'exception, stable entre locales) ; l'import du type est AJOUTÉ si
     * le type est hors java.lang et pas déjà importé (insertion pure à
     * l'ancre d'import N7).
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic UnhandledException.
     * @return l'action, ou null (argument absent, instruction introuvable).
     */
    internal fun entourageTryCatch(source: String, diagnostic: Diagnostic): ActionCode? {
        val fqn = diagnostic.arguments.firstOrNull() ?: return null
        val start = AnalysisText.startInstruction(source, diagnostic.range.startOffset)
        if (start >= source.length) return null
        val pointVirgule = AnalysisText.pointVirguleFollowing(source, start) ?: return null
        val instruction = source.substring(start, pointVirgule + 1)
        val indentation = AnalysisText.indentation(source, start)
        val simple = simpleOf(fqn)
        val replacement = buildString {
            append("try {\n")
            append(indentation)
            append("    ")
            append(instruction)
            append('\n')
            append(indentation)
            append("} catch (")
            append(simple)
            append(" e) {\n")
            append(indentation)
            append('}')
        }
        val edits = ArrayList<EditText>()
        editsImport(source, fqn)?.let { edits.add(it) }
        edits.add(EditText(offset = start, length = pointVirgule + 1 - start, text = replacement))
        return action(
            kind = "quickfix.surround.trycatch",
            title = "Entourer avec try-catch ($simple)",
            edits = edits,
            diagnostic = diagnostic,
        )
    }

    // ------------------------------------------------------------------ //
    // Déclaration throws — « quickfix.declare.throws »
    // ------------------------------------------------------------------ //

    /**
     * Déclare `throws` sur la méthode englobante (fiche 063 : « void m(int
     * a) throws InterruptedException » — la clause suit DIRECTEMENT la
     * liste de paramètres ; une clause existante est COMPLÉTÉE : « throws
     * java.io.IOException, InterruptedException »).
     *
     * Le scan d'accolades traverse les blocs de contrôle (fiche 063 : « le
     * throws atterrit sur void m() throws …, jamais sur le if ») —
     * [ChercheurMethode.corpsEnglobant]. L'exception déclarée porte son nom
     * SIMPLE ; son import est ajouté si hors java.lang et pas déjà importé.
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic UnhandledException.
     * @return l'action, ou null (méthode introuvable, exception absente ou
     *   déjà déclarée).
     */
    internal fun declarationThrows(source: String, diagnostic: Diagnostic): ActionCode? {
        val fqn = diagnostic.arguments.firstOrNull() ?: return null
        val body = FinderMethod.bodyEnglobant(source, diagnostic.range.startOffset) ?: return null
        val between = source.substring(body.endParams, body.opening)
        if (containsThrows(between)) {
            // Clause existante : COMPLÉTER, jamais remplacer (fiche 063).
            if (exceptionsOfClause(between).any { it == simpleOf(fqn) || it == fqn }) return null
            var endList = body.opening
            while (endList > body.endParams && source[endList - 1].isWhitespace()) endList--
            val edits = ArrayList<EditText>()
            editsImport(source, fqn)?.let { edits.add(it) }
            edits.add(
                EditText(
                    offset = endList,
                    length = 0,
                    text = ", " + simpleOf(fqn),
                ),
            )
            return action(
                kind = "quickfix.declare.throws",
                title = "Déclarer throws ${simpleOf(fqn)}",
                edits = edits,
                diagnostic = diagnostic,
            )
        }
        // Pas de clause : la NOUVELLE clause suit directement la liste de
        // paramètres (fiche 063).
        val edits = ArrayList<EditText>()
        editsImport(source, fqn)?.let { edits.add(it) }
        edits.add(
            EditText(
                offset = body.endParams,
                length = 0,
                text = " throws " + simpleOf(fqn),
            ),
        )
        return action(
            kind = "quickfix.declare.throws",
            title = "Déclarer throws ${simpleOf(fqn)}",
            edits = edits,
            diagnostic = diagnostic,
        )
    }

    /** Vrai ssi le texte entre parenthèses et accolade porte une clause « throws ». */
    private fun containsThrows(between: String): Boolean =
        between.trim().startsWith("throws")

    /** Les noms d'exceptions (simples ou FQN) d'une clause throws existante. */
    private fun exceptionsOfClause(between: String): List<String> =
        between.trim().removePrefix("throws").trim()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    // ------------------------------------------------------------------ //
    // Insertion de cast — « quickfix.cast »
    // ------------------------------------------------------------------ //

    /**
     * Insère le cast vers le type ATTENDU (fiche 063 : « (String) o — le
     * cast cible le type ATTENDU (deuxième argument du diagnostic), pas le
     * type source » — message ecj « cannot convert from {0} to {1} »).
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic TypeMismatch.
     * @return l'action, ou null (arguments absents).
     */
    internal fun insertionCast(source: String, diagnostic: Diagnostic): ActionCode? {
        if (diagnostic.arguments.size < 2) return null
        val attendu = diagnostic.arguments[1]
        val position = diagnostic.range.startOffset.coerceIn(0, source.length)
        val edits = ArrayList<EditText>()
        editsImport(source, attendu)?.let { edits.add(it) }
        edits.add(
            EditText(
                offset = position,
                length = 0,
                text = "(" + simpleOf(attendu) + ") ",
            ),
        )
        return action(
            kind = "quickfix.cast",
            title = "Insérer un cast vers ${simpleOf(attendu)}",
            edits = edits,
            diagnostic = diagnostic,
        )
    }

    // ------------------------------------------------------------------ //
    // Candidats d'import — « quickfix.import.fqn »
    // ------------------------------------------------------------------ //

    /**
     * Les candidats d'import depuis l'index des noms (fiche 063 : « au
     * moins 1 action quickfix.import.fqn ; au moins un titre contenant le
     * FQN ; CHAQUE action porte EXACTEMENT 1 édition — insertion PURE
     * (début = fin) d'un texte commençant par « import » et finissant par
     * « ;\n » »).
     *
     * Gardes verrouillées (fiche 063) : seuls les noms ressemblant à des
     * TYPES (initiale MAJUSCULE) reçoivent des candidats ; java.lang n'est
     * JAMAIS proposé ; un FQCN déjà importé (ligne d'import exacte) n'est
     * pas reproposé — un HOMONYME du classpath reste légitimement proposable.
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic UndefinedType.
     * @param fqns les FQCN candidats de l'index (déjà filtrés `$`).
     * @return les actions (0 à N), triées par FQCN.
     */
    internal fun candidatesImport(source: String, diagnostic: Diagnostic, fqns: List<String>): List<ActionCode> {
        if (diagnostic.code?.toLongOrNull() != ID_UNDEFINED_TYPE) return emptyList()
        val name = diagnostic.arguments.firstOrNull() ?: return emptyList()
        if (name.isEmpty() || !name[0].isUpperCase()) return emptyList()
        val ancre = AncreImport.ancre(source)
        return fqns
            .filter { fqcn -> pkgOf(fqcn) != "java.lang" }
            .filter { fqcn -> !dejaImported(source, fqcn) }
            .sorted()
            .map { fqcn ->
                action(
                    kind = "quickfix.import.fqn",
                    title = "Importer $name ($fqcn)",
                    edits = listOf(
                        EditText(offset = ancre, length = 0, text = "import $fqcn;\n"),
                    ),
                    diagnostic = diagnostic,
                )
            }
            .filterNotNull()
    }

    // ------------------------------------------------------------------ //
    // Outils partagés
    // ------------------------------------------------------------------ //

    /**
     * La fabrique d'action du paquet : le GARDIEN du contrat « aucune
     * action sans édits » (fiche 063) — une liste d'éditions vide ou nulle
     * rend NULL, l'action coquille vide ne sort jamais.
     */
    internal fun action(
        kind: String,
        title: String,
        edits: List<EditText>?,
        diagnostic: Diagnostic?,
    ): ActionCode? {
        if (edits.isNullOrEmpty()) return null
        return ActionCode(
            kind = kind,
            title = title,
            commande = ModCommande.EditsText(edits.sortedBy { it.offset }),
            diagnostic = diagnostic,
        )
    }

    /**
     * L'édition d'import d'un FQN (insertion PURE à l'ancre N7) — null si
     * le type est java.lang (implicitement importé) ou déjà importé.
     */
    internal fun editsImport(source: String, fqn: String): EditText? {
        if (pkgOf(fqn) == "java.lang") return null
        if (dejaImported(source, fqn)) return null
        return EditText(
            offset = AncreImport.ancre(source),
            length = 0,
            text = "import $fqn;\n",
        )
    }

    // ------------------------------------------------------------------ //
    // Chantier G (plan de parité Java) — le correctif « changer le type de
    // la variable » : le type DÉCLARÉ remplacé par le type de
    // l'EXPRESSION (l'argument 0 du mismatch), JAMAIS sur `var`.
    // ------------------------------------------------------------------ //

    /**
     * G — le correctif `quickfix.changeType` : remplace le type DÉCLARÉ
     * de la variable fautive par le type de SON INITIALISEUR (l'argument
     * 0 du diagnostic TypeMismatch — le message ecj « cannot convert
     * from {0} to {1} » : {0} est le type de l'expression).
     *
     * Garde : JAMAIS sur `var` (le type y est DÉDUIT — le remplacement
     * n'a pas de sens) ; JAMAIS hors d'une déclaration locale (champs et
     * paramètres se corrigent autrement — le geste du plan vise
     * `Type x = expression;`).
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic TypeMismatch.
     * @return l'action, ou null (arguments absents, var, hors locale).
     */
    internal fun changementTypeVariable(source: String, diagnostic: Diagnostic): ActionCode? {
        if (diagnostic.arguments.size < 2) return null
        val typeExpression = diagnostic.arguments[0]
        // Le nom simple SANS paramètres génériques (`java.util.List<java.lang.String>`
        // → `List`) : le type déclaré d'une locale ne se pose JAMAIS en
        // FQN (le geste `List s = …`, pas `java.util.List s = …`).
        val nomType = simpleOf(typeExpression.substringBefore('<'))
        // La déclaration locale fautive : la plage du diagnostic vit dans
        // l'INITIALISEUR — remonter au nom déclaré, puis au type qui le
        // précède (la TÊTE de la déclaration, en remontant au délimiteur).
        val position = diagnostic.range.startOffset.coerceIn(0, source.length)
        val declaration = declarationLocaleAround(source, position) ?: return null
        // La garde `var` : le type déduit ne se remplace jamais.
        if (declaration.typeExpr.trim() == "var") return null
        if (declaration.typeExpr.isBlank()) return null
        val edits = listOf(
            EditText(
                offset = declaration.typeStart,
                length = declaration.typeExpr.length,
                text = nomType,
            ),
        )
        return action(
            kind = "quickfix.changeType",
            title = "Changer le type de « ${declaration.name} » en $nomType",
            edits = edits,
            diagnostic = diagnostic,
        )
    }

    /** Une déclaration locale : la plage de son TYPE et son NOM. */
    private class DeclarationLocale(
        val typeStart: Int,
        val typeExpr: String,
        val name: String,
    )

    /** La déclaration locale qui ENGLEOBE l'offset (null sinon). */
    private fun declarationLocaleAround(source: String, offset: Int): DeclarationLocale? {
        // Le MOT déclaré : l'identifiant qui précède le `=` le plus proche
        // AVANT l'offset — la plage du diagnostic vit dans l'INITIALISEUR
        // (l'expression fautive), le `=` la PRÉCÈDE.
        var i = minOf(offset, source.length - 1)
        var finNom = -1
        var debutNom = -1
        while (i >= 0) {
            if (source[i] == '=') {
                // `==`, `<=`, `>=` : pas une affectation de déclaration.
                if (i > 0 && (source[i - 1] == '=' || source[i - 1] == '!' ||
                    source[i - 1] == '<' || source[i - 1] == '>')
                ) {
                    i--
                    continue
                }
                finNom = i - 1
                while (finNom >= 0 && source[finNom].isWhitespace()) finNom--
                debutNom = finNom
                while (debutNom >= 0 && (source[debutNom].isLetterOrDigit() || source[debutNom] == '_' || source[debutNom] == '$')) {
                    debutNom--
                }
                debutNom++
                break
            }
            // La frontière de l'INSTRUCTION : un `;` ou une accolade avant
            // le `=` dit que l'offset vit dans une AFFECTATION ordinaire,
            // pas une déclaration — le remonte s'arrête honnêtement.
            if (source[i] == ';' || source[i] == '{' || source[i] == '}') return null
            i--
        }
        if (finNom < 0 || debutNom > finNom) return null
        val nom = source.substring(debutNom, finNom + 1)
        // Le TYPE : l'identifiant (éventuellement qualifié/générique) qui
        // précède le nom — de la fin du mot précédent au nom.
        var j = debutNom - 1
        while (j >= 0 && source[j].isWhitespace()) j--
        val finType = j
        while (j >= 0 && (source[j].isLetterOrDigit() || source[j] == '_' || source[j] == '$' || source[j] == '.' || source[j] == '<' || source[j] == '>' || source[j] == ',' || source[j] == ' ')) {
            j--
        }
        val debutType = j + 1
        if (debutType > finType) return null
        // Le type SANS l'indentation de ligne : le remonte des blancs
        // initiaux ne doit jamais capturer l'alinéa.
        var vraiDebut = debutType
        while (vraiDebut <= finType && source[vraiDebut].isWhitespace()) vraiDebut++
        if (vraiDebut > finType) return null
        val texteType = source.substring(vraiDebut, finType + 1)
        if (texteType.isBlank()) return null
        // Un mot-clé de structure devant (for, return…) : pas une locale.
        val premier = texteType.trim().split(Regex("\\s+")).firstOrNull() ?: return null
        if (premier in setOf("for", "return", "if", "while", "switch", "catch", "new", "do")) return null
        return DeclarationLocale(vraiDebut, texteType, nom)
    }

    // ------------------------------------------------------------------ //
    // Chantier F (plan de parité Java) — les correctifs NewApi sur
    // l'ARGUMENT STRUCTURÉ (le chiffre N vit de l'argument, jamais du
    // message localisé — fiche 065).
    // ------------------------------------------------------------------ //

    /**
     * F2 — le correctif `@RequiresApi(N)` : ajoute l'annotation à la
     * MÉTHODE ENGINTE du diagnostic NewApi (androidx.annotation si
     * résoluble par l'index, sinon android.annotation — l'import voyage
     * en édition).
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic NewApi (argument 0 = N).
     * @return l'action, ou null (N absent, méthode introuvable).
     */
    internal fun annotationRequiresApi(source: String, diagnostic: Diagnostic): ActionCode? {
        val niveau = diagnostic.arguments.firstOrNull()?.toIntOrNull() ?: return null
        // La méthode englobante : la DÉCLARATION dont la tête précède la
        // plage du diagnostic — la première ligne de signature en
        // remontant les accolades équilibrées.
        val debutMethode = debutDeclarationEnglobante(source, diagnostic.range.startOffset) ?: return null
        val fqcnAnnotation = "androidx.annotation.RequiresApi"
        val edits = ArrayList<EditText>()
        editsImport(source, fqcnAnnotation)?.let { edits.add(it) }
        edits.add(
            EditText(
                offset = debutMethode,
                length = 0,
                text = "@RequiresApi($niveau)\n",
            ),
        )
        return action(
            kind = "quickfix.requiresApi",
            title = "Annoter @RequiresApi($niveau)",
            edits = edits,
            diagnostic = diagnostic,
        )
    }

    /**
     * F3 — le correctif « surround with if (SDK_INT >= N) » : enveloppe
     * l'INSTRUCTION porteuse du diagnostic NewApi d'une garde
     * `if (Build.VERSION.SDK_INT >= N) { … }` — le geste du lint Android.
     * Jamais sur une DÉCLARATION de membre (le garde vit dans un corps
     * void, fiche du plan : « sur une instruction non-déclaration d'un
     * corps void »).
     *
     * @param source le texte Java complet.
     * @param diagnostic le diagnostic NewApi (argument 0 = N).
     * @return l'action, ou null.
     */
    internal fun entourageSdkInt(source: String, diagnostic: Diagnostic): ActionCode? {
        val niveau = diagnostic.arguments.firstOrNull()?.toIntOrNull() ?: return null
        val debutInstruction = debutInstructionEnglobante(source, diagnostic.range.startOffset) ?: return null
        val finInstruction = finInstructionEnglobante(source, debutInstruction) ?: return null
        val indentation = indentationDe(source, debutInstruction)
        val interieur = source.substring(debutInstruction, finInstruction)
            .prependIndent(indentation + "    ")
        val garde = StringBuilder()
        garde.append("if (Build.VERSION.SDK_INT >= $niveau) {\n")
        garde.append(interieur)
        garde.append(indentation)
        garde.append("}\n")
        val edits = ArrayList<EditText>()
        editsImport(source, "android.os.Build")?.let { edits.add(it) }
        edits.add(
            EditText(
                offset = debutInstruction,
                length = finInstruction - debutInstruction,
                text = garde.toString(),
            ),
        )
        return action(
            kind = "quickfix.sdkInt",
            title = "Entourer de if (SDK_INT >= $niveau)",
            edits = edits,
            diagnostic = diagnostic,
        )
    }

    /** Le début de la DÉCLARATION (méthode/constructeur) englobant l'offset. */
    private fun debutDeclarationEnglobante(source: String, offset: Int): Int? {
        var i = offset - 1
        var profondeur = 0
        while (i >= 0) {
            when (source[i]) {
                '}' -> profondeur++
                '{' -> {
                    profondeur--
                    if (profondeur < 0) {
                        // L'accolade ouvrante du CORPS : la déclaration
                        // commence au début de la LIGNE de signature —
                        // remonter jusqu'au premier ; ou { précédent.
                        var j = i - 1
                        while (j >= 0 && source[j] != ';' && source[j] != '{' && source[j] != '}') j--
                        return j + 1
                    }
                }
                '"' -> {
                    var k = i - 1
                    while (k >= 0 && source[k] != '"') k--
                    i = k
                }
            }
            i--
        }
        return null
    }

    /** Le début de l'INSTRUCTION (au sens `;`/bloc) englobant l'offset. */
    private fun debutInstructionEnglobante(source: String, offset: Int): Int? {
        var i = offset - 1
        while (i >= 0) {
            when (source[i]) {
                ';', '{', '}' -> return i + 1
                '"' -> {
                    var k = i - 1
                    while (k >= 0 && source[k] != '"') k--
                    i = k
                }
            }
            i--
        }
        return null
    }

    /** La fin (EXCLUSIVE) de l'instruction : le `;` ou l'accolade équilibrée. */
    private fun finInstructionEnglobante(source: String, debut: Int): Int? {
        var i = debut
        var profondeur = 0
        while (i < source.length) {
            when (source[i]) {
                '"' -> {
                    i++
                    while (i < source.length && source[i] != '"') i++
                }
                '\'' -> {
                    i++
                    while (i < source.length && source[i] != '\'') i++
                }
                '(' -> profondeur++
                ')' -> profondeur--
                ';' -> if (profondeur == 0) return i + 1
                '{' -> if (profondeur == 0) return finBloc(source, i)
                '}' -> if (profondeur == 0) return i + 1
            }
            i++
        }
        return null
    }

    /** La fin (EXCLUSIVE) du bloc ouvert à l'offset de `{`. */
    private fun finBloc(source: String, ouverture: Int): Int {
        var profondeur = 0
        var i = ouverture
        while (i < source.length) {
            when (source[i]) {
                '"' -> {
                    i++
                    while (i < source.length && source[i] != '"') i++
                }
                '{' -> profondeur++
                '}' -> {
                    profondeur--
                    if (profondeur == 0) return i + 1
                }
            }
            i++
        }
        return source.length
    }

    /** L'indentation (espaces/tabs) de la ligne qui porte l'offset. */
    private fun indentationDe(source: String, offset: Int): String {
        val debutLigne = source.lastIndexOf('\n', (offset - 1).coerceAtLeast(0)) + 1
        val ligne = source.substring(debutLigne, offset)
        return ligne.takeWhile { it == ' ' || it == '\t' }
    }

    /** Vrai ssi la source porte DÉJÀ la ligne d'import exacte du FQN. */
    internal fun dejaImported(source: String, fqn: String): Boolean {
        for (line in source.lineSequence()) {
            val pliee = line.trim()
            if (pliee == "import $fqn;") return true
        }
        return false
    }

    /** Le nom simple d'un FQN (le segment après le dernier point). */
    internal fun simpleOf(fqn: String): String = fqn.substringAfterLast('.')

    /** Le paquet d'un FQN (vide si pas de point). */
    internal fun pkgOf(fqn: String): String =
        if (fqn.contains('.')) fqn.substringBeforeLast('.') else ""
}
