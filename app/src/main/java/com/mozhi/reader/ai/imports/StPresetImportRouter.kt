package com.mozhi.reader.ai.imports

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.ai.stpreset.StPresetTemplateEngine
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

enum class StPresetImportKind {
    /** ST multi-image template preset: preserves role-tagged entries, <images> protocol and template macros. */
    MULTI_IMAGE_TEMPLATE,
    /** Lightweight single-instruction director preset (ordinary SillyTavern chat completion preset). */
    LIGHTWEIGHT_DIRECTOR
}

enum class StPresetSourceShape { ENTRIES, PROMPTS, HISTORY, UNKNOWN }

/** Pre-import classification snapshot so users can review and override the detected preset kind. */
data class StPresetImportSuggestion(
    val suggestedName: String,
    val suggestedKind: StPresetImportKind,
    val totalCount: Int,
    val enabledCount: Int,
    val sourceShape: StPresetSourceShape
)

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
 * the matching importer (or the user-selected override via [parseAs]).
 */
object StPresetImportRouter {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val macroPattern = Regex("""\{@[^{}]*@\}|\{\{[^{}]*\}\}""")
    private val validRoles = setOf("system", "user", "assistant")
    private val templateFeatureRegex = Regex(
        """<images\b|</images>|\{@(?:setvar|getvar|if)\b|""" +
            """\{\{\s*(?:世界书触发|正文|上下文|用户需求|角色启用列表|通用角色启用列表|通用角色列表|通用服装启用列表|""" +
            """worldInfoBefore|worldInfoAfter|world_info_before|world_info_after)\s*\}\}""",
        RegexOption.IGNORE_CASE
    )

    fun classify(source: String): StPresetImportKind {
        val (presetObject, _) = parsePresetRoot(source)
        return classifyObject(presetObject)
    }

    fun suggestImportPreview(
        source: String,
        fallbackName: String = "导入的酒馆预设"
    ): StPresetImportSuggestion {
        val (presetObject, wrapperKey) = parsePresetRoot(source)
        val kind = classifyObject(presetObject)
        val suggestedName = presetObject.string("name").trim()
            .ifBlank { wrapperKey.orEmpty().trim() }
            .ifBlank { fallbackName }
            .take(80)
        val entries = extractEntries(presetObject)
        if (entries != null) {
            return StPresetImportSuggestion(
                suggestedName = suggestedName,
                suggestedKind = kind,
                totalCount = entries.size,
                enabledCount = entries.count { it.isEntryEnabled() },
                sourceShape = StPresetSourceShape.ENTRIES
            )
        }
        val prompts = (presetObject["prompts"] as? JsonArray)?.mapNotNull { it as? JsonObject }
        if (prompts != null) {
            return StPresetImportSuggestion(
                suggestedName = suggestedName,
                suggestedKind = kind,
                totalCount = prompts.size,
                enabledCount = prompts.count { it.isEntryEnabled() },
                sourceShape = StPresetSourceShape.PROMPTS
            )
        }
        val history = presetObject["history"] as? JsonArray
        if (history != null) {
            val turns = history.mapNotNull { it as? JsonObject }.count {
                it.string("user").isNotBlank() || it.string("assistant").isNotBlank()
            }
            return StPresetImportSuggestion(
                suggestedName = suggestedName,
                suggestedKind = kind,
                totalCount = turns,
                enabledCount = turns,
                sourceShape = StPresetSourceShape.HISTORY
            )
        }
        return StPresetImportSuggestion(
            suggestedName = suggestedName,
            suggestedKind = kind,
            totalCount = 0,
            enabledCount = 0,
            sourceShape = StPresetSourceShape.UNKNOWN
        )
    }

    fun parse(
        source: String,
        fallbackName: String = "导入的酒馆预设"
    ): StPresetImportResult = parseAs(source, classify(source), fallbackName)

    /** Parses [source] strictly as the user-selected [kind], even when auto-classification picked the other type. */
    fun parseAs(
        source: String,
        kind: StPresetImportKind,
        fallbackName: String = "导入的酒馆预设"
    ): StPresetImportResult {
        val normalized = source.removePrefix("\uFEFF")
        return when (kind) {
            StPresetImportKind.MULTI_IMAGE_TEMPLATE -> StPresetImportResult.MultiImageTemplate(
                parseAsMultiImage(normalized, fallbackName)
            )
            StPresetImportKind.LIGHTWEIGHT_DIRECTOR -> StPresetImportResult.LightweightDirector(
                parseAsLightweight(normalized, fallbackName)
            )
        }
    }

    private fun parseAsMultiImage(normalized: String, fallbackName: String): StPresetDocument {
        val (presetObject, wrapperKey) = parsePresetRoot(normalized)
        val resolvedFallback = presetObject.string("name").trim()
            .ifBlank { wrapperKey.orEmpty().trim() }
            .ifBlank { fallbackName }
        if (presetObject["entries"] != null || presetObject["history"] is JsonArray) {
            return StPresetTemplateEngine.parsePreset(normalized, resolvedFallback)
        }
        val prompts = (presetObject["prompts"] as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?: throw IllegalArgumentException("未找到可用的 entries、prompts 或 history 条目")
        require(prompts.isNotEmpty()) { "预设中没有可用的 prompts 条目" }
        val entries = prompts.mapIndexed { index, item ->
            val roleRaw = item.string("role").lowercase(Locale.ROOT)
            val role = if (roleRaw in validRoles) roleRaw else "system"
            StPresetEntry(
                identifier = item.string("identifier").ifBlank { item.string("id") }.ifBlank { "prompt-$index" },
                name = item.string("name"),
                role = role,
                enabled = item.isEntryEnabled(),
                content = item.string("content").ifBlank { item.string("system_prompt") },
                order = index,
                triggerMode = item.string("triggerMode").ifBlank { "always" },
                triggerWords = item.strings("triggerWords"),
                andTriggerWords = item.strings("andTriggerWords")
            )
        }
        val bytes = normalized.toByteArray(Charsets.UTF_8)
        return StPresetDocument(
            id = "st-multi-" + UUID.randomUUID(),
            name = resolvedFallback.take(80),
            entries = entries,
            sourceSha256 = sha256Hex(bytes),
            createdAt = System.currentTimeMillis(),
            mergeSystemUser = presetObject.boolean("mergeSystemUser")
                ?: presetObject.boolean("merge_system_user") ?: false
        )
    }

    private fun parseAsLightweight(normalized: String, fallbackName: String): StPresetImportPreview {
        val (presetObject, wrapperKey) = parsePresetRoot(normalized)
        val resolvedFallback = presetObject.string("name").trim()
            .ifBlank { wrapperKey.orEmpty().trim() }
            .ifBlank { fallbackName }
        val hasArrayPromptsOrEntries = presetObject["prompts"] is JsonArray || presetObject["entries"] is JsonArray
        if (hasArrayPromptsOrEntries) {
            return StPresetImporter.parse(normalized, resolvedFallback)
        }
        val doc = StPresetTemplateEngine.parsePreset(normalized, resolvedFallback)
        val warnings = linkedSetOf<String>()
        if (doc.entries.any { !it.enabled }) warnings += "已忽略来源中关闭的预设条目"
        val selected = doc.entries.filter { it.enabled && it.content.isNotBlank() }
        val rawPrompt = selected.joinToString("\n\n") { entry ->
            val text = entry.content.trim()
            if (entry.role.equals("system", true)) text else "[${entry.role.lowercase(Locale.ROOT)} instruction]\n$text"
        }
        require(rawPrompt.isNotBlank()) { "预设中没有可导入的启用文本条目" }
        val hadMacros = macroPattern.containsMatchIn(rawPrompt)
        val cleanedPrompt = macroPattern.replace(rawPrompt, "[不支持的 SillyTavern 宏]").trim()
        if (hadMacros) warnings += "宏已标为不支持；导入后请编辑并替换相关内容，应用不会执行宏"
        val parameters = presetObject["completion_presets"] as? JsonObject ?: presetObject
        val name = presetObject.string("name").trim()
            .ifBlank { doc.name.trim() }
            .ifBlank { fallbackName }
            .take(80)
        return StPresetImportPreview(
            preset = DirectorPreset(
                id = "st-import-" + UUID.randomUUID(),
                name = name,
                targetModelType = DirectorModelType.TAG,
                systemPrompt = cleanedPrompt,
                temperature = parameters.float("temperature")?.takeIf { it in 0f..2f },
                topP = parameters.float("top_p")?.takeIf { it in 0f..1f },
                maxTokens = parameters.int("max_tokens")?.takeIf { it in 1..32_000 },
                builtIn = false
            ),
            warnings = warnings.toList()
        )
    }

    private fun parsePresetRoot(source: String): Pair<JsonObject, String?> {
        val normalized = source.removePrefix("\uFEFF")
        require(normalized.isNotBlank()) { "预设文件为空" }
        val root = runCatching { json.parseToJsonElement(normalized) }
            .getOrElse { throw IllegalArgumentException("预设 JSON 格式无效", it) } as? JsonObject
            ?: throw IllegalArgumentException("预设 JSON 根节点必须是对象")
        return locatePresetObject(root)
    }

    private fun classifyObject(presetObject: JsonObject): StPresetImportKind {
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

    private fun locatePresetObject(root: JsonObject): Pair<JsonObject, String?> {
        fun hasPresetShape(obj: JsonObject): Boolean =
            obj["entries"] != null || obj["prompts"] != null || obj["history"] is JsonArray
        if (hasPresetShape(root)) return root to null
        root.entries.firstOrNull { (_, value) ->
            value is JsonObject && hasPresetShape(value)
        }?.let { (key, value) -> return (value as JsonObject) to key }
        return root.entries.firstOrNull { it.value is JsonObject }
            ?.let { (key, value) -> (value as JsonObject) to key }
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

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun JsonObject.isEntryEnabled(): Boolean =
        boolean("enabled") ?: boolean("disable")?.not() ?: boolean("disabled")?.not() ?: true

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.boolean(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

    private fun JsonObject.float(key: String): Float? =
        (this[key] as? JsonPrimitive)?.doubleOrNull?.toFloat()

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.strings(key: String): List<String> = when (val value = this[key]) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .map(String::trim).filter(String::isNotBlank)
        is JsonPrimitive -> value.contentOrNull.orEmpty().split(',')
            .map(String::trim).filter(String::isNotBlank)
        else -> emptyList()
    }
}