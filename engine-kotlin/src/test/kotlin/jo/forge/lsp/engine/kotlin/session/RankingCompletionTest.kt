package jo.forge.lsp.engine.kotlin.session

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.engine.kotlin.api.ArrangementListKotlin
import jo.forge.lsp.engine.kotlin.api.ChainRankingKotlin
import jo.forge.lsp.engine.kotlin.api.CounterUsageKotlin
import jo.forge.lsp.engine.kotlin.api.ContextRankingKotlin
import jo.forge.lsp.engine.kotlin.api.MappingGraduatedKotlin
import jo.forge.lsp.engine.kotlin.api.KindContextKotlin
import jo.forge.lsp.engine.kotlin.api.NatureProposalKotlin
import jo.forge.lsp.engine.kotlin.api.ScorerAlphabetiqueKotlin
import jo.forge.lsp.engine.kotlin.api.ProposalKotlin
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * Les contrats de la CHAÎNE DE CLASSEMENT (étage 3 vague 3c — ADR 0113,
 * miroir de l'ADR 0012 Java) : grades de correspondance, priorités de
 * nature par contexte, liftShorter, départage alphabétique déterministe,
 * GEL des têtes (contrat « zéro saut de liste »), trim honnête (plafond +
 * total réel), compteur d'usage local (cycle de vie), injection de la
 * chaîne naïve (le comparatif du banc de qualité).
 *
 * Ces tests ne sont PAS une fiche du cahier : ils verrouillent le
 * MÉCANISME livré en 3c (les fiches 043/045 verrouillent la parité).
 */
@Suppress("LargeClass")
class RankingCompletionTest {

    /** La racine temporaire du compteur d'usage. */
    @TempDir
    lateinit var root: Path

    private fun proposal(label: String, nature: NatureProposalKotlin = NatureProposalKotlin.FUNCTION) =
        ProposalKotlin(label = label, nature = nature)

    // ── Correspondance graduée ─────────────────────────────────────────

    @Test
    fun `grade---exact,-prefix,-insensitive,-hump,-substring,-outside`() {
        assertEquals(
            jo.forge.lsp.engine.kotlin.api.GradeMappingKotlin.EXACT,
            MappingGraduatedKotlin.grade("compte", "compte"),
            "la frappe complète est EXACT",
        )
        assertEquals(
            jo.forge.lsp.engine.kotlin.api.GradeMappingKotlin.PREFIX,
            MappingGraduatedKotlin.grade("compter", "compte"),
            "le début sensible à la casse est PREFIXE",
        )
        assertEquals(
            jo.forge.lsp.engine.kotlin.api.GradeMappingKotlin.PREFIX_INSENSITIVE,
            MappingGraduatedKotlin.grade("Compte", "compte"),
            "le début sans la casse est PREFIXE_INSENSIBLE",
        )
        assertEquals(
            jo.forge.lsp.engine.kotlin.api.GradeMappingKotlin.HUMP,
            MappingGraduatedKotlin.grade("TextView", "TV"),
            "les bossages épousés sont HUMP",
        )
        assertEquals(
            jo.forge.lsp.engine.kotlin.api.GradeMappingKotlin.SUBSTRING,
            MappingGraduatedKotlin.grade("requestLayout", "questL"),
            "l'intérieur est SUBSTRING",
        )
        assertEquals(
            jo.forge.lsp.engine.kotlin.api.GradeMappingKotlin.OUTSIDE,
            MappingGraduatedKotlin.grade("append", "requ"),
            "aucune correspondance est HORS",
        )
        assertEquals(
            jo.forge.lsp.engine.kotlin.api.GradeMappingKotlin.PREFIX,
            MappingGraduatedKotlin.grade("nimporte", ""),
            "le préfixe vide est neutre (PREFIXE)",
        )
    }

    // ── La chaîne standard ─────────────────────────────────────────────

    @Test
    fun `chain-standard---mapping-dominante-then-nature-then-length`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        val candidates = listOf(
            proposal("companion", NatureProposalKotlin.WORD_KEY),
            proposal("compteRendu", NatureProposalKotlin.VARIABLE),
            proposal("compte", NatureProposalKotlin.VARIABLE),
            proposal("compterTotal", NatureProposalKotlin.FUNCTION),
        )
        val arrangementList = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = "compte"),
        )
        assertEquals(
            listOf("compte", "compteRendu", "compterTotal", "companion"),
            arrangementList.proposals.map { it.label },
            "EXACT d'abord, puis nature (variable avant mot-clé), puis longueur (liftShorter)",
        )
    }

    @Test
    fun `chain-standard---nature-dependante-of-context-member`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        val candidates = listOf(
            proposal("append", NatureProposalKotlin.FUNCTION),
            proposal("text", NatureProposalKotlin.PROPERTY),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.MEMBER, prefix = ""),
        )
        assertEquals(
            listOf("text", "append"),
            list.proposals.map { it.label },
            "en contexte membre, la propriété précède la fonction",
        )
    }

    // ── Chantiers C1/C2 (plan de parité Kotlin) : le poids d'appelable
    // et la distance au récepteur rangent le régime MEMBRE. ────────────

    @Test
    fun `chantier-c1---le-poids-d-appelable-rangre-membre-avant-extensions`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        // Même nature (FONCTION), même grade de correspondance : seul le
        // POIDS D'APPELABLE départage — membre du récepteur (0), extension
        // du projet (1), extension de bibliothèque (2), portée
        // universelle (3).
        val candidates = listOf(
            ProposalKotlin("let", NatureProposalKotlin.FUNCTION, poidsAppelable = 1),
            ProposalKotlin("toString", NatureProposalKotlin.FUNCTION, poidsAppelable = 3),
            ProposalKotlin("demarrer", NatureProposalKotlin.FUNCTION, poidsAppelable = 0),
            ProposalKotlin("map", NatureProposalKotlin.FUNCTION, poidsAppelable = 2),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.MEMBER, prefix = ""),
        )
        assertEquals(
            listOf("demarrer", "let", "map", "toString"),
            list.proposals.map { it.label },
            "membre du récepteur < extension du projet < extension de bibliothèque < portée universelle",
        )
    }

    @Test
    fun `chantier-c1---sans-signal-la-chaine-ne-bouge-pas`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        // Toutes au même poids (le régime de NOM : aucun signal) : la
        // chaîne d'avant (nature, longueur, alphabétique) décide seule.
        val candidates = listOf(
            proposal("zanzibar"),
            proposal("alphabet"),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = ""),
        )
        assertEquals(
            listOf("alphabet", "zanzibar"),
            list.proposals.map { it.label },
            "un poids constant ne réordonne RIEN",
        )
    }

    @Test
    fun `chantier-c2---la-distance-au-recepteur-met-sa-classe-avant-le-parent`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        // Même nature, même poids d'appelable : la DISTANCE départage —
        // le membre déclaré par SA classe (0) avant celui du supertype (1).
        val candidates = listOf(
            ProposalKotlin("heritage", NatureProposalKotlin.PROPERTY, distanceReceveur = 1),
            ProposalKotlin("propre", NatureProposalKotlin.PROPERTY, distanceReceveur = 0),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.MEMBER, prefix = ""),
        )
        assertEquals(
            listOf("propre", "heritage"),
            list.proposals.map { it.label },
            "le membre de SA classe précède celui du supertype",
        )
    }

    @Test
    fun `chantier-c1---le-poids-prime-sur-la-distance`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        // Un membre HÉRITÉ (distance 1) reste DEVANT une extension du
        // projet (poids 1) : la dimension appelable précède la dimension
        // distance dans la chaîne.
        val candidates = listOf(
            ProposalKotlin("extensionProjet", NatureProposalKotlin.FUNCTION, poidsAppelable = 1, distanceReceveur = 0),
            ProposalKotlin("membreHerite", NatureProposalKotlin.FUNCTION, poidsAppelable = 0, distanceReceveur = 1),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.MEMBER, prefix = ""),
        )
        assertEquals(
            listOf("membreHerite", "extensionProjet"),
            list.proposals.map { it.label },
            "l'appelable (dimension antérieure) prime sur la distance",
        )
    }

    @Test
    fun `chain-standard---nature-dependante-of-context-import`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        val candidates = listOf(
            proposal("TextView", NatureProposalKotlin.CLASSE),
            proposal("widget", NatureProposalKotlin.PKG),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.IMPORT, prefix = ""),
        )
        assertEquals(
            listOf("widget", "TextView"),
            list.proposals.map { it.label },
            "en contexte d'import, le paquet domine le type (miroir fiche 008 Java)",
        )
    }

    @Test
    fun `chain-standard---tiebreak-alphabetique-deterministic`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        val candidates = listOf(
            proposal("abc", NatureProposalKotlin.WORD_KEY),
            proposal("xyz", NatureProposalKotlin.WORD_KEY),
            proposal("mno", NatureProposalKotlin.WORD_KEY),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = ""),
        )
        assertEquals(
            listOf("abc", "mno", "xyz"),
            list.proposals.map { it.label },
            "les égaux se départagent alphabétiquement (ordre total déterministe)",
        )
    }

    // ── Le gel (contrat « zéro saut de liste ») ────────────────────────

    @Test
    fun `frozen---a-head-frozen-ne-descend-never-quand-the-prefix-saffine`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        val candidates = listOf(
            proposal("compte"),
            proposal("compteRendu"),
            proposal("compter"),
            proposal("compteTotal"),
            proposal("compteAnnexe"),
            proposal("compterTotal"),
            proposal("compteActif"),
            proposal("compteBase"),
            proposal("compteCle"),
            proposal("compteDelta"),
        )
        // Frappe 1 : "compte" — la tête se gèle.
        val first = arrangement.arranger(
            keyContext = "session|NOM|42",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = "compte"),
        )
        // Frappe 2 : "compter" — le préfixe s'affine, les items disparaissent
        // (filtre simulé : le client retire les non-correspondants).
        val second = arrangement.arranger(
            keyContext = "session|NOM|42",
            candidates = candidates.filter { it.label.startsWith("compter") },
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = "compter"),
        )
        val headFirst = first.proposals.take(ArrangementListKotlin.FROZEN_MAX).map { it.label }
        val headSecond = second.proposals.map { it.label }
        for ((rank, label) in headFirst.withIndex()) {
            if (label !in headSecond) continue // ne survit pas au filtre : légal
            val newRank = headSecond.indexOf(label)
            assertTrue(
                newRank <= rank,
                "« $label » rang $rank → $newRank : une tête gelée ne peut que MONTER (disparition des items au-dessus), jamais descendre",
            )
        }
    }

    @Test
    fun `frozen---un-new-venu-ne-deplace-pas-a-head-frozen`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        // Frappe 1 : une seule candidate.
        val first = arrangement.arranger(
            keyContext = "cle",
            candidates = listOf(proposal("compte")),
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = "c"),
        )
        assertEquals(listOf("compte"), first.proposals.map { it.label })
        // Frappe 2 : trois candidates dont deux nouvelles qui BATTRAIENT
        // "compte" à l'ordre de la chaîne (courtes, alphabétiquement
        // avant) — le gel maintient "compte" à SON rang (premier).
        val second = arrangement.arranger(
            keyContext = "cle",
            candidates = listOf(proposal("compte"), proposal("cb"), proposal("ca")),
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = "c"),
        )
        assertEquals(
            "compte",
            second.proposals.first().label,
            "le gel fige la tête déjà affichée : le nouveau venu ne la déplace pas (ordre brut : ${second.proposals.map { it.label }})",
        )
    }

    @Test
    fun `frozen---keys-distinctes,-gels-independants`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        arrangement.arranger(
            keyContext = "doc-a|NOM|10",
            candidates = listOf(proposal("alpha")),
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = "a"),
        )
        val other = arrangement.arranger(
            keyContext = "doc-b|NOM|10",
            candidates = listOf(proposal("alpha"), proposal("beta")),
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = ""),
        )
        assertEquals(
            listOf("beta", "alpha"),
            other.proposals.map { it.label },
            "sans gel sous cette clé, l'ordre de la chaîne s'applique (liftShorter : beta 4 lettres < alpha 5)",
        )
    }

    // ── Le trim honnête ────────────────────────────────────────────────

    @Test
    fun `trim---cap-and-total-real-honnêtes`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        val candidates = (1..200).map { proposal("item%03d".format(it)) }
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = ""),
            limit = ArrangementListKotlin.LIMIT_DISPLAY,
        )
        assertEquals(ArrangementListKotlin.LIMIT_DISPLAY, list.proposals.size, "la liste est plafonnée")
        assertEquals(200, list.totalAvailable, "le total réel voyage (le plafond ne ment pas)")
        assertTrue(list.tronquee, "la troncature est signalée")
    }

    @Test
    fun `trim-member---the-chain-of-receiver-is-served-whole`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        val candidates = (1..300).map { proposal("membre%03d".format(it)) }
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.MEMBER, prefix = ""),
            limit = ArrangementListKotlin.LIMIT_MEMBER,
        )
        assertEquals(300, list.proposals.size, "un espace membre borné (≤ 512) se sert ENTIER (frontière RPC)")
        assertEquals(300, list.totalAvailable)
        assertTrue(!list.tronquee)
    }

    // ── Le compteur d'usage (opt-in) ───────────────────────────────────

    @Test
    fun `counter-usage---increment,-compte-,-purge-(cycle-of-vie)`() {
        val file = root.resolve("etat/usage.properties")
        val counter = CounterUsageKotlin(file)
        assertEquals(0, counter.compter("compte"), "inconnu : compte nul")
        counter.increment("compte")
        counter.increment("compte")
        counter.increment("text")
        assertEquals(2, counter.compter("compte"))
        assertEquals(1, counter.compter("text"))
        // Le fichier d'état est écrit (persistance locale).
        assertTrue(Files.isRegularFile(file), "l'état persiste localement")
        // Une NOUVELLE instance relit le même fichier.
        val relue = CounterUsageKotlin(file)
        assertEquals(2, relue.compter("compte"), "l'état se recharge")
        // Purge : comptes vidés, fichier supprimé.
        counter.purger()
        assertEquals(0, counter.compter("compte"))
        assertTrue(!Files.exists(file), "la purge supprime le fichier d'état")
    }

    // ── La chaîne naïve (le comparatif du banc) ────────────────────────

    @Test
    fun `chain-naive---alphabetique-sole-(the-statu-quo-without-design)`() {
        val naive = ChainRankingKotlin(listOf(ScorerAlphabetiqueKotlin()))
        val arrangement = ArrangementListKotlin(naive)
        val candidates = listOf(
            proposal("zeta", NatureProposalKotlin.VARIABLE),
            proposal("alpha", NatureProposalKotlin.WORD_KEY),
            proposal("milieu", NatureProposalKotlin.FUNCTION),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = ""),
        )
        assertEquals(
            listOf("alpha", "milieu", "zeta"),
            list.proposals.map { it.label },
            "la chaîne naïve trie alphabétiquement SEULE (la baseline du banc)",
        )
    }

    // ── Chantier C3 (plan de parité Kotlin) : la candidate EN PORTÉE
    // (aucun import à ajouter) précède celle qui en exige un. ─────────

    @Test
    fun `chantier-c3---in-scope-precedes-the-import-requiring-candidate`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        // Même nature, même longueur (le plus court ne peut pas gagner
        // par la longueur) : seule la PORTÉE départage — la classe déjà
        // importée devant la classe qui exige une directive.
        val candidates = listOf(
            ProposalKotlin("ZzzExigee", NatureProposalKotlin.CLASSE, fqcnImport = "demo.ZzzExigee", inScope = false),
            ProposalKotlin("AaaImportee", NatureProposalKotlin.CLASSE, fqcnImport = "demo.AaaImportee", inScope = true),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = ""),
        )
        assertEquals(
            listOf("AaaImportee", "ZzzExigee"),
            list.proposals.map { it.label },
            "la candidate EN PORTÉE précède celle qui exige un import (C3 bat la longueur)",
        )
    }

    @Test
    fun `chantier-c3---without-import-candidates-the-chain-does-not-move`() {
        val arrangement = ArrangementListKotlin(ChainRankingKotlin())
        // Toutes en portée (le défaut — membres, locales, mots-clés) : la
        // chaîne d'avant (longueur, alphabétique) décide seule.
        val candidates = listOf(
            proposal("zanzibar"),
            proposal("alphabet"),
        )
        val list = arrangement.arranger(
            keyContext = "cle",
            candidates = candidates,
            context = ContextRankingKotlin(KindContextKotlin.NAME, prefix = ""),
        )
        assertEquals(
            listOf("alphabet", "zanzibar"),
            list.proposals.map { it.label },
            "sans candidat à importer, la dimension en-portée est CONSTANTE (aucun réordonnancement)",
        )
    }
}
