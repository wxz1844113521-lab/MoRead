package com.mozhi.reader.ai.imports

import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSource
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

data class StWorldbookImportPreview(
    val entries: List<LoreEntry>,
    val warnings: List<String>,
    val worldbookName: String = "",
    val description: String = ""
)

enum class StMacroHandling { KEEP_WITH_WARNING, REMOVE }

/** Parses SillyTavern V2/V3 worldbooks into reviewable visual lore entries. */
object StWorldbookImporter {
    private val json = Json { ignoreUnknownKeys = true }
    private val macroPattern = Regex("""\{@[^{}]*@\}|\{\{[^{}]*\}\}""")
    private val htmlCommentPattern = Regex("(?is)<!--.*?-->")
    private val scriptPattern = Regex("(?is)<script\\b[^>]*>.*?</script\\s*>")
    private val ejsPattern = Regex("(?is)<%.*?%>")
    private val tagPattern = Regex("(?s)<[^>]*>")

    fun parse(
        source: String,
        scope: LoreScope = LoreScope.BOOK,
        bookId: Long? = null,
        macroHandling: StMacroHandling = StMacroHandling.KEEP_WITH_WARNING,
        defaultWorldbookName: String = ""
    ): StWorldbookImportPreview {
        require(source.isNotBlank()) { "世界书文件为空" }
        require(source.length <= MAX_SOURCE_CHARS) { "世界书文件超过 8 MB 上限" }
        require(scope != LoreScope.BOOK || bookId != null) { "导入到本书时必须提供 bookId" }
        val root = runCatching { json.parseToJsonElement(source).jsonObject }
            .getOrElse { throw IllegalArgumentException("世界书 JSON 格式无效", it) }
        val fallbackName = defaultWorldbookName.trim()
        var wrapperObject: JsonObject? = null
        val entriesElement = root["entries"] ?: run {
            if (TavernHelperScriptPackage.looksLikeScriptPackage(root)) {
                return parseTavernHelperPackage(root, scope, bookId, macroHandling, fallbackName)
            }
            root.values.firstNotNullOfOrNull { value ->
                val obj = value as? JsonObject ?: return@firstNotNullOfOrNull null
                obj["entries"]?.also { wrapperObject = obj }
            }
        } ?: throw IllegalArgumentException("未找到 entries 世界书条目")
        val worldbookName = root.string("name")
            .ifBlank { wrapperObject?.string("name").orEmpty() }
            .ifBlank { root.string("title") }
            .ifBlank { fallbackName }
            .trim()
        val description = root.string("description")
            .ifBlank { wrapperObject?.string("description").orEmpty() }
            .trim()
        val rows = when (entriesElement) {
            is JsonObject -> entriesElement.entries.sortedWith(compareBy({ (it.value as? JsonPrimitive)?.intOrNull ?: it.key.toIntOrNull() ?: Int.MAX_VALUE }, { it.key }))
                .map { it.value }
            is JsonArray -> entriesElement.toList()
            else -> throw IllegalArgumentException("entries 必须是数字键对象或数组")
        }
        require(rows.size <= MAX_ENTRIES) { "世界书条目超过 $MAX_ENTRIES 条上限" }
        val warnings = linkedSetOf<String>()
        val usedIds = mutableSetOf<String>()
        val imported = rows.mapNotNull { row ->
            val item = row as? JsonObject ?: run { warnings += "已跳过非对象条目"; return@mapNotNull null }
            mapEntryItem(item, scope, bookId, macroHandling, warnings)?.let { entry ->
                deduplicateEntryId(entry, usedIds)
            }
        }
        if (imported.isEmpty()) warnings += "没有可导入的有效条目"
        return StWorldbookImportPreview(
            entries = imported,
            warnings = warnings.toList(),
            worldbookName = worldbookName,
            description = description
        )
    }

    /**
     * TavernHelper 脚本包只读适配：绝不执行脚本，仅提取内嵌世界书条目与静态说明/规则文本。
     * 若结构中只有脚本代码而无任何可提取的静态文本，则抛出清晰的中文错误。
     */
    private fun parseTavernHelperPackage(
        root: JsonObject,
        scope: LoreScope,
        bookId: Long?,
        macroHandling: StMacroHandling,
        defaultWorldbookName: String = ""
    ): StWorldbookImportPreview {
        val extraction = TavernHelperScriptPackage.extract(root)
        val warnings = linkedSetOf(TavernHelperScriptPackage.EXTRACTED_WARNING)
        val usedIds = mutableSetOf<String>()
        val imported = mutableListOf<LoreEntry>()
        extraction.embeddedEntries.forEach { embedded ->
            val entry = mapEntryItem(
                item = embedded.item,
                scope = scope,
                bookId = bookId,
                macroHandling = macroHandling,
                warnings = warnings,
                idPrefix = "th-",
                defaultConstant = true,
                sourceMetadataExtra = mapOf(
                    "tavernHelper" to JsonPrimitive(true),
                    "tavernHelperSource" to JsonPrimitive("embeddedEntries"),
                    "tavernHelperScript" to JsonPrimitive(embedded.scriptName)
                )
            )
            if (entry != null) imported += deduplicateEntryId(entry, usedIds)
        }
        extraction.staticTexts.forEachIndexed { index, text ->
            val hasMacros = macroPattern.containsMatchIn(text.text)
            val cleaned = clean(text.text, macroHandling)
            if (cleaned.isBlank()) {
                warnings += "已跳过清洗后为空的 TavernHelper 静态文本字段「${text.field}」"
                return@forEachIndexed
            }
            if (text.text.length > LARGE_ENTRY_CHARS) {
                warnings += "包含超长条目（超过 4,000 字符）；常驻注入可能显著增加上下文"
            }
            if (hasMacros) warnings += "部分条目含有酒馆宏；宏不会执行，预览中可选择保留或剔除"
            imported += LoreEntry(
                id = "th-" + UUID.randomUUID(),
                title = staticTextTitle(text.scriptName, text.field),
                scope = scope,
                bookId = if (scope == LoreScope.BOOK) bookId else null,
                isConstant = true,
                enabled = true,
                order = 100 + index,
                content = cleaned,
                source = LoreSource.ST_IMPORT,
                macroWarnings = if (hasMacros) listOf("检测到未执行的酒馆宏") else emptyList(),
                sourceMetadata = mapOf(
                    "tavernHelper" to JsonPrimitive(true),
                    "tavernHelperSource" to JsonPrimitive("staticText"),
                    "tavernHelperField" to JsonPrimitive(text.field),
                    "tavernHelperScript" to JsonPrimitive(text.scriptName)
                )
            )
        }
        if (imported.isEmpty()) throw IllegalArgumentException(TavernHelperScriptPackage.PURE_SCRIPT_ERROR)
        require(imported.size <= MAX_ENTRIES) { "世界书条目超过 $MAX_ENTRIES 条上限" }
        val worldbookName = root.string("name").ifBlank { defaultWorldbookName }.trim()
        val description = root.string("description").trim()
        return StWorldbookImportPreview(imported, warnings.toList(), worldbookName, description)
    }

    private fun mapEntryItem(
        item: JsonObject,
        scope: LoreScope,
        bookId: Long?,
        macroHandling: StMacroHandling,
        warnings: MutableSet<String>,
        idPrefix: String = "st-",
        defaultConstant: Boolean = false,
        sourceMetadataExtra: Map<String, JsonElement> = emptyMap()
    ): LoreEntry? {
        val original = item.string("content")
        if (original.isBlank()) { warnings += "已跳过空正文条目"; return null }
        val hasMacros = macroPattern.containsMatchIn(original)
        val cleaned = clean(original, macroHandling)
        if (hasMacros) warnings += "部分条目含有酒馆宏；宏不会执行，预览中可选择保留或剔除"
        if (original.length > LARGE_ENTRY_CHARS) warnings += "包含超长条目（超过 4,000 字符）；常驻注入可能显著增加上下文"
        if (cleaned.isBlank()) { warnings += "清洗后为空的条目已跳过"; return null }
        val disabled = item.boolean("disable") ?: item.boolean("enabled")?.not() ?: false
        val selectiveLogic = when (item.int("selectiveLogic")) {
            1 -> SelectiveLogic.AND_ALL
            2 -> SelectiveLogic.NOT_ANY
            3 -> SelectiveLogic.NOT_ALL
            else -> SelectiveLogic.AND_ANY
        }
        if (item.boolean("use_regex") == true) warnings += "正则触发条目已保留；请在导入预览中确认规则"
        val sourceMetadata = item.filterKeys { it !in MAPPED_FIELDS }
        if (sourceMetadata.isNotEmpty()) warnings += "部分酒馆字段已保留为源数据，但对应的触发/递归语义不会执行"
        val preventRecursion = item.boolean("preventRecursion") ?: item.boolean("prevent_recursion") ?: false
        val excludeRecursion = item.boolean("excludeRecursion") ?: item.boolean("exclude_recursion") ?: false
        return LoreEntry(
            id = idPrefix + item.string("uid").ifBlank { UUID.randomUUID().toString() },
            title = item.string("comment").ifBlank { item.string("name") }.ifBlank { "未命名条目" },
            scope = scope,
            bookId = if (scope == LoreScope.BOOK) bookId else null,
            isConstant = item.boolean("constant") ?: defaultConstant,
            enabled = !disabled,
            keys = item["key"].strings(),
            secondaryKeys = item["keysecondary"].strings(),
            selectiveLogic = selectiveLogic,
            useRegex = item.boolean("use_regex") ?: false,
            preventRecursion = preventRecursion,
            excludeRecursion = excludeRecursion,
            order = item.int("order") ?: 100,
            content = cleaned,
            source = LoreSource.ST_IMPORT,
            macroWarnings = if (hasMacros) listOf("检测到未执行的酒馆宏") else emptyList(),
            sourceMetadata = sourceMetadataExtra + sourceMetadata
        )
    }

    private fun staticTextTitle(scriptName: String, field: String): String {
        val label = when (field.lowercase(Locale.ROOT)) {
            "rules", "staticrules", "static_rules", "visualrules", "visual_rules",
            "loretext", "lore_text", "worldbooktext", "worldbook_text", "prompttext", "prompt_text" -> "静态规则"
            else -> "静态说明"
        }
        return scriptName.trim().ifBlank { "TavernHelper 脚本" } + " · " + label
    }

    private fun clean(value: String, macroHandling: StMacroHandling): String {
        var cleaned = value.replace(htmlCommentPattern, " ").replace(scriptPattern, " ")
            .replace(ejsPattern, " ").replace(tagPattern, " ")
        if (macroHandling == StMacroHandling.REMOVE) cleaned = macroPattern.replace(cleaned, " ")
        return cleaned.replace(Regex("[\\t ]+"), " ").replace(Regex(" *\\n *"), "\n").trim()
    }

    private fun deduplicateEntryId(entry: LoreEntry, usedIds: MutableSet<String>): LoreEntry {
        if (usedIds.add(entry.id)) return entry
        var index = 2
        while (true) {
            val candidate = "${entry.id}-$index"
            if (usedIds.add(candidate)) return entry.copy(id = candidate)
            index++
        }
    }

    private fun JsonObject.string(key: String): String = this[key]?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    private fun JsonObject.int(key: String): Int? = this[key]?.let { (it as? JsonPrimitive)?.intOrNull }
    private fun JsonObject.boolean(key: String): Boolean? = this[key]?.let { element ->
        val raw = (element as? JsonPrimitive)?.contentOrNull?.trim() ?: return@let null
        raw.toBooleanStrictOrNull() ?: when (raw) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }
    private fun JsonElement?.strings(): List<String> = when (this) {
        is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter(String::isNotBlank)
        is JsonPrimitive -> contentOrNull.orEmpty().split(',').map(String::trim).filter(String::isNotBlank)
        else -> emptyList()
    }

    private const val MAX_ENTRIES = 2_000
    private const val MAX_SOURCE_CHARS = 8 * 1024 * 1024
    private const val LARGE_ENTRY_CHARS = 4_000
    private val MAPPED_FIELDS = setOf(
        "uid", "comment", "name", "constant", "disable", "enabled", "key", "keysecondary",
        "selectiveLogic", "use_regex", "preventRecursion", "prevent_recursion",
        "excludeRecursion", "exclude_recursion", "order", "content"
    )
}