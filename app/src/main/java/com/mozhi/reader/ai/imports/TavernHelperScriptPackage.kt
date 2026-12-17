package com.mozhi.reader.ai.imports

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 从 TavernHelper 脚本包中只读收集到的静态文本字段。 */
internal data class TavernHelperStaticText(
    val scriptName: String,
    val field: String,
    val text: String
)

/** 内嵌在 TavernHelper 脚本包中的世界书条目及其所属脚本名。 */
internal data class TavernHelperEmbeddedEntry(
    val scriptName: String,
    val item: JsonObject
)

/** TavernHelper 脚本包只读静态提取结果：内嵌世界书条目行 + 静态说明/规则文本。 */
internal data class TavernHelperExtraction(
    val embeddedEntries: List<TavernHelperEmbeddedEntry>,
    val staticTexts: List<TavernHelperStaticText>
)

/**
 * TavernHelper 脚本包的只读结构检查器。
 *
 * 只读取 JSON 字段内容，绝不执行其中的 JS / EJS / `<script>`，也不从 `content` 脚本文本中
 * 反解析任何代码或字符串字面量；只收集：
 * - 内嵌的 entries / worldbook / lorebook 条目块（对象或可解析的 JSON 字符串）；
 * - 明确命名的静态文本字段（info / description / notes / rules / staticRules 等）。
 */
internal object TavernHelperScriptPackage {

    const val EXTRACTED_WARNING =
        "检测到 TavernHelper 脚本包：仅安全提取了静态规则文本，所有脚本与变量自动更新逻辑不会执行"

    const val PURE_SCRIPT_ERROR =
        "检测到 TavernHelper 脚本包：其中仅包含可执行脚本，不包含可直接导入的静态世界书条目或静态规则文本；应用不会执行任何脚本。"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val staticTextKeys = setOf(
        "info", "description", "desc", "notes", "note", "comment", "summary",
        "rules", "staticrules", "static_rules", "visualrules", "visual_rules",
        "loretext", "lore_text", "worldbooktext", "worldbook_text", "prompttext", "prompt_text"
    )

    private val entryContainerKeys = setOf(
        "entries", "worldbook", "worldbookentries", "world_book", "world_book_entries",
        "lorebook", "lorebookentries", "lorebook_entries", "lore"
    )

    private val scriptCodeKeys = setOf("content", "script", "code", "js", "javascript", "source", "ejs")

    private const val MAX_DEPTH = 8
    private const val MAX_VISITED = 5_000
    private const val MAX_EMBEDDED_JSON_CHARS = 4 * 1024 * 1024

    fun looksLikeScriptPackage(root: JsonObject): Boolean {
        val type = root.string("type").trim().lowercase(Locale.ROOT)
        if (type in setOf("script", "tavern_helper", "tavernhelper", "tavern-helper")) return true
        if (root["scripts"] is JsonArray || root["scripts"] is JsonObject) return true
        val hasContent = root["content"] is JsonPrimitive || root["content"] is JsonObject
        val hasMarkers = root["info"] is JsonPrimitive || root["data"] is JsonObject || root["button"] is JsonObject
        return hasContent && hasMarkers
    }

    fun extract(root: JsonObject): TavernHelperExtraction {
        val collector = Collector()
        collector.scanDescriptor(root, "", 0)
        return TavernHelperExtraction(collector.embedded.toList(), collector.texts)
    }

    private class Collector {
        val embedded = LinkedHashSet<TavernHelperEmbeddedEntry>()
        val texts = mutableListOf<TavernHelperStaticText>()
        private val seenTexts = mutableSetOf<String>()
        private var visited = 0

        fun addText(scriptName: String, field: String, value: JsonElement) {
            val raw = when (value) {
                is JsonPrimitive -> value.contentOrNull.orEmpty()
                is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString("\n")
                else -> ""
            }.trim()
            if (raw.isEmpty()) return
            val key = "$scriptName\u0000$field\u0000$raw"
            if (seenTexts.add(key)) texts += TavernHelperStaticText(scriptName, field, raw)
        }

        fun collectEntries(value: JsonElement, ownerName: String, depth: Int): Boolean {
            if (depth > MAX_DEPTH) return false
            return when (value) {
                is JsonPrimitive -> {
                    val raw = value.contentOrNull?.trim().orEmpty()
                    if (!value.isString || raw.length > MAX_EMBEDDED_JSON_CHARS ||
                        !(raw.startsWith("[") || raw.startsWith("{"))
                    ) {
                        false
                    } else {
                        val parsed = runCatching { json.parseToJsonElement(raw) }.getOrNull()
                        if (parsed == null) false else collectEntries(parsed, ownerName, depth + 1)
                    }
                }
                is JsonArray -> {
                    val rows = value.filterIsInstance<JsonObject>().filter { it["content"] is JsonPrimitive }
                    if (rows.isEmpty()) false else {
                        rows.forEach { embedded += TavernHelperEmbeddedEntry(ownerName, it) }
                        true
                    }
                }
                is JsonObject -> {
                    val nestedEntries = value.entries.firstOrNull { it.key.equals("entries", ignoreCase = true) }?.value
                    if (nestedEntries != null && collectEntries(nestedEntries, ownerName, depth + 1)) {
                        true
                    } else if (value["content"] is JsonPrimitive) {
                        embedded += TavernHelperEmbeddedEntry(ownerName, value)
                        true
                    } else {
                        val rows = value.values.filterIsInstance<JsonObject>().filter { it["content"] is JsonPrimitive }
                        if (rows.isEmpty()) false else {
                            rows.forEach { embedded += TavernHelperEmbeddedEntry(ownerName, it) }
                            true
                        }
                    }
                }
            }
        }

        fun scanData(node: JsonElement, scriptName: String, depth: Int) {
            if (depth > MAX_DEPTH || visited >= MAX_VISITED) return
            visited++
            when (node) {
                is JsonObject -> node.forEach { (key, value) ->
                    val lower = key.lowercase(Locale.ROOT)
                    when {
                        lower in staticTextKeys -> addText(scriptName, key, value)
                        lower in entryContainerKeys -> {
                            if (!collectEntries(value, scriptName, depth + 1)) scanData(value, scriptName, depth + 1)
                        }
                        lower in scriptCodeKeys -> Unit
                        value is JsonObject || value is JsonArray -> scanData(value, scriptName, depth + 1)
                    }
                }
                is JsonArray -> node.forEach { if (it is JsonObject || it is JsonArray) scanData(it, scriptName, depth + 1) }
                else -> Unit
            }
        }

        fun scanScripts(value: JsonElement, parentName: String, depth: Int) {
            if (depth > MAX_DEPTH || visited >= MAX_VISITED) return
            when (value) {
                is JsonArray -> value.forEach { item ->
                    if (item is JsonObject) scanDescriptor(item, parentName, depth + 1)
                }
                is JsonObject -> value.values.forEach { item ->
                    if (item is JsonObject) scanDescriptor(item, parentName, depth + 1)
                }
                else -> Unit
            }
        }

        fun scanDescriptor(node: JsonObject, inheritedName: String, depth: Int) {
            if (depth > MAX_DEPTH || visited >= MAX_VISITED) return
            visited++
            val name = node.string("name").trim().ifBlank { inheritedName }
            node.forEach { (key, value) ->
                val lower = key.lowercase(Locale.ROOT)
                if (lower in staticTextKeys) addText(name, key, value)
            }
            node.forEach { (key, value) ->
                val lower = key.lowercase(Locale.ROOT)
                when {
                    lower == "scripts" -> scanScripts(value, name, depth + 1)
                    lower == "data" -> scanData(value, name, depth + 1)
                    lower in entryContainerKeys -> {
                        if (!collectEntries(value, name, depth + 1)) scanData(value, name, depth + 1)
                    }
                }
            }
        }
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
}