// forge-lsp — preuves de la mémoïsation PAR DÉCLARATION (chantier G du
// plan de parité Kotlin — docs/plan-parite-kotlin.md §5-G). Code NEUF
// jjoblab (clean-room) : une frappe dans UN corps ne re-parcourt que CE
// corps (compteur de visites — la preuve du plan), les déclarations
// intactes se REPORTENT avec leurs plages ré-ancrées, les gardes (noms
// déclarés, univers) ré-ouvrent TOUTE la passe quand leur monde bouge —
// et la passe reportée EGALE la passe complète (preuve d'équivalence).
package jo.forge.lsp.engine.kotlin.session

import jo.forge.lsp.engine.kotlin.api.ClasspathKotlin
import jo.forge.lsp.engine.kotlin.api.CodeDiagnosticKotlin
import jo.forge.lsp.engine.kotlin.api.KotlinLanguageEngineService
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * Le chantier G — la mémoïsation par déclaration, sur une session
 * branchée au classpath VIDE mais DÉCLARÉ (le montage de la fiche 017 :
 * l'univers établi rend les preuves d'absence vives — `kt.unresolved`
 * y naît pour tout nom inconnu).
 */
class ChantierGParDeclarationTest {

    /** Session branchée sur un classpath VIDE mais DÉCLARÉ (univers établi). */
    private fun session(): SessionLanguageKotlinDocuments {
        val engine = KotlinLanguageEngineService.unique as KotlinLanguageEngineCore
        val classpath = ClasspathKotlin(entries = emptyList(), rootsSources = emptyList())
        engine.definirClasspath(classpath)
        val session = engine.createSession() as SessionLanguageKotlinDocuments
        session.definirClasspath(classpath)
        attendreCouvert(session)
        return session
    }

    /**
     * Les EMPREINTES comparables d'une liste de diagnostics (le modèle
     * neutre n'a pas d'égalité structurelle — les champs significatifs
     * se comparent : code, plage, message).
     */
    private fun empreintes(diagnostics: List<jo.forge.lsp.engine.kotlin.api.DiagnosticKotlin>) =
        diagnostics.map { Triple(it.code, it.range.start to it.range.end, it.message) }

    /** Attend (sondage borné) que le guichet serve le snapshot publié. */
    private fun attendreCouvert(
        session: SessionLanguageKotlinDocuments,
        seconds: Long = 90,
    ) {
        val limit = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < limit) {
            if (session.indexSiPret() != null) return
            Thread.sleep(10)
        }
        throw AssertionError("la passe du moteur n'a pas publié (guichet toujours muet)")
    }

    // ------------------------------------------------------------------
    // LA PREUVE DU PLAN — le compteur de visites.
    // ------------------------------------------------------------------

    /**
     * Une frappe dans LE CORPS d'une déclaration ne re-parcourt QUE cette
     * déclaration (le compteur de visites) — les autres se REPORTENT, leurs
     * diagnostics exacts, leurs plages intactes (l'édition est en dessous).
     */
    @Test
    fun `visits - a keystroke in one body re-visits only that declaration`() {
        val session = session()
        try {
            val source =
                "fun a() {\n    introuvableA\n}\n\n" +
                    "fun b() {\n    introuvableB\n}\n\n" +
                    "fun c() = 1\n"
            val uri = "file:///corps.kt"
            session.open(uri, source)

            val before = session.diagnostics(uri)
            assertEquals(
                3, session.passeParDeclaration.visits,
                "the first pass visits ALL three declarations (fresh memo)",
            )
            assertEquals(
                2, before.count { it.code == CodeDiagnosticKotlin.REFERENCE_NON_RESOLVED },
                "the two unknown names are flagged",
            )

            // LA FRAPPE dans le corps de b (une référence rallongée : le
            // corps change, AUCUN nom déclaré ne naît ni ne meurt).
            session.modifier(uri, source.replace("introuvableB", "introuvableBis"))
            val after = session.diagnostics(uri)
            assertEquals(
                1, session.passeParDeclaration.visits,
                "only the TOUCHED declaration is re-visited — the others are reported",
            )
            assertEquals(
                2, after.count { it.code == CodeDiagnosticKotlin.REFERENCE_NON_RESOLVED },
                "the reported declaration keeps its exact facts",
            )
            // La preuve d'équivalence : la même diagnostic-liste qu'une
            // passe COMPLÈTE fraîche (un document neuf, tout re-visité).
            val uriFrais = "file:///corps-frais.kt"
            session.open(uriFrais, source.replace("introuvableB", "introuvableBis"))
            assertEquals(
                empreintes(session.diagnostics(uriFrais)), empreintes(after),
                "the reported pass EQUALS the full fresh pass",
            )
        } finally {
            session.close()
        }
    }

    /**
     * Un déplacement (l'édition AU-DESSUS) ne re-visite RIEN : les clés de
     * forme tiennent, les plages se RÉ-ANCENT aux offsets neufs (la preuve
     * que le report ne ment jamais sur la position).
     */
    @Test
    fun `re-anchoring - a shift above moves the reported ranges`() {
        val session = session()
        try {
            val source = "fun a() {\n    introuvable\n}\n\nfun b() = 1\n"
            val uri = "file:///decalage.kt"
            session.open(uri, source)
            session.diagnostics(uri)
            assertEquals(2, session.passeParDeclaration.visits)

            // Une LIGNE DE COMMENTAIRE naît AU-DESSUS : aucune
            // déclaration ne change de forme, la signature du document
            // (paquet, imports, noms déclarés) demeure — tout se
            // reporte, RIEN ne se re-visite.
            val shifted = "// le décalage\n" + source
            session.modifier(uri, shifted)
            val after = session.diagnostics(uri)
            assertEquals(
                0, session.passeParDeclaration.visits,
                "a shift re-visits NOTHING — every declaration is reported",
            )
            val unresolved = after.single { it.code == CodeDiagnosticKotlin.REFERENCE_NON_RESOLVED }
            assertEquals(
                "introuvable",
                shifted.substring(unresolved.range.start, unresolved.range.end),
                "the reported range carries the NEW offsets",
            )
            // Équivalence avec la passe complète fraîche.
            val uriFrais = "file:///decalage-frais.kt"
            session.open(uriFrais, shifted)
            assertEquals(
                empreintes(session.diagnostics(uriFrais)), empreintes(after),
                "the re-anchored pass EQUALS the full fresh pass",
            )
        } finally {
            session.close()
        }
    }

    // ------------------------------------------------------------------
    // Les gardes — l'honnêteté d'abord.
    // ------------------------------------------------------------------

    /**
     * La SIGNATURE DES NOMS : un nom DÉCLARÉ qui naît n'importe où ré-ouvre
     * TOUTE la passe (il peut taire un `kt.unresolved` d'une autre
     * déclaration — la garde « jamais signalé » de la fiche 017).
     */
    @Test
    fun `names guard - a new declared name re-opens the whole pass`() {
        val session = session()
        try {
            val source =
                "fun a() {\n    introuvable\n}\n\nfun b() = 1\n"
            val uri = "file:///garde-noms.kt"
            session.open(uri, source)
            assertEquals(1, session.diagnostics(uri).count { it.code == CodeDiagnosticKotlin.REFERENCE_NON_RESOLVED })

            // Un NOM DÉCLARÉ naît dans b : la signature du document
            // change — la passe entière se ré-ouvre (le nom nouveau peut
            // taire le diagnostic de a).
            session.modifier(uri, source.replace("fun b() = 1", "fun b(): Int {\n    val introuvable = 1\n    return introuvable\n}"))
            val after = session.diagnostics(uri)
            assertEquals(
                2, session.passeParDeclaration.visits,
                "a declared name re-opens BOTH declarations",
            )
            assertTrue(
                after.none { it.code == CodeDiagnosticKotlin.REFERENCE_NON_RESOLVED },
                "the declared name mutes the reference (the guard healed)",
            )
        } finally {
            session.close()
        }
    }

    /**
     * La VERSION DE L'UNIVERS : un document qui s'OUVRE avance le monde
     * (ses contributions changent) — le memo des AUTRES ne sert plus,
     * leur passe se ré-ouvre entière.
     */
    @Test
    fun `universe guard - another document opening re-opens the pass`() {
        val session = session()
        try {
            val source = "fun a() {\n    introuvable\n}\n"
            val uri = "file:///garde-univers.kt"
            session.open(uri, source)
            session.diagnostics(uri)
            assertEquals(1, session.passeParDeclaration.visits)

            // UN AUTRE DOCUMENT s'ouvre : l'univers avance (ses
            // contributions nourrissent le modèle) — le memo du premier
            // ne sert plus.
            session.open("file:///autre.kt", "class Autre\n")
            session.diagnostics(uri)
            assertEquals(
                1, session.passeParDeclaration.visits,
                "the universe moved — the memo does not serve, the pass re-opens",
            )
        } finally {
            session.close()
        }
    }

    /**
     * La FERMETURE d'un document avance le monde pareillement (ses
     * contributions partent) : le memo des autres ne sert plus.
     */
    @Test
    fun `universe guard - a document closing re-opens the pass`() {
        val session = session()
        try {
            val autre = "file:///partant.kt"
            session.open(autre, "class Partant\n")
            session.diagnostics(autre)

            val uri = "file:///reste.kt"
            session.open(uri, "fun a() {\n    introuvable\n}\n")
            session.diagnostics(uri)
            assertEquals(1, session.passeParDeclaration.visits)

            session.close(autre)
            session.diagnostics(uri)
            assertEquals(
                1, session.passeParDeclaration.visits,
                "a document left — the memo does not serve",
            )
        } finally {
            session.close()
        }
    }
}
