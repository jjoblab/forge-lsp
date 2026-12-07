package jo.forge.lsp.provider.file

import java.nio.file.Files
import java.nio.file.Path
import jo.forge.lsp.model.ModelIo
import jo.forge.lsp.provider.BuildFilesHash
import jo.forge.lsp.provider.DiscoveredModel
import jo.forge.lsp.provider.FileWatching
import jo.forge.lsp.provider.ModelProvider
import jo.forge.lsp.provider.ProviderResult

/**
 * Le fournisseur « fichier de modèle » (§6.3) : lit `.forge/workspace.json`
 * — écrit par Forge (partie I-B), par le script Gradle (L7) ou par tout
 * autre outil — avec la validation complète de workspace-model, la
 * surveillance du fichier et la fraîcheur par empreinte des fichiers de
 * build.
 */
public class FileModelProvider : ModelProvider {

    public companion object {
        /** Le chemin du modèle sous la racine ( Forge puis script Gradle). */
        public const val MODEL_PATH: String = ".forge/workspace.json"

        /** La priorité la plus haute : le modèle OUTIL fait foi avant tout. */
        public const val PRIORITY: Int = 100

        /** Les fichiers de build conventionnels, s'ils existent (fraîcheur). */
        public val BUILD_FILES: List<String> = listOf(
            "settings.gradle.kts", "settings.gradle",
            "build.gradle.kts", "build.gradle",
            "gradle.properties",
            "gradle/libs.versions.toml",
        )
    }

    override val id: String = "file"

    override val priority: Int = PRIORITY

    override fun discover(root: Path): DiscoveredModel? {
        val file = root.toAbsolutePath().resolve(MODEL_PATH)
        return if (Files.isRegularFile(file)) DiscoveredModel(id, root.toAbsolutePath(), file) else null
    }

    override fun load(discovered: DiscoveredModel): ProviderResult {
        val file = discovered.file
            ?: return ProviderResult(
                jo.forge.lsp.model.ModelLoadResult(
                    null,
                    listOf(
                        jo.forge.lsp.model.ValidationProblem(
                            jo.forge.lsp.model.Severity.ERROR,
                            "/",
                            "modèle sans fichier",
                        )
                    ),
                ),
                discovered.description,
                degraded = true,
            )
        val result = ModelIo.read(file)
        return ProviderResult.of(result, MODEL_PATH)
    }

    override fun watch(discovered: DiscoveredModel, onChange: () -> Unit): AutoCloseable {
        val file = discovered.file ?: return AutoCloseable { }
        return FileWatching.watch(file) { onChange() }
    }

    override fun buildFiles(root: Path): List<Path> =
        BUILD_FILES.map { root.toAbsolutePath().resolve(it) }

    /**
     * L'état de fraîcheur du modèle chargé : l'empreinte des fichiers de
     * build recalculée contre celle du modèle (§5.3 — « modèle périmé »
     * annoncé, jamais fatal).
     */
    public fun freshness(root: Path, expectedHash: String?): Boolean? {
        if (expectedHash == null) return null
        val computed = BuildFilesHash.sha256(root, buildFiles(root)) ?: return null
        return computed == expectedHash
    }
}
