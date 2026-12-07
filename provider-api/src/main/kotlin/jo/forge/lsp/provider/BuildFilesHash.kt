package jo.forge.lsp.provider

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/**
 * L'empreinte des fichiers de build (§5.3 : « modèle périmé ») —
 * l'ALGORITHME est un contrat : le script Gradle (L7, en Groovy, SANS
 * accès à cette bibliothèque) et Forge (I-B) l'implémentent aussi.
 *
 * Algorithme (documenté dans docs/workspace-model.md) :
 * pour chaque fichier trié par chemin RELATIF à la racine :
 *   ligne « <chemin relatif POSIX> » puis ligne « sha256:<hex du contenu> » ;
 * l'empreinte globale = « sha256:<sha256 hex de la concaténation UTF-8> ».
 */
public object BuildFilesHash {

    /** Calcule l'empreinte des fichiers de build (seuls ceux qui existent). */
    public fun sha256(root: Path, files: List<Path>): String? {
        val existing = files
            .map { it.toAbsolutePath() }
            .filter { Files.isRegularFile(it) }
            .distinct()
            .sortedBy { root.toAbsolutePath().relativize(it).toString() }
        if (existing.isEmpty()) return null
        val builder = StringBuilder()
        for (file in existing) {
            val relative = root.toAbsolutePath().relativize(file).toString().replace('\\', '/')
            builder.append(relative).append('\n')
            builder.append(contentHash(file)).append('\n')
        }
        return "sha256:" + hexOf(builder.toString().toByteArray(Charsets.UTF_8))
    }

    /** L'empreinte d'un contenu de fichier (« sha256:<hex> »). */
    public fun contentHash(file: Path): String {
        val content = Files.readAllBytes(file)
        return "sha256:" + hexOf(content)
    }

    private fun hexOf(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
