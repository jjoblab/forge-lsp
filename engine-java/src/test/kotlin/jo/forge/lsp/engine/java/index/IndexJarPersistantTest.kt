package jo.forge.lsp.engine.java.index

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import jo.forge.lsp.core.index.SymbolIndex

/**
 * L'index persistant des dépendances (lot L4) : le premier scan écrit le
 * cache, le second ouvre SANS re-scan (« pas de re-scan complet à chaque
 * démarrage »), un jar changé (empreinte différente) est re-scanné, et les
 * deux contrats ([jo.forge.lsp.engine.java.IndexNames] pour le moteur,
 * [SymbolIndex] pour lsp-core) répondent — y compris les membres statiques
 * lus À LA DEMANDE dans le vrai binaire ecj-art.
 */
class IndexJarPersistantTest {

    /** Un petit jar de fixture : des entrées .class VIDES (le scan ne lit que les NOMS d'entrées). */
    private fun jarDeFixture(repertoire: Path, nom: String, vararg classes: String): Path {
        val jar = repertoire.resolve(nom)
        ZipOutputStream(Files.newOutputStream(jar)).use { zip ->
            for (fqcn in classes) {
                zip.putNextEntry(ZipEntry(fqcn.replace('.', '/') + ".class"))
                zip.closeEntry()
            }
        }
        return jar
    }

    @Test
    fun `le second demarrage ouvre sans re-scan`() {
        val racine = Files.createTempDirectory("index-cache")
        val jar = jarDeFixture(
            racine, "demo.jar",
            "demo.Exemple", "demo.Interne\$Imbriquee", "demo.sous.Autre",
        )

        val premier = IndexJarPersistant(racine.resolve("cache"), listOf(jar))
        assertEquals(1, premier.jarsRescannes, "le premier démarrage scanne le jar")
        assertTrue(Files.isRegularFile(racine.resolve("cache/index-java-v1.tsv")), "le cache est écrit")

        // Le second démarrage : MÊME jar (empreinte identique) — 0 re-scan.
        val second = IndexJarPersistant(racine.resolve("cache"), listOf(jar))
        assertEquals(0, second.jarsRescannes, "le second démarrage sert le cache sans re-scan")
        assertEquals(premier.typesInPkg("demo").sorted(), second.typesInPkg("demo").sorted())
        premier.close()
        second.close()
    }

    @Test
    fun `un jar change est re-scanne par empreinte`() {
        val racine = Files.createTempDirectory("index-invalide")
        val jar = jarDeFixture(racine, "demo.jar", "demo.Premier")

        val premier = IndexJarPersistant(racine.resolve("cache"), listOf(jar))
        assertEquals(listOf("demo.Premier"), premier.typesInPkg("demo"))

        // Le jar CHANGE (contenu différent → empreinte différente) : le
        // démarrage suivant le re-scanne, les nouveaux FQCN sont visibles.
        val jarChange = jarDeFixture(racine, "demo.jar", "demo.Premier", "demo.Second")
        val second = IndexJarPersistant(racine.resolve("cache"), listOf(jarChange))
        assertEquals(1, second.jarsRescannes, "l'empreinte a changé : re-scan")
        assertEquals(
            listOf("demo.Premier", "demo.Second"),
            second.typesInPkg("demo").sorted(),
        )
        premier.close()
        second.close()
    }

    @Test
    fun `un cache corrompu est ignore honnetement`() {
        val racine = Files.createTempDirectory("index-corrompu")
        val jar = jarDeFixture(racine, "demo.jar", "demo.Exemple")
        val cache = racine.resolve("cache")
        Files.createDirectories(cache)
        // Un fichier de cache dont l'en-tête ne correspond à aucune version.
        Files.writeString(cache.resolve("index-java-v1.tsv"), "n'importe quoi\npas un index\n")

        val index = IndexJarPersistant(cache, listOf(jar))
        // Corrompu → re-scan complet (1), et le cache est RÉÉCRIT proprement.
        assertEquals(1, index.jarsRescannes)
        assertEquals(listOf("demo.Exemple"), index.typesInPkg("demo"))
        val relu = IndexJarPersistant(cache, listOf(jar))
        assertEquals(0, relu.jarsRescannes, "le cache réécrit sert le démarrage suivant")
        index.close()
        relu.close()
    }

    @Test
    fun `le port IndexNames repond noms paquets et jar porteur`() {
        val racine = Files.createTempDirectory("index-port")
        val jar = jarDeFixture(
            racine, "demo.jar",
            "demo.Exemple", "demo.Interne\$Imbriquee", "demo.sous.Autre", "autre.Chose",
        )
        val index = IndexJarPersistant(racine.resolve("cache"), listOf(jar))

        assertTrue(index.isPret())
        var observe = false
        index.addObserverPret { observe = true }
        assertTrue(observe, "un index prêt exécute l'observateur immédiatement")

        assertEquals(jar.toAbsolutePath().normalize().toString(), index.jarOf("demo.Exemple"))
        assertEquals(listOf("demo.Exemple"), index.fqnsForSimpleName("Exemple"))
        // Le nom simple d'une imbriquée est après le `$` (contrat BRUT du port :
        // le FQCN rendu garde son `$`, le filtre appartient au moteur).
        assertEquals(listOf("demo.Interne\$Imbriquee"), index.fqnsForSimpleName("Imbriquee"))
        assertTrue("Chose" in index.namesPerPrefix("Ch", 10))
        assertTrue(index.isPkg("demo"))
        assertTrue(index.isPkg("demo.sous"))
        assertEquals(listOf("sous"), index.subPkgsDirects("demo"))
        assertEquals(listOf("demo.Exemple", "demo.Interne\$Imbriquee"), index.typesInPkg("demo").sorted())
        index.close()
    }

    @Test
    fun `les membres statiques se lisent dans le vrai binaire ecj-art`() {
        // Le jar ecj-art DU CLASSPATH de test (mavenLocal/Gradle cache en
        // local, JitPack en CI) : org.eclipse.jdt.internal.compiler.
        // ClassFileConstants porte de VRAIS champs statiques publics.
        val jar = Path.of(
            org.eclipse.jdt.internal.compiler.env.INameEnvironment::class.java
                .protectionDomain.codeSource.location.toURI()
        )
        assertTrue(Files.isRegularFile(jar), "le jar ecj-art doit être sur le classpath ($jar)")
        val racine = Files.createTempDirectory("index-membres")
        val index = IndexJarPersistant(racine.resolve("cache"), listOf(jar))

        val membres = index.membersStatic("org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants")
        assertTrue(
            membres.isNotEmpty(),
            "ClassFileConstants expose ses constantes statiques (trouvés : ${membres.take(5)})"
        )
        assertTrue(
            "AccPublic" in membres || "MajorVersion" in membres,
            "des constantes ECJ connues sont présentes : ${membres.take(8)}"
        )
        // Un type inconnu de l'index : liste vide (réponse exacte, pas un faux).
        assertEquals(emptyList(), index.membersStatic("n.existe.Pas"))
        index.close()
    }

    @Test
    fun `l api SymbolIndex de lsp-core repond et dit ses limites`() {
        val racine = Files.createTempDirectory("index-symb")
        val jar = jarDeFixture(racine, "demo.jar", "demo.Exemple", "demo.sous.Autre")
        val index = IndexJarPersistant(racine.resolve("cache"), listOf(jar))

        val parNom = index.byName("Exemple", exact = true)
        assertTrue(parNom is SymbolIndex.QueryResult.Found)
        val trouves = (parNom as SymbolIndex.QueryResult.Found).symbols
        assertEquals(1, trouves.size)
        assertEquals("demo.Exemple", trouves.first().qualifiedName)
        assertEquals("class", trouves.first().kind)
        assertTrue(trouves.first().locationUri!!.startsWith("jar:file://"))

        val parPrefixe = index.byQualifiedPrefix("demo.so")
        assertTrue((parPrefixe as SymbolIndex.QueryResult.Found).symbols.any { it.qualifiedName == "demo.sous.Autre" })

        // Les SOURCES ne sont pas couvertes : l'index le DIT (jamais un faux vide).
        val dansDocument = index.inDocument("file:///x/Main.java")
        assertTrue(dansDocument is SymbolIndex.QueryResult.Unavailable, "la dégradation est annoncée")

        // Invalidation : le retrait est honnête (le FQCN disparaît).
        index.invalidateJar(jar)
        val apres = index.byName("Exemple", exact = true)
        assertTrue((apres as SymbolIndex.QueryResult.Found).symbols.isEmpty())
        index.close()
    }
}
