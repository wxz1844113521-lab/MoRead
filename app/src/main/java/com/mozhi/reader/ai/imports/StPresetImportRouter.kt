package com.mozhi.reader.ai.imports

import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetTemplateEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class StPresetImportKind {
    /** ST multi-image template preset: preserves role-tagged entries, <images> protocol and template macros. */
    MULTI_IMAGE_TEMPLATE,
    /** Lightweight single-instruction director preset (ordinary SillyTavern chat completion preset). */
    LIGHTWEIGHT_DIRECTOR
}

sealed class StPresetImportResult {
    abstract val kind: StPresetImportKind

    data class MultiImageTemplate(val document: StPresetDocument) : StPresetImportResult() {
        override val kind: StPresetImportKind get() = StPresetImportKind.MULTI_IMAGE_TEMPLATE
    }

    data class LightweightDirector(val preview: StPresetImportPreview) : StPresetImportResult() {
        override val kind: StPresetImportKind get() = StPresetImportKind.LIGHTWEIGHT_DIRECTOR
    }
}

/**
 * Single import entry for SillyTavern presets: detects whether the JSON is an ST multi-image
 * template preset or a lightweight single-instruction director preset, then parses it through
 * the matching importer.
 */
object StPresetImportRouter {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val templateFeatureRegex = Regex(
        """<images\b|</images>|\{@(?:setvar|getvar|if)\b|""" +
            """\{\{\s*(?:世界书触发|正文|上下文|用户需求|角色启用列表|通用角色启用列表|通用角色列表|通用服装启用列表|""" +
            """worldInfoBefore|worldInfoAfter|world_info_before|world_info_after)\s*\}\}""",
        RegexOption.IGNORE_CASE
    )

    fun classify(source: String): StPresetImportKind {
        require(source.isNotBlank()) { "预设文件为空" }
        val root = runCatching { json.parseToJsonElement(source) }
            .getOrElse { throw IllegalArgumentException("预设 JSON 格式无效", it) } as? JsonObject
            ?: throw IllegalArgumentException("预设 JSON 根节点必须是对象")
        val presetObject = locatePresetObject(root)
        val entries = extractEntries(presetObject)
        if (entries != null) {
            val roleEntries = entries.filter { it.string("role").isNotBlank() }
            if (roleEntries.size >= 2 && roleEntries.any { templateFeatureRegex.containsMatchIn(it.string("content")) }) {
                return StPresetImportKind.MULTI_IMAGE_TEMPLATE
            }
            return StPresetImportKind.LIGHTWEIGHT_DIRECTOR
        }
        val history = presetObject["history"] as? JsonArray ?: return StPresetImportKind.LIGHTWEIGHT_DIRECTOR
        val turns = history.mapNotNull { it as? JsonObject }.flatMap { turn ->
            listOf(turn.string("user"), turn.string("assistant")).filter(String::isNotBlank)
        }
        if (turns.size >= 2 && turns.any { templateFeatureRegex.containsMatchIn(it) }) {
            return StPresetImportKind.MULTI_IMAGE_TEMPLATE
        }
        return StPresetImportKind.LIGHTWEIGHT_DIRECTOR
    }

    fun parse(
        source: String,
        fallbackName: String = "导入的酒馆预设"
    ): StPresetImportResult = when (classify(source)) {
        StPresetImportKind.MULTI_IMAGE_TEMPLATE -> StPresetImportResult.MultiImageTemplate(
            StPresetTemplateEngine.parsePreset(
                source,
                multiImageFallbackName(source, fallbackName)
            )
        )
        StPresetImportKind.LIGHTWEIGHT_DIRECTOR -> StPresetImportResult.LightweightDirector(
            StPresetImporter.parse(source, fallbackName)
        )
    }

    private fun multiImageFallbackName(source: String, fallbackName: String): String =
        runCatching {
            val root = json.parseToJsonElement(source) as? JsonObject ?: return@runCatching ""
            locatePresetObject(root).string("name").trim()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallbackName

    private fun locatePresetObject(root: JsonObject): JsonObject {
        fun hasPresetShape(obj: JsonObject): Boolean =
            obj["entries"] != null || obj["prompts"] != null || obj["history"] is JsonArray
        if (hasPresetShape(root)) return root
        root.values.firstOrNull { value ->
            value is JsonObject && hasPresetShape(value)
        }?.let { return it as JsonObject }
        return root.values.firstOrNull { it is JsonObject } as? JsonObject
            ?: throw IllegalArgumentException("未找到预设对象")
    }

    private fun extractEntries(presetObject: JsonObject): List<JsonObject>? {
        val element = presetObject["entries"] ?: return null
        return when (element) {
            is JsonArray -> element.mapNotNull { it as? JsonObject }
            is JsonObject -> element.values.mapNotNull { it as? JsonObject }
            else -> emptyList()
        }
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
}