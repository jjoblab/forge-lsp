package jo.forge.lsp.engine.java.completion

import jo.forge.lsp.engine.java.JavaEngine
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Preuve de SESSION du chantier E du plan de parité Java
 * (docs/plan-parite-java.md §5-E) : `Foo x = new |` propose les classes
 * CONCRÈTES de la hiérarchie du type attendu — une sous-classe concrète
 * de Foo proposée, JAMAIS Foo abstrait ni une interface ; le `new Foo()|`
 * complet reste le régime de type ordinaire (le négatif).
 *
 * La marche des BINDINGS ECJ (aucun index neuf) : hierarchyComplete de
 * l'attendu, filtre instanciable, compatibilité dominante, cap 24.
 */
class ChantierESousClassesNewTest {

    private companion object {

        /** Le projet simulé : une hiérarchie Foo abstraite → Bar, Baz concrètes. */
        val ROOT: Path by lazy {
            val root = Files.createTempDirectory("chantier-e")
            val foo = root.resolve("com/atelier/demo/Foo.java")
            Files.createDirectories(foo.parent)
            foo.writeText(
                """
                package com.atelier.demo;

                public abstract class Foo {
                    public abstract int calcul();
                }
                """.trimIndent(),
            )
            val bar = root.resolve("com/atelier/demo/Bar.java")
            bar.writeText(
                """
                package com.atelier.demo;

                public class Bar extends Foo {
                    @Override
                    public int calcul() {
                        return 1;
                    }
                }
                """.trimIndent(),
            )
            val baz = root.resolve("com/atelier/demo/Baz.java")
            baz.writeText(
                """
                package com.atelier.demo;

                public class Baz extends Foo {
                    @Override
                    public int calcul() {
                        return 2;
                    }
                }
                """.trimIndent(),
            )
            val qux = root.resolve("com/atelier/demo/Qux.java")
            qux.writeText(
                """
                package com.atelier.demo;

                public abstract class Qux extends Foo {
                    // abstraite SANS implémentation : jamais proposée à new
                }
                """.trimIndent(),
            )
            root
        }

        /** Moteur sur le projet simulé. */
        val ENGINE: JavaEngine by lazy { JavaEngine(roots = listOf(ROOT), jars = emptyList()) }

        /** L'unité de travail : une locale Foo initialisée par new. */
        val UNIT = """
            package com.atelier.demo;

            public class Client {

                public int travail() {
                    Foo x = new ¦;
                    return x.calcul();
                }
            }
        """.trimIndent()

        /** Complète au caret marqué par « ¦ » (le point du new attendu). */
        fun completerAuNew(): ResponseCompletion {
            val text = UNIT.replace("¦", "")
            val offset = text.indexOf("new ") + 4
            return ENGINE.completer("/com/atelier/demo/Client.java", text, offset)
        }
    }

    @Test
    fun `les sous-classes concretes du type attendu se proposent`() {
        val response = completerAuNew()
        val labels = response.items.map { it.label }
        assertTrue("Bar" in labels, "« Bar » (concrète de Foo) proposée à `Foo x = new |` : $labels")
        assertTrue("Baz" in labels, "« Baz » (concrète de Foo) proposée : $labels")
    }

    @Test
    fun `jamais l-abstrait ni la racine abstraite`() {
        val response = completerAuNew()
        val labels = response.items.map { it.label }
        assertTrue(
            "Foo" !in labels,
            "« Foo » ABSTRAITE n'est jamais proposée à `new |` (filtre instanciable) : $labels",
        )
        assertTrue(
            "Qux" !in labels,
            "« Qux » abstraite SANS implémentation n'est jamais proposée : $labels",
        )
    }

    @Test
    fun `les sous-classes portent la compatibilite dominante`() {
        val response = completerAuNew()
        val bars = response.items.filter { it.label == "Bar" }
        assertTrue(bars.isNotEmpty(), "« Bar » proposée")
        assertTrue(
            bars.size == 1,
            "« Bar » apparaît UNE SEULE fois (la marche tamponne le visible, jamais de doublon) : ${bars.map { it.compatibility }}",
        )
        assertTrue(
            bars[0].compatibility == 0,
            "la sous-classe du type attendu est TYPE-COMPatible par construction (compatibilité 0) : ${bars[0].compatibility}",
        )
    }

    @Test
    fun `le negatif - le new complet reste le regime de type ordinaire`() {
        // `new Bar()|` COMPLET : le caret APRÈS les parenthèses — la
        // complétion n'est plus dans le genre type de l'allocation mais
        // à la position d'argument/identifiant — les sous-classes ne
        // déferlent PAS hors de leur place.
        val text = UNIT.replace("new ¦;", "new Bar();")
        val offset = text.indexOf("new Bar()") + 9
        val response = ENGINE.completer("/com/atelier/demo/Client.java", text, offset)
        assertTrue(
            response.kind != KindContext.TYPE || response.items.none { it.label == "Baz" && it.compatibility == 0 },
            "le `new` COMPLET ne re-propos pas la marche des sous-classes hors de sa place : ${response.items.map { it.label }.take(6)} (genre ${response.kind})",
        )
    }
}
