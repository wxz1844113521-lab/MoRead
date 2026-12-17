package com.mozhi.reader.ai.imports

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

data class StPresetImportPreview(val preset: DirectorPreset, val warnings: List<String>)

/** Imports text from ST chat presets as an editable director instruction, never as executable chat semantics. */
object StPresetImporter {
    private val json = Json { ignoreUnknownKeys = true }
    private val macroPattern = Regex("""\{@[^{}]*@\}|\{\{[^{}]*\}\}""")
    private val ignoredMarkers = setOf(
        "chathistory", "chat_history", "worldinfobefore", "worldinfoafter", "world_info_before", "world_info_after",
        "chardescription", "charpersonality", "scenario", "personadescription", "dialogueexamples", "examplemessages", "main",
        "assistantprefill"
    )

    fun parse(source: String, fallbackName: String = "导入的酒馆预设"): StPresetImportPreview {
        require(source.isNotBlank()) { "预设文件为空" }
        require(source.length <= MAX_SOURCE_CHARS) { "预设文件超过 8 MB 上限" }
        val root = runCatching { json.parseToJsonElement(source).jsonObject }
            .getOrElse { throw IllegalArgumentException("预设 JSON 格式无效", it) }
        val presetObject = if (root["prompts"] != null || root["entries"] != null) root else {
            root.values.firstOrNull() as? JsonObject ?: throw IllegalArgumentException("未找到预设对象")
        }
        val sourceItems = (presetObject["prompts"] ?: presetObject["entries"]) as? JsonArray
            ?: throw IllegalArgumentException("未找到 prompts 或 entries 列表")
        val ordering = promptOrder(presetObject["prompt_order"])
        val indexed = sourceItems.mapNotNull { value ->
            val item = value as? JsonObject ?: return@mapNotNull null
            val identifier = item.string("identifier").ifBlank { item.string("id") }
            val enabled = item.boolean("enabled") ?: true
            val role = item.string("role").ifBlank { "system" }
            val marker = item.boolean("marker") == true || markerName(identifier, item.string("name"))
            val content = item.string("content").ifBlank { item.string("system_prompt") }
            val hasConditions = !item.string("triggerMode").ifBlank { "always" }.equals("always", true) ||
                item.strings("triggerWords").isNotEmpty() || item.strings("andTriggerWords").isNotEmpty()
            PromptRow(identifier, item.string("name"), role, enabled, marker, content, hasConditions)
        }
        val byId = indexed.associateBy { it.identifier }
        val ordered = if (ordering.isEmpty()) indexed else ordering.mapNotNull(byId::get)
        val warnings = linkedSetOf<String>()
        if (indexed.any { !it.enabled }) warnings += "已忽略来源中关闭的预设条目"
        if (indexed.any { it.marker }) warnings += "已忽略酒馆运行时占位条目"
        if (indexed.any { it.hasConditions }) warnings += "来源包含条件触发条目；导入后统一作为普通提示文本，不保留条件语义"
        if (ordered.size != indexed.size && ordering.isNotEmpty()) warnings += "部分条目未出现在 prompt_order 中，未导入"
        val selected = ordered.filter { it.enabled && !it.marker && it.content.isNotBlank() }
        val rawPrompt = selected.joinToString("\n\n") { row ->
            val text = row.content.trim()
            if (row.role.equals("system", true)) text else "[" + row.role.lowercase(Locale.ROOT) + " instruction]\n" + text
        }
        if (rawPrompt.isBlank()) throw IllegalArgumentException("预设中没有可导入的启用文本条目")
        if (rawPrompt.length > MAX_PROMPT_CHARS) throw IllegalArgumentException("可导入提示词超过 12,000 字符，请先在来源中精简")
        val hadMacros = macroPattern.containsMatchIn(rawPrompt)
        val cleanedPrompt = macroPattern.replace(rawPrompt, "[不支持的 SillyTavern 宏]").trim()
        if (hadMacros) warnings += "宏已标为不支持；导入后请编辑并替换相关内容，应用不会执行宏"
        val parameters = presetObject["completion_presets"] as? JsonObject ?: presetObject
        val temperature = parameters.float("temperature")?.takeIf { it in 0f..2f }
        val topP = parameters.float("top_p")?.takeIf { it in 0f..1f }
        val maxTokens = parameters.int("max_tokens")?.takeIf { it in 1..32_000 }
        val prefill = indexed.firstOrNull { it.identifier.equals("assistant_prefill", true) }
            ?.content?.let { macroPattern.replace(it, "").trim() }.orEmpty()
        val name = presetObject.string("name").ifBlank { fallbackName }.take(80)
        return StPresetImportPreview(
            DirectorPreset(
                id = "st-import-" + UUID.randomUUID(), name = name,
                targetModelType = DirectorModelType.TAG,
                systemPrompt = cleanedPrompt, prefill = prefill,
                temperature = temperature, topP = topP, maxTokens = maxTokens,
                builtIn = false
            ),
            warnings.toList()
        )
    }

    private fun promptOrder(value: JsonElement?): List<String> {
        val rows = when (value) {
            is JsonArray -> value
            is JsonObject -> value.values.firstOrNull() as? JsonArray
            else -> null
        } ?: return emptyList()
        return rows.mapNotNull { it as? JsonObject }
            .filter { it.boolean("enabled") != false }
            .mapNotNull { it.string("identifier").ifBlank { it.string("id") }.ifBlank { null } }
    }

    private fun markerName(identifier: String, name: String): Boolean {
        val normalized = identifier.replace("_", "").replace("-", "").lowercase(Locale.ROOT)
        return normalized in ignoredMarkers || name.lowercase(Locale.ROOT) in ignoredMarkers || identifier.equals("marker", true)
    }

    private fun JsonObject.string(key: String): String = this[key]?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    private fun JsonObject.boolean(key: String): Boolean? = this[key]?.let { (it as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() }
    private fun JsonObject.float(key: String): Float? = this[key]?.let { (it as? JsonPrimitive)?.doubleOrNull?.toFloat() }
    private fun JsonObject.int(key: String): Int? = this[key]?.let { (it as? JsonPrimitive)?.intOrNull }
    private fun JsonObject.strings(key: String): List<String> = when (val value = this[key]) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter(String::isNotBlank)
        is JsonPrimitive -> value.contentOrNull.orEmpty().split(',').map(String::trim).filter(String::isNotBlank)
        else -> emptyList()
    }

    private data class PromptRow(
        val identifier: String,
        val name: String,
        val role: String,
        val enabled: Boolean,
        val marker: Boolean,
        val content: String,
        val hasConditions: Boolean
    )

    private const val MAX_SOURCE_CHARS = 8 * 1024 * 1024
    private const val MAX_PROMPT_CHARS = 12_000
}
