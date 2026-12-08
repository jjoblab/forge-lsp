package jo.forge.lsp.model

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Lecture/écriture du modèle sur disque : UTF-8 strict (BOM toléré en
 * lecture), écriture **atomique** (fichier temporaire puis déplacement) —
 * un serveur qui relit le fichier au milieu d'une écriture ne voit jamais
 * un modèle à moitié écrit.
 */
public object ModelIo {

    /** Lit et valide un fichier de modèle (UTF-8, BOM éventuel dépouillé). */
    public fun read(file: Path): ModelLoadResult =
        readBytes(runCatching { Files.readAllBytes(file) }.getOrElse {
            return ModelLoadResult(
                null,
                listOf(ValidationProblem(Severity.ERROR, "/", "lecture impossible de ${file.fileName} : ${it.javaClass.simpleName}"))
            )
        })

    /** Lit et valide des octets UTF-8. */
    public fun readBytes(bytes: ByteArray): ModelLoadResult =
        ModelReader.read(decodeUtf8(bytes))

    /** Écrit le modèle en JSON canonique, atomiquement (temp + rename). */
    public fun write(file: Path, model: WorkspaceModel) {
        val parent = file.toAbsolutePath().parent
        if (parent != null) Files.createDirectories(parent)
        val temp = Files.createTempFile(parent, ".workspace-", ".json.tmp")
        Files.write(
            temp,
            ModelWriter.write(model).toByteArray(StandardCharsets.UTF_8),
            StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
        )
        try {
            Files.move(temp, file.toAbsolutePath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temp, file.toAbsolutePath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun decodeUtf8(bytes: ByteArray): String {
        var start = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            start = 3 // BOM UTF-8 dépouillé
        }
        return String(bytes, start, bytes.size - start, StandardCharsets.UTF_8)
    }
}
