package jo.forge.lsp.engine.xml.session

import jo.forge.lsp.engine.xml.api.QuickfixXml
import jo.forge.lsp.engine.xml.api.EditXml
import jo.forge.lsp.engine.xml.catalog.CatalogPlateforme
import jo.forge.lsp.engine.xml.parse.DocumentXml
import jo.forge.lsp.engine.xml.parse.XmlAttribute
import jo.forge.lsp.engine.xml.parse.XmlElement

/**
 * QUICK-FIXES du moteur XML (XE4, LSP_XML.md §5 — « insérer xmlns,
 * renommer "did you mean" ») : le moteur rend des ÉDITIONS neutres
 * (décalages + remplacements), l'hôte traduit en CodeAction LSP —
 * miroir de `importsCandidats` Kotlin (le moteur possède la
 * SÉMANTIQUE, l'hôte possède le document).
 */
internal object QuickfixesXml {
    /** URI de l'espace de noms Android (insertion xmlns). */
    private const val URI_ANDROID: String = "http://schemas.android.com/apk/res/android"

    /** Nombre maximum de « did you mean » par balise. */
    private const val CAP_DID_YOU_MEAN: Int = 4

    /**
     * Correctif du diagnostic `xml.taillesManquantes` (chantier G) :
     * INSÉRER les tailles manquantes à `wrap_content`, APRÈS le
     * dernier attribut de l'élément (guillemet fermant compris ; après
     * son nom si l'élément n'en porte AUCUN) — la convention du
     * gonfleur.
     */
    internal fun ajouterTailles(
        text: CharSequence,
        element: XmlElement,
    ): List<QuickfixXml> {
        val manquantes =
            listOfNotNull(
                if (element.attribute("android:layout_width") == null) "android:layout_width" else null,
                if (element.attribute("android:layout_height") == null) "android:layout_height" else null,
            )
        if (manquantes.isEmpty()) return emptyList()
        val insertion =
            manquantes.joinToString("") { name -> " $name=\"wrap_content\"" }
        // Après le DERNIER attribut (fin de sa valeur, guillemet
        // compris) ; sans attribut : juste après le nom de balise.
        val position =
            element.attributes.lastOrNull()?.let { dernier -> finDEntry(text, dernier) }
                ?: element.rangeName.end
        return listOf(
            QuickfixXml(
                title = "Insérer ${manquantes.joinToString(" et ")} à wrap_content",
                edits = listOf(EditXml(position, position, insertion)),
            ),
        )
    }

    /** Longueur maximale du nom d'entrée dérivé du texte (G3). */
    private const val CAP_NOM_ENTREE: Int = 40

    /**
     * Correctif du diagnostic `xml.texteEnDur` (chantier G) : EXTRAIRE
     * le littéral vers `@string/<nom>` — l'édition remplace la valeur
     * dans le document courant, le COLIS [QuickfixXml.data] dit
     * l'entrée `values` que l'HÔTE crée (type, nom, valeur) : le
     * moteur ne fait AUCUNE E/S (miroir du colis de dépendance Kotlin).
     */
    internal fun extraireVersString(
        attribute: XmlAttribute,
    ): List<QuickfixXml> {
        val value = attribute.value ?: return emptyList()
        val range = attribute.rangeValue ?: return emptyList()
        val name = nomOfEntry(value)
        return listOf(
            QuickfixXml(
                title = "Extraire « $value » vers @string/$name",
                edits = listOf(EditXml(range.start, range.end, "@string/$name")),
                data =
                    mapOf(
                        "type" to "string",
                        "name" to name,
                        "value" to value,
                    ),
            ),
        )
    }

    /**
     * Le NOM d'entrée dérivé d'un littéral : minuscule, accents pliés,
     * les runs non alphanumériques en un SEUL tiret bas, borné à
     * [CAP_NOM_ENTREE] ; « texte » en repli (un littéral sans aucune
     * lettre, ou dont le nom COMMENCERAIT par un chiffre — un nom de
     * ressource est un identifiant Java).
     */
    private fun nomOfEntry(value: String): String {
        val plie =
            java.text.Normalizer
                .normalize(value, java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase()
        val nom = plie.replace(Regex("[^a-z0-9]+"), "_").trim('_').take(CAP_NOM_ENTREE).trim('_')
        if (nom.isEmpty() || nom[0] in '0'..'9') return "texte"
        return nom
    }

    /** La FIN d'une paire (guillemet fermant compris, nom nu sinon). */
    private fun finDEntry(
        text: CharSequence,
        attribute: XmlAttribute,
    ): Int {
        val range = attribute.rangeValue ?: return attribute.rangeName.end
        val quote = text.getOrNull(range.end)
        return if (quote == '"' || quote == '\'') range.end + 1 else range.end
    }

    /**
     * Correctif du diagnostic `xml.attributInconnu` (chantier B) :
     * SUPPRIMER l'attribut — le nom, sa valeur ET le blanc qui les
     * précède (l'espace séparateur de la balise ouvrante). Le blanc
     * mangeé s'arrête à la première NON-espace et ne CROISE JAMAIS un
     * saut de ligne (une balise multi-lignes garde son retrait).
     */
    internal fun supprimerAttribut(
        text: CharSequence,
        attribute: XmlAttribute,
    ): List<QuickfixXml> {
        var start = attribute.rangeName.start
        while (start > 0) {
            val before = text[start - 1]
            if (before != ' ' && before != '\t') break
            start -= 1
        }
        return listOf(
            QuickfixXml(
                title = "Supprimer l'attribut « ${attribute.name} »",
                edits = listOf(EditXml(start, finDEntry(text, attribute), "")),
            ),
        )
    }

    /**
     * Correctif du diagnostic `xml.manqueXmlnsAndroid` : insérer
     * `xmlns:android="…"` juste APRÈS le nom de la racine (là où
     * Android Studio l'insère).
     */
    internal fun insertXmlnsAndroid(document: DocumentXml): List<QuickfixXml> {
        val root = document.root ?: return emptyList()
        val insertion = root.rangeName.end
        return listOf(
            QuickfixXml(
                title = "Insérer xmlns:android sur « ${root.name} »",
                edits =
                    listOf(
                        EditXml(
                            start = insertion,
                            end = insertion,
                            text = " xmlns:android=\"$URI_ANDROID\"",
                        ),
                    ),
            ),
        )
    }

    /**
     * Correctifs du diagnostic `xml.tagInconnu` : « did you mean » —
     * les balises du catalogue les PLUS PROCHES (préfixe commun le
     * plus long, puis distance d'édition bornée) ; chaque candidat
     * REMPLACE le nom (ouvrante ET fermante si présente).
     */
    internal fun renommerBalise(
        element: XmlElement,
        catalog: CatalogPlateforme?,
    ): List<QuickfixXml> {
        if (catalog == null) return emptyList()
        val candidates = candidatesProches(element.name, catalog)
        return candidates.map { candidate ->
            val edits =
                mutableListOf(
                    EditXml(
                        start = element.rangeName.start,
                        end = element.rangeName.end,
                        text = candidate,
                    ),
                )
            element.rangeClosing?.let { closing ->
                // Le nom dans la fermante : même longueur, décalée de
                // `</` depuis le début de fermante.
                edits.add(
                    EditXml(
                        start = closing.start + 2,
                        end = closing.start + 2 + element.name.length,
                        text = candidate,
                    ),
                )
            }
            QuickfixXml(
                title = "Remplacer « ${element.name} » par « $candidate »",
                edits = edits,
            )
        }
    }

    /**
     * Candidats les plus proches : PREFIXE commun d'abord (TextV →
     * TextView), puis distance de Levenshtein bornée sur les noms du
     * catalogue.
     *
     * Exemption detekt ciblée (règle 16) : ReturnCount — les branches
     * sont les DEUX stratégies de rapprochement (préfixe exact, puis
     * distance) — chacune court-circuite l'autre.
     */
    @Suppress("ReturnCount")
    private fun candidatesProches(
        name: String,
        catalog: CatalogPlateforme,
    ): List<String> {
        if (name.length < 2) return emptyList()
        val perPrefix =
            catalog.balises.keys
                .filter { it != name && it.startsWith(name) }
                .sorted()
                .take(CAP_DID_YOU_MEAN)
        if (perPrefix.isNotEmpty()) return perPrefix
        // Distance bornée : au plus la moitié du nom tapé.
        val bound = name.length / 2
        return catalog.balises.keys
            .filter { it != name && it.length >= 2 }
            .map { it to distance(name, it, bound) }
            .filter { (_, distance) -> distance <= bound }
            .sortedBy { (nameCandidate, distance) -> distance * DISTANCE_WEIGHT + nameCandidate.length }
            .map { (nameCandidate, _) -> nameCandidate }
            .take(CAP_DID_YOU_MEAN)
    }

    /**
     * Distance de Levenshtein BORNÉE ([borne] max — coupe les
     * candidats absurdes tôt), algorithme à une ligne précédente.
     */
    private fun distance(
        a: String,
        b: String,
        bound: Int,
    ): Int {
        if (kotlin.math.abs(a.length - b.length) > bound) return bound + 1
        val previous = IntArray(b.length + 1) { it }
        val current = IntArray(b.length + 1)
        for (indexA in 1..a.length) {
            current[0] = indexA
            for (indexB in 1..b.length) {
                val substitution =
                    previous[indexB - 1] + if (a[indexA - 1] == b[indexB - 1]) 0 else 1
                current[indexB] =
                    minOf(
                        previous[indexB] + 1,
                        current[indexB - 1] + 1,
                        substitution,
                    )
            }
            System.arraycopy(current, 0, previous, 0, current.size)
        }
        return previous[b.length]
    }

    /** Poids de tri : la distance domine, la longueur départage. */
    private const val DISTANCE_WEIGHT: Int = 10
}
