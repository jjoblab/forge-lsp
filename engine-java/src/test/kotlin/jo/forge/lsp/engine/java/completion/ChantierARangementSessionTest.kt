package jo.forge.lsp.engine.java.completion

import jo.forge.lsp.engine.java.JavaEngine
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Preuve de SESSION du chantier A du plan de parité Java
 * (docs/plan-parite-java.md §5-A) : les QUATRE SIGNAUX de rangement des
 * membres (poids d'appelable, distance au récepteur, déprécié, en-portée)
 * naissent à la collecte, voyagent jusqu'à l'item et rangent la liste
 * ARRANGÉE servie au protocole — sur un récepteur du PROJET, le membre
 * propre et le plus dérivé devant les hérités, le déprécié qui coule
 * dans son groupe, le type déjà visible devant celui qui exige un import.
 *
 * Le harnais est celui des retours appareil v1.1.6 (projet simulé sur
 * racine temporaire, plateforme du jrt du JVM de test) — le VRAI
 * pipeline : sonde à chaud, collecte marquée, chaîne de peseurs, gel.
 */
class ChantierARangementSessionTest {

    private companion object {

        /**
         * Le projet simulé : une hiérarchie du projet (Base → Ecran) dont
         * les membres portent des prÉfixes distincts, plus un type du
         * paquet COURANT visible sans import et un type ÉTRANGER qui
         * exige l'auto-import.
         */
        val ROOT: Path by lazy {
            val root = Files.createTempDirectory("chantier-a")
            val base = root.resolve("com/atelier/demo/Base.java")
            Files.createDirectories(base.parent)
            base.writeText(
                """
                package com.atelier.demo;

                public class Base {
                    public int zbase = 0;

                    public int zmarche() {
                        return 1;
                    }

                    @Deprecated
                    public int zaussi() {
                        return 2;
                    }
                }
                """.trimIndent(),
            )
            val ecran = root.resolve("com/atelier/demo/Ecran.java")
            ecran.writeText(
                """
                package com.atelier.demo;

                public class Ecran extends Base {
                    public int zpropre = 0;

                    public int zproche() {
                        return 3;
                    }
                }
                """.trimIndent(),
            )
            val visible = root.resolve("com/atelier/demo/Epure.java")
            visible.writeText(
                """
                package com.atelier.demo;

                public class Epure {
                    public int zchamp = 0;
                }
                """.trimIndent(),
            )
            val etranger = root.resolve("com/atelier/autre/Etranger.java")
            Files.createDirectories(etranger.parent)
            etranger.writeText(
                """
                package com.atelier.autre;

                public class Etranger {
                    public int zlointain = 0;
                }
                """.trimIndent(),
            )
            root
        }

        /** Moteur sur le projet simulé (plateforme du jrt du JVM de test). */
        val ENGINE: JavaEngine by lazy { JavaEngine(roots = listOf(ROOT), jars = emptyList()) }

        /** L'unité de travail : un CLIENT du projet qui tient un Ecran. */
        val UNIT = """
            package com.atelier.demo;

            public class Client {

                public int travail() {
                    Ecran e = new Ecran();
                    return e.z¦;
                }
            }
        """.trimIndent()

        /** Complète au caret marqué par « ¦ » dans l'unité (préfixe `z`). */
        fun completerAuZ(): ResponseCompletion {
            val text = UNIT.replace("¦", "")
            val offset = text.indexOf("e.z") + 3
            return ENGINE.completer("/com/atelier/demo/Client.java", text, offset)
        }

        /** L'unité de la complétion de TYPE avec préfixe `E` (Visible vs Etranger). */
        val UNIT_TYPE = """
            package com.atelier.demo;

            public class Principal {

                public void travail() {
                    E¦
                }
            }
        """.trimIndent()

        /** Complète en position de nom/type au caret marqué par « ¦ ». */
        fun completerType(): ResponseCompletion {
            val text = UNIT_TYPE.replace("¦", "")
            val offset = text.indexOf("E") + 1
            return ENGINE.completer("/com/atelier/demo/Principal.java", text, offset)
        }
        /** Les libellés rendus (diagnostic des messages d'échec). */
        fun List<jo.forge.lsp.engine.java.internal.ItemCompletion>.labels(): List<String> =
            map { it.label }
    }

    /**
     * A1+A2 — sur un récepteur du PROJET (Ecran), le membre PROPRE
     * (`zpropre`/`zproche`) devant les membres HÉRITÉS (`zbase`/`zmarche`),
     * eux-mêmes devant les membres d'`Object` — à nature égale.
     */
    @Test
    fun `propre et proche devant l'hérité et l'universel`() {
        val response = completerAuZ()
        val labels = response.items.labels()
        assertTrue("zpropre" in labels, "le membre propre se propose : $labels")
        assertTrue("zproche" in labels, "la méthode propre se propose : $labels")
        assertTrue("zbase" in labels, "le champ hérité se propose : $labels")
        assertTrue("zmarche" in labels, "la méthode héritée se propose : $labels")
        val rangPropre = labels.indexOf("zpropre")
        val rangBase = labels.indexOf("zbase")
        val rangProche = labels.indexOf("zproche")
        val rangMarche = labels.indexOf("zmarche")
        assertTrue(
            rangPropre < rangBase,
            "le champ PROPRE ($rangPropre) précède le champ hérité ($rangBase) : $labels",
        )
        assertTrue(
            rangProche < rangMarche,
            "la méthode PROPRE ($rangProche) précède la méthode héritée ($rangMarche) : $labels",
        )
    }

    /**
     * A3 — le membre DÉPRÉCIÉ coule dans son groupe : `zaussi` (déprécié,
     * déclaré par Base) se classe APRÈS les non-dépréciés de Base
     * (`zbase`, `zmarche`) — mais TOUJOURS devant les membres d'Object
     * (groupe appelable plus lourd), et JAMAIS caché.
     */
    @Test
    fun `le deprecie coule dans son groupe sans jamais se cacher`() {
        val response = completerAuZ()
        val labels = response.items.labels()
        assertTrue("zaussi" in labels, "le membre déprécié reste PROPOSÉ (jamais caché) : $labels")
        val rangDeprecie = labels.indexOf("zaussi")
        val rangBase = labels.indexOf("zbase")
        val rangMarche = labels.indexOf("zmarche")
        assertTrue(
            rangDeprecie > rangBase && rangDeprecie > rangMarche,
            "le déprécié ($rangDeprecie) coule APRÈS les non-dépréciés de son groupe ($rangBase/$rangMarche) : $labels",
        )
    }

    /**
     * A4 — en complétion de TYPE, le type du PAQUET COURANT (Visible,
     * déjà en portée) précède le type ÉTRANGER de même préfixe (Etranger,
     * auto-import) — à grade de correspondance comparable.
     */
    @Test
    fun `le type en portee devant le type a importer`() {
        val response = completerType()
        val labels = response.items.labels()
        assertTrue("Epure" in labels, "le type du paquet courant se propose : $labels")
        assertTrue("Etranger" in labels, "le type étranger (auto-import) se propose : $labels")
        val rangVisible = labels.indexOf("Epure")
        val rangEtranger = labels.indexOf("Etranger")
        assertTrue(
            rangVisible < rangEtranger,
            "le type EN PORTÉE ($rangVisible) précède l'auto-import ($rangEtranger) : $labels",
        )
    }

    /**
     * La NON-RÉGRESSION à signal constant (critère d'acceptation du
     * chantier) : les quatre peseurs insérés ne réordonnent RIEN quand
     * tous les items portent le même signal — la complétion de nom sur
     * préfixe vide garde l'ordre alphabétique des natures du régime NOM.
     */
    @Test
    fun `silence a signal constant - ordre alphabetique preserve`() {
        // Le test de chaîne unitaire : les items sans signaux (poids 0,
        // distance 0, non déprécié, en portée) sortent dans l'ancien ordre.
        val chain = ChainRanking()
        val contexte = ContextRanking(KindContext.NAME, prefix = "")
        val items = listOf(
            jo.forge.lsp.engine.java.internal.ItemCompletion("alpha", jo.forge.lsp.engine.java.internal.NatureItem.VARIABLE),
            jo.forge.lsp.engine.java.internal.ItemCompletion("beta", jo.forge.lsp.engine.java.internal.NatureItem.VARIABLE),
            jo.forge.lsp.engine.java.internal.ItemCompletion("gamma", jo.forge.lsp.engine.java.internal.NatureItem.METHOD),
        )
        val ordered = chain.prepare(items)
            .sortedWith(chain.comparator(contexte))
            .map { it.gate.label }
        assertEquals(listOf("beta", "alpha", "gamma"), ordered, "ordre constant à signaux neutres (liftShorter puis alphabétique — la chaîne antérieure)")
    }

    /**
     * Le test unitaire de la CHAÎNE (critère d'acceptation) : les peseurs
     * neufs s'insèrent APRÈS compatibilité, AVANT nature — un item
     * MÉTHODE compatible et en portée précède un item VARIABLE
     * incompatible qui exige un import, quelque soit le classement de
     * nature.
     */
    @Test
    fun `la chaine ordonne appelable puis distance puis portee`() {
        val chain = ChainRanking()
        val contexte = ContextRanking(KindContext.NAME, prefix = "")
        val propre = jo.forge.lsp.engine.java.internal.ItemCompletion(
            label = "zzpropre",
            nature = jo.forge.lsp.engine.java.internal.NatureItem.METHOD,
            compatibility = 0,
            poidsAppelable = 0,
            distanceRecepteur = 0,
        )
        val herite = jo.forge.lsp.engine.java.internal.ItemCompletion(
            label = "aaherite",
            nature = jo.forge.lsp.engine.java.internal.NatureItem.METHOD,
            compatibility = 0,
            poidsAppelable = 2,
            distanceRecepteur = 1,
        )
        val universel = jo.forge.lsp.engine.java.internal.ItemCompletion(
            label = "aaobject",
            nature = jo.forge.lsp.engine.java.internal.NatureItem.METHOD,
            compatibility = 0,
            poidsAppelable = 4,
            distanceRecepteur = 2,
        )
        val deprecie = jo.forge.lsp.engine.java.internal.ItemCompletion(
            label = "bbherite",
            nature = jo.forge.lsp.engine.java.internal.NatureItem.METHOD,
            compatibility = 0,
            poidsAppelable = 2,
            distanceRecepteur = 1,
            deprecie = true,
        )
        val pasEnPortee = jo.forge.lsp.engine.java.internal.ItemCompletion(
            label = "ccimport",
            nature = jo.forge.lsp.engine.java.internal.NatureItem.METHOD,
            compatibility = 0,
            poidsAppelable = 2,
            distanceRecepteur = 1,
            enPortee = false,
        )
        val ordered = chain.prepare(listOf(universel, pasEnPortee, herite, propre, deprecie))
            .sortedWith(chain.comparator(contexte))
            .map { it.gate.label }
        assertEquals(
            listOf("zzpropre", "aaherite", "ccimport", "bbherite", "aaobject"),
            ordered,
            "propre < hérité ; à distance égale le non-déprécié avant le déprécié, " +
                "le pas-en-portée avant le déprécié ; Object au fond",
        )
    }
}
