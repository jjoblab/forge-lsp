package jo.forge.lsp.engine.xml.resources

import jo.forge.lsp.engine.xml.parse.ParseurXml
import jo.forge.lsp.engine.xml.parse.TextRange
import jo.forge.lsp.engine.xml.resolution.ReferencesXml
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * INDEX DES RÉFÉRENCES des ressources (chantier F2 du plan de parité
 * XML) : la passe dédiée des références AU-DELÀ des documents OUVERTS —
 * les fichiers `res/` XML FERMÉS (`@type/nom`, `?attr/nom`, `@+id/`)
 * et le CODE Java/Kotlin fermé (`R.type.name`). Même loi que
 * [IndexResources] : empreinte mtime par fichier, deltas seuls à la
 * re-définition, purge des disparus — jamais une entrée périmée.
 *
 * Le CODE : le jeton `R.type.name` en FRONTIÈRE DE MOT, sans point
 * DEVANT le `R` (un `android.R.string.x` est un FRAMEWORK, pas une
 * référence projet) — la plage rendue est celle du NOM (le dernier
 * segment).
 */
internal class IndexReferences {
    /** Une référence de DISQUE : uri + plage du nom. */
    internal class ReferenceDisk(
        val uri: String,
        val range: TextRange,
    )

    /** Occurrences connues : type → nom → références (tous fichiers). */
    private val entries =
        ConcurrentHashMap<String, MutableMap<String, MutableList<ReferenceDisk>>>()

    /** Empreinte des fichiers déjà scannés (chemin → mtime). */
    private val fingerprints = ConcurrentHashMap<String, Long>()

    /** Racines courantes (une redéfinition des MÊMES racines = delta). */
    @Volatile
    private var roots: List<File> = emptyList()

    /**
     * L'index est-il CHAUD (au moins une passe passée sur des
     * racines) ?
     */
    @Volatile
    private var hot: Boolean = false

    /**
     * Définit les RACINES SOURCES (même sémantique que
     * [IndexResources.definir]) : deltas seuls — un fichier inchangé
     * n'est jamais re-payé, un disparu part, un changé repart de zéro.
     */
    internal fun definir(newRoots: List<File>) {
        roots = newRoots
        val live = mutableSetOf<String>()
        for (root in newRoots) {
            sonder(root, live)
        }
        purger(live)
        hot = true
    }

    /** L'index est-il chaud ? (garde du service : à froid, silence). */
    internal fun isHot(): Boolean = hot

    /**
     * Les références DISQUE d'une ressource (type + nom) — la liste
     * peut être vide ; JAMAIS d'exception.
     */
    internal fun occurrencesOf(
        type: String,
        name: String,
    ): List<ReferenceDisk> = entries[type]?.get(name)?.toList() ?: emptyList()

    // ── Le scan ──────────────────────────────────────────────────────

    /** Marche récursive d'une racine : XML de res/ + Java/Kotlin. */
    private fun sonder(
        directory: File,
        live: MutableSet<String>,
    ) {
        val files = directory.listFiles() ?: return
        for (file in files.sortedBy { it.name }) {
            if (file.isDirectory) {
                sonder(file, live)
                continue
            }
            val path = file.path
            val mtime = file.lastModified()
            live.add(path)
            if (fingerprints[path] == mtime) continue // inchangé
            // Le fichier a CHANGÉ : ses anciennes références partent
            // avant le re-scan (jamais d'entrée périmée).
            removeFile(path)
            fingerprints[path] = mtime
            when {
                path.endsWith(".xml", ignoreCase = true) -> scannerXml(file)
                path.endsWith(".java", ignoreCase = true) ||
                    path.endsWith(".kt", ignoreCase = true) ||
                    path.endsWith(".kts", ignoreCase = true) ->
                    scannerCode(file)
            }
        }
    }

    /**
     * Un fichier XML : chaque référence d'une VALEUR d'attribut
     * (`@type/nom`, `?attr/nom`, `@+id/`) — la machine de résolution
     * fait foi (la même que le survol).
     */
    private fun scannerXml(file: File) {
        val text =
            try {
                file.readText()
            } catch (t: Throwable) {
                return // illisible : ignoré (X4)
            }
        val document = ParseurXml().analyze(text)
        val uri = "file://" + file.absolutePath
        for (root in document.roots) {
            sonderElement(root, text, uri)
        }
    }

    private fun sonderElement(
        element: jo.forge.lsp.engine.xml.parse.XmlElement,
        text: CharSequence,
        uri: String,
    ) {
        for (attribute in element.attributes) {
            val value = attribute.value ?: continue
            val range = attribute.rangeValue ?: continue
            var cursor = 0
            while (cursor < value.length) {
                val c = value[cursor]
                if (c == '@' || c == '?') {
                    val reference = ReferencesXml.referenceSub(value, cursor, range)
                    if (reference != null) {
                        if (!reference.framework) {
                            record(
                                reference.type,
                                reference.name,
                                ReferenceDisk(uri, reference.rangeName),
                            )
                        }
                        cursor = (reference.rangeName.end - range.start).coerceAtLeast(cursor + 1)
                    } else {
                        cursor += 1
                    }
                } else {
                    cursor += 1
                }
            }
        }
        element.children.forEach { sonderElement(it, text, uri) }
    }

    /** Le jeton de code : `R.type.nom` (frontière de mot, sans point avant R). */
    private val REGEX_R: Regex =
        Regex("(?<![.\\w])R\\s*\\.\\s*([A-Za-z]\\w*)\\s*\\.\\s*([A-Za-z_]\\w*)")

    /**
     * Un fichier de CODE (Java/Kotlin) : chaque `R.type.nom` — la
     * plage rendue est celle du NOM (le dernier segment).
     */
    private fun scannerCode(file: File) {
        val text =
            try {
                file.readText()
            } catch (t: Throwable) {
                return // illisible : ignoré (X4)
            }
        val uri = "file://" + file.absolutePath
        for (match in REGEX_R.findAll(text)) {
            val type = match.groupValues[1]
            val name = match.groupValues[2]
            // La plage du NOM : la fin de la correspondance remonte de
            // la longueur du nom.
            val end = match.range.last + 1
            record(type, name, ReferenceDisk(uri, TextRange(end - name.length, end)))
        }
    }

    /** Enregistre une référence (une carte par type, ordre du scan). */
    private fun record(
        type: String,
        name: String,
        reference: ReferenceDisk,
    ) {
        val perName = entries.computeIfAbsent(type) { LinkedHashMap() }
        synchronized(perName) {
            perName.getOrPut(name) { mutableListOf() }.add(reference)
        }
    }

    /** Retire les références d'un fichier DISPARU ou CHANGÉ. */
    private fun removeFile(path: String) {
        for ((type, perName) in entries) {
            synchronized(perName) {
                val iterator = perName.entries.iterator()
                while (iterator.hasNext()) {
                    val (name, references) = iterator.next()
                    references.removeAll { it.uri == "file://$path" }
                    if (references.isEmpty()) iterator.remove()
                }
                if (perName.isEmpty()) entries.remove(type, perName)
            }
        }
    }

    /** Purge les fichiers DISPARUS de la passe (l'index ne ment jamais). */
    private fun purger(live: Set<String>) {
        val disparus = fingerprints.keys.filter { it !in live }
        for (path in disparus) {
            removeFile(path)
            fingerprints.remove(path)
        }
    }
}
