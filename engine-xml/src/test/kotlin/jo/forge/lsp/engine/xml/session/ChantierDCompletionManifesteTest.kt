package jo.forge.lsp.engine.xml.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier D du plan de parité XML — la complétion du MANIFESTE : le
 * catalogue CURÉ par table (balises + enfants admissibles, attributs
 * par balise, valeurs fermées connues). Le manifest n'était JAMAIS
 * complété.
 */
class ChantierDCompletionManifesteTest {
    private fun session() = SessionLanguageXmlImpl(jo.forge.lsp.engine.xml.parse.ParseurXml())

    private val uri = "file:///p/app/src/main/AndroidManifest.xml"

    private fun completer(source: String): List<String> =
        session().let { session ->
            session.openDocument(uri, source)
            session.completion(uri, source.length).map { it.label }
        }

    // ── Les balises : enfants ADMISSIBLES du parent ────────────────

    @Test
    fun `activ sous application — propose activity`() {
        val labels = completer("<manifest><application><activ")
        assertEquals(listOf("activity", "activity-alias"), labels)
    }

    @Test
    fun `les enfants de application — la table curee`() {
        val labels = completer("<manifest><application><")
        // L'ENSEMBLE fait foi (le tri par pertinence du client suit sa
        // clé sortText — longueur puis libellé — pas l'ordre de table).
        assertEquals(
            setOf(
                "activity", "activity-alias", "meta-data", "provider",
                "receiver", "service", "uses-library",
            ),
            labels.toSet(),
        )
    }

    @Test
    fun `le NÉGATIF — une balise enfant interdite n est JAMAIS proposée`() {
        // Sous <application> : jamais uses-permission (elle vit sous
        // <manifest>) ; sous <intent-filter> : jamais <activity>.
        assertTrue(completer("<manifest><application><uses-p").isEmpty())
        assertTrue(completer("<manifest><application><activity><intent-filter><activ").isEmpty())
        // ...mais la table de intent-filter propose bien ses enfants.
        assertEquals(
            listOf("action"),
            completer("<manifest><application><activity><intent-filter><act"),
        )
    }

    @Test
    fun `en racine de document — manifest seul`() {
        assertEquals(listOf("manifest"), completer("<man"))
        assertEquals(listOf("manifest"), completer("<"))
    }

    @Test
    fun `balise inconnue du catalogue — silence`() {
        assertTrue(completer("<manifest><inconnu><").isEmpty())
    }

    // ── Les attributs : la table de la balise ─────────────────────

    @Test
    fun `andro sur activity — propose name et exported`() {
        val labels = completer("<manifest><application><activity andro")
        assertTrue(labels.contains("android:name"))
        assertTrue(labels.contains("android:exported"))
        assertTrue(labels.contains("android:launchMode"))
        // La frappe au préfixe : android:ex| → exported seul.
        assertEquals(
            listOf("android:exported"),
            completer("<manifest><application><activity android:ex"),
        )
    }

    @Test
    fun `attributs de uses-permission et screen`() {
        assertTrue(completer("<manifest><uses-permission android:ma").contains("android:maxSdkVersion"))
        assertEquals(
            listOf("android:screenDensity", "android:screenSize"),
            completer("<manifest><compatible-screens><screen android:screen").sorted(),
        )
    }

    @Test
    fun `xmlns en frappe — la liste genérique reste servie`() {
        val labels = completer("<manifest xmlns:")
        assertTrue(labels.any { it.startsWith("xmlns:") })
    }

    // ── Les valeurs fermées — la même épreuve que le chantier B ───

    @Test
    fun `valeur fermee de exported — true et false`() {
        val labels = completer("<manifest><application><activity android:exported=\"")
        assertEquals(listOf("true", "false"), labels)
    }

    @Test
    fun `valeur fermée de launchMode et de frappe partielle`() {
        val labels = completer("<manifest><application><activity android:launchMode=\"single")
        assertTrue(labels.contains("singleTop"))
        assertTrue(labels.contains("singleTask"))
        assertTrue(labels.none { it.startsWith("standard") })
    }

    @Test
    fun `valeur libre — silence (aucune valeur devinée)`() {
        assertTrue(completer("<manifest><application><activity android:name=\"").isEmpty())
    }
}
