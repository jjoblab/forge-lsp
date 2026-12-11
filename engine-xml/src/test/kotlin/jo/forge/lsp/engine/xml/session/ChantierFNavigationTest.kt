package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.api.ClasspathXml
import jo.forge.lsp.engine.xml.api.ClassLocationsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Chantier F du plan de parité XML — la NAVIGATION AU-DELÀ du projet :
 * F1 la DÉFINITION d'une référence de BIBLIOTHÈQUE mène DANS l'AAR
 * (URI composite `jar:file:…!/res/values/values.xml`, plage RÉELLE du
 * nom décompressé) ; F2 les RÉFÉRENCES voient le `res/` fermé et le
 * `R.type.name` du CODE Java/Kotlin fermé (index dédié mtime) ; F3 la
 * valeur de CLASSE (`tools:context`, `app:layoutManager`) mène à la
 * classe par la COUTURE de l'hôte.
 */
class ChantierFNavigationTest {
    @get:Rule
    public val directoryTemp: TemporaryFolder = TemporaryFolder()

    private val session = SessionLanguageXmlImpl(jo.forge.lsp.engine.xml.parse.ParseurXml())
    private val uri = "file:///p/res/layout/main.xml"

    // ── Le banc : un AAR RÉEL en ZIP ───────────────────────────────

    /** Un AAR avec une entrée values + un drawable de dossier. */
    private fun aarFixture(): File {
        val aar = directoryTemp.newFile("bibliotheque.aar")
        ZipOutputStream(aar.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("res/values/values.xml"))
            zip.write(
                ("<resources>" +
                    "<string name=\"libhello\">Bonjour lib</string>" +
                    "</resources>").toByteArray(),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("res/drawable/libicon.xml"))
            zip.write("<vector/>".toByteArray())
            zip.closeEntry()
        }
        return aar
    }

    // ── F1 : la définition mène à l'entrée AAR ────────────────────

    @Test
    fun `la definition mene a l entree values de l AAR`() {
        val root = directoryTemp.newFolder("src")
        root.resolve("res/layout").apply { mkdirs() }
        session.definirClasspath(
            ClasspathXml(null, listOf(root), null, rootsAar = listOf(aarFixture())),
        )
        val source = "<LinearLayout xmlns:android=\"u\"><TextView android:text=\"@string/libhello\"/></LinearLayout>"
        session.openDocument(uri, source)
        val definitions = session.definitions(uri, source.indexOf("libhello") + 2)
        assertEquals(1, definitions.size)
        val location = definitions.single()
        assertTrue(location.uri.endsWith(".aar!/res/values/values.xml"))
        assertTrue(location.uri.startsWith("jar:file://"))
        // La plage RÉELLE : le NOM DE BALISE déclarant (`<string>` —
        // convention de l'index, `child.rangeName`) dans le texte
        // DÉCOMPRESSÉ de l'entrée.
        val contenu = "<resources><string name=\"libhello\">Bonjour lib</string></resources>"
        assertEquals(contenu.indexOf("string"), location.start)
        assertEquals(contenu.indexOf("string") + "string".length, location.end)
        session.close()
    }

    @Test
    fun `ressource de dossier de l AAR — l entree zip entiere`() {
        val root = directoryTemp.newFolder("src2")
        root.resolve("res/layout").apply { mkdirs() }
        session.definirClasspath(
            ClasspathXml(null, listOf(root), null, rootsAar = listOf(aarFixture())),
        )
        val source = "<LinearLayout xmlns:android=\"u\"><ImageView android:src=\"@drawable/libicon\"/></LinearLayout>"
        session.openDocument(uri, source)
        val definitions = session.definitions(uri, source.indexOf("libicon") + 2)
        assertEquals(1, definitions.size)
        assertTrue(definitions.single().uri.endsWith(".aar!/res/drawable/libicon.xml"))
        session.close()
    }

    @Test
    fun `le projet GAGNE sur la bibliotheque et le framework reste muet`() {
        // Le PROJET déclare aussi hello : c'est LUI qui gagne.
        val root = directoryTemp.newFolder("src3")
        root.resolve("res/values").apply { mkdirs() }
            .resolve("strings.xml").writeText(
                "<resources><string name=\"libhello\">Salut projet</string></resources>",
            )
        root.resolve("res/layout").apply { mkdirs() }
        session.definirClasspath(
            ClasspathXml(null, listOf(root), null, rootsAar = listOf(aarFixture())),
        )
        val source = "<LinearLayout xmlns:android=\"u\"><TextView android:text=\"@string/libhello\"/></LinearLayout>"
        session.openDocument(uri, source)
        val definitions = session.definitions(uri, source.indexOf("libhello") + 2)
        assertEquals(1, definitions.size)
        assertTrue(definitions.single().uri.endsWith("strings.xml"))
        // Framework : aucune source locale — liste vide.
        val fw =
            "<LinearLayout xmlns:android=\"u\"><ImageView android:src=\"@android:drawable/icon\"/></LinearLayout>"
        session.modifierDocument(uri, fw)
        val definitionsFw = session.definitions(uri, fw.indexOf("drawable") + 3)
        assertTrue(definitionsFw.none { it.uri.contains("jar:") })
        session.close()
    }

    // ── F2 : les références voient le disque fermé ────────────────

    /** Projet : values déclarant + layout fermé + Java fermé porteur. */
    private fun projectAvecUsages(): File {
        val root = directoryTemp.newFolder("app")
        root.resolve("res/values").apply { mkdirs() }
            .resolve("strings.xml").writeText(
                "<resources><string name=\"hello\">Salut</string></resources>",
            )
        root.resolve("res/layout").apply { mkdirs() }
            .resolve("ferme.xml").writeText(
                "<LinearLayout xmlns:android=\"u\"><TextView android:text=\"@string/hello\"/></LinearLayout>",
            )
        root.resolve("java/com/exemple").apply { mkdirs() }
            .resolve("MainActivity.java").writeText(
                "package com.exemple;\n" +
                    "public class MainActivity {\n" +
                    "    String titre = getResources().getString(R.string.hello);\n" +
                    "}\n",
            )
        return root
    }

    @Test
    fun `les references voient un R string du code Java ferme`() {
        val root = projectAvecUsages()
        session.definirClasspath(ClasspathXml(null, listOf(root), null))
        // Le document OUVERT (un AUTRE layout) référence aussi hello.
        val source = "<LinearLayout xmlns:android=\"u\"><TextView android:hint=\"@string/hello\"/></LinearLayout>"
        session.openDocument(uri, source)
        val references = session.references(uri, source.indexOf("hello") + 2, includeDeclaration = true)
        val uris = references.map { it.uri }
        // La DÉCLARATION (values du projet) + l'OUVERT + le XML FERMÉ +
        // le CODE Java fermé — les quatre mondes.
        assertTrue(uris.any { it.endsWith("strings.xml") })
        assertTrue(uris.any { it == uri })
        assertTrue(uris.any { it.endsWith("ferme.xml") })
        val java = references.singleOrNull { it.uri.endsWith("MainActivity.java") }
        assertTrue("le code Java fermé est vu", java != null)
        // La plage : le NOM « hello » du jeton R.string.hello.
        val text = root.resolve("java/com/exemple/MainActivity.java").readText()
        val rJet = text.indexOf("R.string.hello")
        assertEquals(rJet + "R.string.".length, java!!.start)
        assertEquals(rJet + "R.string.hello".length, java.end)
        session.close()
    }

    @Test
    fun `le document ouvert ne compte pas deux fois`() {
        val root = projectAvecUsages()
        session.definirClasspath(ClasspathXml(null, listOf(root), null))
        // Le document OUVERT est le layout fermé : UNE occurrence à lui.
        val source = "<LinearLayout xmlns:android=\"u\"><TextView android:hint=\"@string/hello\"/></LinearLayout>"
        session.openDocument(uri, source)
        val references = session.references(uri, source.indexOf("hello") + 2, includeDeclaration = true)
        assertEquals(1, references.count { it.uri == uri })
        session.close()
    }

    @Test
    fun `android R string — le framework ne compte pas`() {
        val root = directoryTemp.newFolder("appfw")
        root.resolve("res/values").apply { mkdirs() }
            .resolve("strings.xml").writeText(
                "<resources><string name=\"ok\">Ok</string></resources>",
            )
        root.resolve("java").apply { mkdirs() }
            .resolve("Util.java").writeText(
                "class Util { int x = android.R.string.ok.length(); }\n",
            )
        session.definirClasspath(ClasspathXml(null, listOf(root), null))
        val source = "<LinearLayout xmlns:android=\"u\"><TextView android:hint=\"@string/ok\"/></LinearLayout>"
        session.openDocument(uri, source)
        val references = session.references(uri, source.indexOf("ok", 40) + 2, includeDeclaration = true)
        assertTrue(references.none { it.uri.endsWith("Util.java") })
        session.close()
    }

    // ── F3 : tools:context mène à la classe ────────────────────────

    /** Couture factice : deux classes résolues, le reste inconnu. */
    private class LocationsFactices : ClassLocationsXml {
        override fun locationPerName(fqcn: String): String? =
            when (fqcn) {
                "com.exemple.MainActivity" -> "file:///src/com/exemple/MainActivity.java"
                "com.exemple.LinearLayoutManager" -> "file:///src/com/exemple/LinearLayoutManager.kt"
                else -> null
            }
    }

    @Test
    fun `tools context mene a la classe par la couture`() {
        session.definirClasspath(
            ClasspathXml(null, emptyList(), null, classLocations = LocationsFactices()),
        )
        val source = "<LinearLayout xmlns:android=\"u\" xmlns:tools=\"t\" tools:context=\"com.exemple.MainActivity\"/>"
        session.openDocument(uri, source)
        val definitions = session.definitions(uri, source.indexOf("com.exemple") + 4)
        assertEquals(
            listOf(jo.forge.lsp.engine.xml.api.LocationXml("file:///src/com/exemple/MainActivity.java", 0, 0)),
            definitions,
        )
        session.close()
    }

    @Test
    fun `app layoutManager aussi, onClick (methode) jamais`() {
        session.definirClasspath(
            ClasspathXml(null, emptyList(), null, classLocations = LocationsFactices()),
        )
        val source =
            "<androidx.recyclerview.widget.RecyclerView " +
                "xmlns:app=\"a\" app:layoutManager=\"com.exemple.LinearLayoutManager\" " +
                "android:onClick=\"maMethode\"/>"
        session.openDocument(uri, source)
        assertEquals(
            "file:///src/com/exemple/LinearLayoutManager.kt",
            session.definitions(uri, source.indexOf("LinearLayoutManager") + 3).single().uri,
        )
        // android:onClick porte une MÉTHODE : la couture de classes se
        // tait (liste vide — pas de définition inventée).
        assertTrue(session.definitions(uri, source.indexOf("maMethode") + 2).isEmpty())
        session.close()
    }

    @Test
    fun `sans couture ou classe inconnue — la ressource suit son cours`() {
        session.definirClasspath(ClasspathXml(null, emptyList(), null))
        val source = "<LinearLayout xmlns:tools=\"t\" tools:context=\"com.exemple.MainActivity\"/>"
        session.openDocument(uri, source)
        assertTrue(session.definitions(uri, source.indexOf("com.exemple") + 4).isEmpty())
        session.close()
    }
}
