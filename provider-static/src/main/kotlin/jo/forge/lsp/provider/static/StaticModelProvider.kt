package jo.forge.lsp.provider.static

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import jo.forge.lsp.model.ModelLoadResult
import jo.forge.lsp.model.ModelReader
import jo.forge.lsp.model.Severity
import jo.forge.lsp.model.ValidationProblem
import jo.forge.lsp.provider.DiscoveredModel
import jo.forge.lsp.provider.FileWatching
import jo.forge.lsp.provider.ModelProvider
import jo.forge.lsp.provider.ProviderResult

/**
 * Le fournisseur « fichier écrit à la main » (§6.1) : lit `.forge-lsp.json`
 * sous la racine — le MÊME format workspace-model, avec des assouplissements
 * documentés pour l'écriture à la main :
 *
 * - `schemaVersion` facultatif (défaut : 1.0.0) ;
 * - `kind` de module facultatif (défaut : java-library).
 *
 * Chaque assouplissement appliqué est signalé en NOTE — jamais silencieux.
 * Les conventions (mode sans modèle) vivent dans [Conventions].
 */
public class StaticModelProvider : ModelProvider {

    public companion object {
        /** Le nom du fichier reconnu à la racine de l'espace de travail. */
        public const val FILE_NAME: String = ".forge-lsp.json"

        /** La priorité : sous le fichier Forge, au-dessus des conventions. */
        public const val PRIORITY: Int = 50
    }

    override val id: String = "static"

    override val priority: Int = PRIORITY

    override fun discover(root: Path): DiscoveredModel? {
        val file = root.toAbsolutePath().resolve(FILE_NAME)
        return if (Files.isRegularFile(file)) DiscoveredModel(id, root.toAbsolutePath(), file) else null
    }

    override fun load(discovered: DiscoveredModel): ProviderResult {
        val file = discovered.file
            ?: return ProviderResult(
                ModelLoadResult(
                    null,
                    listOf(ValidationProblem(Severity.ERROR, "/", "modèle sans fichier")),
                ),
                discovered.description,
                degraded = true,
            )
        // Les assouplissements s'appliquent AVANT la validation : le lecteur
        // exige schemaVersion et kind — le fichier à la main a le droit de
        // les omettre, et chaque omission est signalée en note.
        val (normalized, notes) = applyRelaxations(Files.readString(file))
        val read = ModelReader.read(normalized)
        val complete = ModelLoadResult(read.model, read.problems + notes)
        if (complete.model == null) {
            // Le fichier existe mais est refusé : dégradation annoncée, les
            // conventions reprennent (jamais un échec muet).
            val conventions = Conventions.detect(discovered.root)
            if (conventions != null) {
                return ProviderResult(
                    ModelLoadResult(
                        conventions.model,
                        conventions.problems + complete.errors,
                    ),
                    "${discovered.description} (invalide, conventions appliquées)",
                    degraded = true,
                )
            }
            return ProviderResult(complete, discovered.description, degraded = true)
        }
        return ProviderResult.of(complete, discovered.description)
    }

    /** Insère les valeurs par défaut des assouplissements ; rend le texte normalisé et les notes. */
    internal fun applyRelaxations(text: String): Pair<String, List<ValidationProblem>> {
        val notes = mutableListOf<ValidationProblem>()
        val parsed = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return Pair(text, emptyList()) // JSON cassé : le lecteur signalera proprement
        val mutated = parsed.toMutableMap()
        if ("schemaVersion" !in parsed.keys) {
            mutated["schemaVersion"] = JsonPrimitive("1.0.0")
            notes.add(ValidationProblem(Severity.NOTE, "/schemaVersion", "schemaVersion absente : 1.0.0 appliqué (fichier à la main)"))
        }
        val modules = parsed["modules"]
        if (modules is kotlinx.serialization.json.JsonArray) {
            val mutatedModules = modules.mapIndexed { index, element ->
                if (element is JsonObject && "kind" !in element.keys) {
                    notes.add(
                        ValidationProblem(
                            Severity.NOTE,
                            "/modules/$index/kind",
                            "kind absent : java-library appliqué (fichier à la main)",
                        )
                    )
                    JsonObject(element.toMutableMap().apply { put("kind", JsonPrimitive("java-library")) })
                } else {
                    element
                }
            }
            mutated["modules"] = kotlinx.serialization.json.JsonArray(mutatedModules)
        }
        return Pair(Json.encodeToString(JsonObject.serializer(), JsonObject(mutated)), notes)
    }

    override fun watch(discovered: DiscoveredModel, onChange: () -> Unit): AutoCloseable {
        val file = discovered.file ?: return AutoCloseable { }
        return FileWatching.watch(file) { onChange() }
    }

    /** Le fichier à la main est SA propre référence de fraîcheur. */
    override fun buildFiles(root: Path): List<Path> =
        listOf(root.toAbsolutePath().resolve(FILE_NAME))
}
