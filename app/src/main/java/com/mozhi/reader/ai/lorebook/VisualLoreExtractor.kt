package com.mozhi.reader.ai.lorebook

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.core.database.entity.ModelRole
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Text material sent to the extraction model: the selected/chapter text plus a preceding context window. */
data class VisualLoreInput(
    val selection: String,
    val window: String = ""
)

/** One visual lore item returned by the model and ready to be edited before saving. */
data class VisualLoreItem(
    val title: String,
    val keys: List<String>,
    val content: String,
    val isConstant: Boolean = false
)

/** User-facing extraction failure; [message] is always a readable Chinese explanation. */
class VisualLoreExtractionException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Extracts visual-only lorebook entries (appearance, clothing, props, environment) from reader text.
 * Uses the existing IMAGE_PROMPT role so provider fallback (IMAGE_PROMPT -> CHEAP -> CHAT) stays in one place.
 */
class VisualLoreExtractor(private val clients: AiClientFactory) {

    suspend fun extract(input: VisualLoreInput): List<VisualLoreItem> {
        if (input.selection.isBlank()) {
            throw VisualLoreExtractionException("没有可提取的正文，请先选中文字或打开章节")
        }
        val messages = listOf(
            ChatMessage(ChatRole.SYSTEM, SYSTEM_PROMPT),
            ChatMessage(ChatRole.USER, buildUserPrompt(input))
        )
        val raw = try {
            val resolved = clients.forRole(ModelRole.IMAGE_PROMPT)
            resolved.client.chat(messages, resolved.options)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: VisualLoreExtractionException) {
            throw error
        } catch (error: AiClientException) {
            throw VisualLoreExtractionException(
                error.message?.takeIf(String::isNotBlank) ?: "提取设定失败，请检查 AI 服务配置后重试",
                error
            )
        } catch (error: Exception) {
            val detail = error.message?.takeIf(String::isNotBlank)
            throw VisualLoreExtractionException(
                if (detail != null) "提取设定失败：$detail" else "提取设定失败，请检查 AI 服务配置后重试",
                error
            )
        }
        return parseResponse(raw)
    }

    companion object {
        const val MAX_SELECTION_CHARS = 12_000
        const val MAX_WINDOW_CHARS = 1_200
        const val MAX_ENTRIES = 12

        private val json = Json { ignoreUnknownKeys = true }
        private val fencePattern = Regex("```(?:json|JSON)?\\s*([\\s\\S]*?)```")
        private val keySeparators = Regex("[,，、;；\\n]+")

        private val SYSTEM_PROMPT = """
            你是视觉设定提取助手。请从给定的正文中提取适合用于生图导演提示词的人物、场景、道具等视觉设定。
            规则：
            1. 只保留可见的视觉特征：外貌、发型、肤色、服饰、配饰、体态、色彩、材质、道具、环境、光线与氛围。
            2. 不要写入剧情、心理活动、对白、人物关系或后续剧透。
            3. 每个条目给出 title（名称）、keys（名称及常见别名/称呼）、content（纯视觉描写）、isConstant（主角、常驻角色或核心场景建议 true，偶尔出现的道具或场景建议 false）。
            4. 最多输出 $MAX_ENTRIES 条；没有可提取内容时输出 {"entries":[]}。
            5. 只输出一个 JSON 对象，不要 Markdown 代码围栏，不要解释文字。
            输出格式：
            {"entries":[{"title":"名称","keys":["名称","别名"],"content":"纯视觉描写","isConstant":false}]}
        """.trimIndent()

        /** Pure parser so callers and tests can validate raw model output without touching the network. */
        fun parseResponse(raw: String): List<VisualLoreItem> {
            val jsonText = extractJsonText(raw)
            val element = runCatching { json.parseToJsonElement(jsonText) }.getOrElse {
                throw VisualLoreExtractionException("模型返回的内容不是有效 JSON，请重试", it)
            }
            val rows = extractRows(element)
            val items = rows.mapNotNull(::parseItem).distinctBy { it.title to it.content }.take(MAX_ENTRIES)
            if (items.isEmpty()) {
                throw VisualLoreExtractionException("未能从模型返回中解析出设定条目，请重试")
            }
            return items
        }

        private fun buildUserPrompt(input: VisualLoreInput): String {
            val window = input.window.trim().take(MAX_WINDOW_CHARS)
            val selection = input.selection.trim().take(MAX_SELECTION_CHARS)
            return buildString {
                if (window.isNotBlank()) {
                    append("【前文窗口｜仅用于消解代词指代，不要单独提取】\n")
                    append(window)
                    append("\n\n")
                }
                append("【当前正文/选段】\n")
                append(selection)
                append("\n\n请提取其中的视觉设定并输出 JSON。")
            }
        }

        private fun extractJsonText(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) throw VisualLoreExtractionException("模型返回的内容为空，请重试")
            val fenced = fencePattern.find(trimmed)?.groupValues?.getOrNull(1)?.trim()
            val candidate = if (!fenced.isNullOrBlank() && (fenced.contains('{') || fenced.contains('['))) {
                fenced
            } else {
                trimmed.replace("```json", "").replace("```JSON", "").replace("```", "").trim()
            }
            return (extractBalancedJson(candidate) ?: candidate).trim()
        }

        /** Returns the first balanced JSON object/array, skipping prose before/after the payload. */
        private fun extractBalancedJson(text: String): String? {
            val start = text.indexOfFirst { it == '{' || it == '[' }
            if (start < 0) return null
            val open = text[start]
            val close = if (open == '{') '}' else ']'
            var depth = 0
            var inString = false
            var escaped = false
            for (index in start until text.length) {
                val char = text[index]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        char == '\\' -> escaped = true
                        char == '"' -> inString = false
                    }
                    continue
                }
                when (char) {
                    '"' -> inString = true
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) return text.substring(start, index + 1)
                    }
                }
            }
            return null
        }

        private fun extractRows(element: JsonElement): List<JsonElement> = when (element) {
            is JsonArray -> element.toList()
            is JsonObject -> {
                val container = listOf("entries", "items", "lore", "results", "设定")
                    .firstNotNullOfOrNull { key -> element[key]?.takeUnless { it is JsonPrimitive && it.contentOrNull.isNullOrBlank() } }
                when (container) {
                    is JsonArray -> container.toList()
                    is JsonObject -> container.values.toList()
                    null -> if (element.hasAnyKey("title", "name", "content", "visual", "description")) listOf(element) else emptyList()
                    else -> emptyList()
                }
            }
            else -> emptyList()
        }

        private fun JsonObject.hasAnyKey(vararg keys: String): Boolean = keys.any { key ->
            this[key]?.asText()?.isNotBlank() == true
        }

        private fun parseItem(element: JsonElement): VisualLoreItem? {
            val obj = element as? JsonObject ?: return null
            val content = cleanContent(obj.firstText("content", "visual", "description", "appearance", "prompt", "正文"))
            if (content.isBlank()) return null
            val rawKeys = buildList {
                for (name in listOf("keys", "key", "keywords", "triggerKeys", "aliases", "alias", "别名", "触发词")) {
                    addAll(obj[name].toStringList())
                }
            }.map(String::trim).filter(String::isNotBlank).distinct()
            val rawTitle = obj.firstText("title", "name", "名称", "标题").trim()
            val title = rawTitle.ifBlank { rawKeys.firstOrNull().orEmpty() }
            val keys = (listOf(title) + rawKeys).filter(String::isNotBlank).distinct()
            return VisualLoreItem(
                title = title,
                keys = keys,
                content = content,
                isConstant = obj.firstFlag("isConstant", "constant", "常驻")
            )
        }

        private fun JsonObject.firstText(vararg keys: String): String =
            keys.firstNotNullOfOrNull { key -> this[key]?.asText()?.takeIf(String::isNotBlank) }.orEmpty()

        private fun JsonObject.firstFlag(vararg keys: String): Boolean =
            keys.any { key -> this[key].toBooleanFlag() }

        private fun JsonElement?.asText(): String {
            val element = this ?: return ""
            return when (element) {
                is JsonPrimitive -> element.contentOrNull.orEmpty()
                is JsonArray -> element.mapNotNull { it.asText().takeIf(String::isNotBlank) }.joinToString("；")
                else -> ""
            }
        }

        private fun JsonElement?.toStringList(): List<String> {
            val element = this ?: return emptyList()
            return when (element) {
                is JsonArray -> element.flatMap { it.toStringList() }
                is JsonPrimitive -> element.contentOrNull.orEmpty()
                    .split(keySeparators).map(String::trim).filter(String::isNotBlank)
                else -> emptyList()
            }
        }

        private fun JsonElement?.toBooleanFlag(): Boolean {
            val primitive = this as? JsonPrimitive ?: return false
            primitive.booleanOrNull?.let { return it }
            return when (primitive.contentOrNull?.trim()?.lowercase()) {
                "true", "1", "yes", "是" -> true
                else -> false
            }
        }

        private fun cleanContent(value: String): String = value
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .joinToString("\n") { it.trim() }
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}