package com.mozhi.reader.core.media

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

data class LexiconImportEntry(
    val tag: String,
    val label: String = "",
    val category: String = "CUSTOM",
    val weight: Int = 0,
    /** 逗号分隔的别名，插入时只取真实 tag。 */
    val aliases: String = ""
)

data class LexiconImportPreview(
    val entries: List<LexiconImportEntry>,
    val skipped: Int,
    val category: String,
    val truncated: Boolean
) {
    val count: Int get() = entries.size
}

/**
 * 词库导入只做文本解析，不读文件、不写数据库，方便在单测里固定 CSV/TSV/JSON 行为。
 *
 * 兼容 ST-DrawAssistant 的 Danbooru 分片格式：`tag, category, count, aliases, cn, extra`。
 * 第三列热度、第四列别名、第五列中文名都会保留，其余列忽略，不会发送给模型。
 */
object LexiconImport {
    const val MAX_ENTRIES = 120_000
    const val MAX_TAG_CHARS = 160
    const val MAX_LABEL_CHARS = 80

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun categoryFor(fileName: String): String {
        val name = fileName.lowercase(Locale.ROOT)
        return when {
            "artist" in name -> "ARTIST"
            "character" in name || "角色" in name -> "CHARACTER"
            "copyright" in name || "出处" in name -> "COPYRIGHT"
            "meta" in name -> "META"
            "general" in name || "通用" in name -> "GENERAL"
            else -> "CUSTOM"
        }
    }

    fun packName(fileName: String): String {
        val base = fileName.substringBeforeLast('.').trim().ifBlank { "自定义词库" }
        val lower = base.lowercase(Locale.ROOT)
        val suffix = base.takeLastWhile(Char::isDigit)
        val tail = if (suffix.isBlank()) "" else " $suffix"
        return when {
            lower.startsWith("general-meta") || lower.startsWith("general") -> "通用标签$tail"
            lower.startsWith("character") -> "角色名称$tail"
            lower.startsWith("artist") -> "画师名称$tail"
            lower.startsWith("copyright") -> "作品出处$tail"
            else -> base.take(60)
        }
    }

    fun parse(fileName: String, text: String): LexiconImportPreview {
        val fallbackCategory = categoryFor(fileName)
        val trimmed = text.trimStart('\uFEFF', '\u0000', ' ', '\t', '\r', '\n')
        val parsed = when {
            trimmed.startsWith("[") || trimmed.startsWith("{") -> parseJson(trimmed, fallbackCategory)
            else -> parseDelimited(trimmed, fallbackCategory)
        }
        return parsed.copy(entries = parsed.entries.take(MAX_ENTRIES),
            truncated = parsed.entries.size > MAX_ENTRIES)
    }

    private fun parseDelimited(text: String, fallbackCategory: String): LexiconImportPreview {
        val lines = text.lineSequence().toList()
        val sample = lines.firstOrNull { it.isNotBlank() }.orEmpty()
        val delimiter = when {
            '\t' in sample && sample.count { it == '\t' } > sample.count { it == ',' } -> '\t'
            ',' in sample -> ','
            else -> '\u0000'
        }
        val entries = ArrayList<LexiconImportEntry>()
        val seen = HashSet<String>()
        var skipped = 0
        lines.forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val cells = parseDelimitedLine(raw, delimiter)
            if (cells.isEmpty()) {
                skipped += 1
                return@forEachIndexed
            }
            val tag = cells.first().trim()
            if (index == 0 && isHeader(tag)) return@forEachIndexed
            val entry = mapRow(tag, cells, fallbackCategory)
            if (entry == null) {
                skipped += 1
            } else if (!seen.add(entry.tag.lowercase(Locale.ROOT))) {
                skipped += 1
            } else {
                entries += entry
            }
        }
        return LexiconImportPreview(entries, skipped, fallbackCategory, truncated = false)
    }

    private fun mapRow(tagRaw: String, cells: List<String>, fallbackCategory: String): LexiconImportEntry? {
        val tag = normalizeTag(tagRaw) ?: return null
        if (tag.length > MAX_TAG_CHARS) return null
        if (tag.any { it.isISOControl() }) return null
        // 第一列是纯数字时更像是统计表，不当 tag 导入。
        if (tag.all(Char::isDigit)) return null

        // Tagcomplete 六列：tag, category(0/3/4/5), count, aliases, cn, extra
        val tagcomplete = cells.size >= 5 &&
            cells[1].trim().toIntOrNull() in 0..5 &&
            cells[2].trim().toIntOrNull() != null
        if (tagcomplete) {
            val categoryNumber = cells[1].trim().toInt()
            val weight = cells[2].trim().toInt().coerceAtLeast(0)
            val aliases = cells[3].trim()
                .split(',', '，')
                .map(String::trim)
                .filter { it.isNotEmpty() && !it.all(Char::isDigit) }
                .joinToString(",")
                .take(MAX_TAG_CHARS * 2)
            val label = cells[4].trim()
                .split('|', '｜')
                .map(String::trim)
                .firstOrNull { it.isNotEmpty() && it.length <= MAX_LABEL_CHARS }
                .orEmpty()
            return LexiconImportEntry(tag, label, categoryOfDanbooru(categoryNumber) ?: fallbackCategory, weight, aliases)
        }

        var category = fallbackCategory
        var weight = 0
        var label = ""
        var aliases = ""
        for (index in 1 until cells.size) {
            val cell = cells[index].trim()
            if (cell.isEmpty()) continue
            val number = cell.toIntOrNull()
            if (number != null && weight == 0) {
                weight = number.coerceAtLeast(0)
                category = categoryOfDanbooru(number) ?: category
                continue
            }
            if (aliases.isBlank() && index == 3 && cell.any { it.isLetter() }) {
                aliases = cell.split(',', '，')
                    .map(String::trim)
                    .filter { it.isNotEmpty() && !it.all(Char::isDigit) }
                    .joinToString(",")
                    .take(MAX_TAG_CHARS * 2)
                continue
            }
            if (label.isBlank() && hasCjk(cell) && cell.length <= MAX_LABEL_CHARS) label = cell
        }
        return LexiconImportEntry(tag, label, category, weight, aliases)
    }

    private fun parseJson(text: String, fallbackCategory: String): LexiconImportPreview {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull()
            ?: return LexiconImportPreview(emptyList(), 0, fallbackCategory, truncated = false)
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["entries"] as? JsonArray)
                ?: (root["tags"] as? JsonArray)
                ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        val entries = ArrayList<LexiconImportEntry>()
        val seen = HashSet<String>()
        var skipped = 0
        array.forEach { element ->
            val entry = when (element) {
                is JsonPrimitive -> if (element.isString) {
                    normalizeTag(element.contentOrNull.orEmpty())?.let {
                        LexiconImportEntry(it, "", fallbackCategory)
                    }
                } else null
                is JsonObject -> jsonObjectEntry(element, fallbackCategory)
                else -> null
            }
            if (entry == null || entry.tag.length > MAX_TAG_CHARS ||
                !seen.add(entry.tag.lowercase(Locale.ROOT))
            ) {
                skipped += 1
            } else {
                entries += entry
            }
        }
        return LexiconImportPreview(entries, skipped, fallbackCategory, truncated = false)
    }

    private fun jsonObjectEntry(obj: JsonObject, fallbackCategory: String): LexiconImportEntry? {
        val tag = listOf("tag", "name", "keyword", "关键词", "标签")
            .firstNotNullOfOrNull { key -> (obj[key] as? JsonPrimitive)?.contentOrNull }
            ?.let(::normalizeTag)
            ?: return null
        val label = listOf("label", "zh", "cn", "translation", "description", "中文")
            .firstNotNullOfOrNull { key -> (obj[key] as? JsonPrimitive)?.contentOrNull }
            ?.take(MAX_LABEL_CHARS)
            .orEmpty()
        val weight = (obj["weight"] as? JsonPrimitive)?.intOrNull
            ?: (obj["count"] as? JsonPrimitive)?.intOrNull
            ?: 0
        val disabled = (obj["enabled"] as? JsonPrimitive)?.booleanOrNull == false ||
            (obj["disabled"] as? JsonPrimitive)?.booleanOrNull == true
        if (disabled) return null
        val category = (obj["category"] as? JsonPrimitive)?.contentOrNull
            ?.uppercase(Locale.ROOT)
            ?.takeIf { it in CATEGORIES }
            ?: fallbackCategory
        val aliases = listOf("aliases", "alias", "别名", "synonyms")
            .firstNotNullOfOrNull { key -> (obj[key] as? JsonPrimitive)?.contentOrNull }
            ?.take(MAX_TAG_CHARS * 2)
            .orEmpty()
        return LexiconImportEntry(tag, label, category, weight.coerceAtLeast(0), aliases)
    }

    private fun normalizeTag(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        return value
    }

    private fun isHeader(value: String): Boolean =
        value.lowercase(Locale.ROOT) in setOf("tag", "tags", "name", "keyword", "keywords", "标签", "关键词", "名称")

    private fun categoryOfDanbooru(value: Int): String? = when (value) {
        0 -> "GENERAL"
        3 -> "COPYRIGHT"
        4 -> "CHARACTER"
        5 -> "META"
        else -> null
    }

    private fun hasCjk(value: String): Boolean = value.any { ch ->
        ch.code in 0x3400..0x9FFF || ch.code in 0xF900..0xFAFF
    }

    /** 最小 CSV 解析：支持双引号包裹、引号内的分隔符和 `""` 转义。 */
    internal fun parseDelimitedLine(line: String, delimiter: Char): List<String> {
        val cells = ArrayList<String>()
        val current = StringBuilder()
        var quoted = false
        var index = 0
        while (index < line.length) {
            val ch = line[index]
            when {
                ch == '"' && quoted && index + 1 < line.length && line[index + 1] == '"' -> {
                    current.append('"')
                    index += 2
                    continue
                }
                ch == '"' -> quoted = !quoted
                ch == delimiter && !quoted -> {
                    cells += current.toString()
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            index += 1
        }
        cells += current.toString()
        return cells
    }

    private val CATEGORIES = setOf("GENERAL", "CHARACTER", "ARTIST", "COPYRIGHT", "META", "CUSTOM")
}
