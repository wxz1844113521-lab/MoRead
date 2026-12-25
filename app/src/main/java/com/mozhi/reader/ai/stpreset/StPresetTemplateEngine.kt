package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import java.security.MessageDigest
import java.util.UUID
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * ST 预设模板宏引擎：解析 SillyTavern 多图导演预设 JSON，并在渲染时执行
 * setvar/getvar/if/roll 等模板指令与宿主占位符替换。
 */
object StPresetTemplateEngine {

    private const val MAX_SOURCE_BYTES = 8 * 1024 * 1024
    private const val MAX_SINGLE_MESSAGE_CHARS = 120_000
    private val validRoles = setOf("system", "user", "assistant")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---------- 解析 ----------

    fun parsePreset(source: String, fallbackName: String = "ST多图导演预设"): StPresetDocument {
        val normalized = source.removePrefix("\uFEFF")
        require(normalized.isNotBlank()) { "预设文件为空" }
        val bytes = normalized.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_SOURCE_BYTES) { "预设文件超过 8 MB 上限" }

        val root = runCatching { json.parseToJsonElement(normalized) }
            .getOrElse { throw IllegalArgumentException("预设 JSON 格式无效", it) }
        require(root is JsonObject) { "预设 JSON 根节点必须是对象" }

        val (presetObject, topKey) = locatePreset(root)
        val entriesElement = presetObject["entries"]
        val entries = if (entriesElement != null) parseEntries(entriesElement) else parseHistoryEntries(presetObject)

        val name = topKey?.trim().orEmpty().ifBlank { fallbackName }
        return StPresetDocument(
            id = "st-multi-" + UUID.randomUUID(),
            name = name,
            entries = entries,
            sourceSha256 = sha256Hex(bytes),
            createdAt = System.currentTimeMillis(),
            mergeSystemUser = presetObject.boolean("mergeSystemUser")
                ?: presetObject.boolean("merge_system_user") ?: false
        )
    }

    private fun parseEntries(entriesElement: JsonElement): List<StPresetEntry> {
        val rawEntries: List<JsonElement> = when (entriesElement) {
            is JsonArray -> entriesElement
            is JsonObject -> entriesElement.values.toList()
            else -> throw IllegalArgumentException("entries 必须是数组或对象")
        }
        require(rawEntries.isNotEmpty()) { "预设中没有可用的 entries 条目" }
        return rawEntries.mapIndexed { index, element ->
            val item = element as? JsonObject ?: throw IllegalArgumentException("第 ${index + 1} 条 entries 格式非法")
            val identifier = item.string("id").ifBlank { item.string("identifier") }
            val roleRaw = item.string("role").lowercase()
            val role = if (roleRaw in validRoles) roleRaw else "system"
            val enabled = item.boolean("enabled")
                ?: item.boolean("disable")?.not()
                ?: item.boolean("disabled")?.not()
                ?: true
            StPresetEntry(
                identifier = identifier,
                name = item.string("name"),
                role = role,
                enabled = enabled,
                content = item.string("content"),
                order = index,
                triggerMode = item.string("triggerMode").ifBlank { "always" },
                triggerWords = item.strings("triggerWords"),
                andTriggerWords = item.strings("andTriggerWords")
            )
        }
    }

    /** 智绘姬旧版预设结构：没有 entries 时读取 `history: [{ user, assistant }]` 顺序转成条目。 */
    private fun parseHistoryEntries(presetObject: JsonObject): List<StPresetEntry> {
        val rawEntries = presetObject["history"] as? JsonArray
            ?: throw IllegalArgumentException("预设中没有可用的 entries 条目")
        val entries = mutableListOf<StPresetEntry>()
        rawEntries.forEachIndexed { index, element ->
            val item = element as? JsonObject ?: return@forEachIndexed
            val user = item.string("user").trim()
            val assistant = item.string("assistant").trim()
            if (user.isNotEmpty()) {
                entries += StPresetEntry("history-$index-user", "history $index user", "user", true, user, entries.size)
            }
            if (assistant.isNotEmpty()) {
                entries += StPresetEntry(
                    "history-$index-assistant", "history $index assistant", "assistant", true, assistant, entries.size
                )
            }
        }
        require(entries.isNotEmpty()) { "预设中没有可用的 entries 条目" }
        return entries
    }

    private fun locatePreset(root: JsonObject): Pair<JsonObject, String?> {
        fun looksLikePreset(obj: JsonObject): Boolean =
            obj["entries"] != null || obj["history"] is JsonArray
        if (looksLikePreset(root)) return root to null
        root.entries.firstOrNull { it.value is JsonObject && looksLikePreset(it.value as JsonObject) }
            ?.let { return it.value as JsonObject to it.key }
        throw IllegalArgumentException("未找到包含 entries 的预设对象")
    }

    // ---------- 渲染 ----------

    fun render(
        doc: StPresetDocument,
        vars: StDirectorVariables,
        random: Random = Random(0),
        maxTotalChars: Int = 400_000,
        initialVariables: Map<String, String> = emptyMap(),
        mergeAdjacent: Boolean = false,
        mergeSystemUser: Boolean = false
    ): StRenderResult {
        val result = renderEntries(doc, vars, random, maxTotalChars, initialVariables, mergeAdjacent, mergeSystemUser)
        return StRenderResult(messages = result.messages, warnings = result.warnings, variables = result.variables)
    }

    fun renderEntries(
        doc: StPresetDocument,
        vars: StDirectorVariables,
        random: Random = Random(0),
        maxTotalChars: Int = 400_000,
        initialVariables: Map<String, String> = emptyMap(),
        mergeAdjacent: Boolean = false,
        mergeSystemUser: Boolean = false
    ): StEntriesRenderResult {
        val warnings = mutableListOf<String>()
        val variables = mutableMapOf<String, String>().apply { putAll(initialVariables) }
        val messages = mutableListOf<ChatMessage>()
        val sentLabels = mutableListOf<String>()
        val renderedEntries = mutableListOf<StRenderedEntry>()
        val usage = StPresetHostPlaceholders.Usage()
        val triggerSurface = StPresetTriggerMatcher.buildMatchSurface(vars)
        var totalChars = 0
        var skippedDisabled = 0
        var skippedBlank = 0
        var skippedCondition = 0

        doc.entries.forEach { entry ->
            val label = entry.name.ifBlank { entry.identifier }
            if (!entry.enabled) {
                skippedDisabled++
                renderedEntries.add(StRenderedEntry(entry.identifier, entry.name, entry.role, false, "", entry.content.length,
                    status = StEntryRenderStatus.DISABLED))
                return@forEach
            }
            if (entry.content.isBlank()) {
                skippedBlank++
                renderedEntries.add(StRenderedEntry(entry.identifier, entry.name, entry.role, true, "", entry.content.length,
                    status = StEntryRenderStatus.SKIPPED_BLANK))
                return@forEach
            }

            val match = StPresetTriggerMatcher.evaluate(entry, triggerSurface)
            if (!match.matched) {
                skippedCondition++
                renderedEntries.add(StRenderedEntry(
                    entry.identifier, entry.name, entry.role, true, "", entry.content.length,
                    status = StEntryRenderStatus.SKIPPED_CONDITION,
                    skippedTriggerWords = match.unmatchedWords
                ))
                if (entry.content.contains("{@setvar::") || entry.content.contains("{@setglobalvar::")) {
                    warnings.add("条目「$label」因条件未命中被跳过，其中的 setvar 变量赋值不会生效，后续 getvar 可能未定义")
                }
                return@forEach
            }
            match.emptyRuleWarning?.let { warnings.add(it) }

            val rendered = StChatu8Compat.renderTemplate(
                entry.content, variables, random, vars, warnings, initialVariables, usage
            ).trim()
            if (rendered.isBlank()) {
                renderedEntries.add(StRenderedEntry(entry.identifier, entry.name, entry.role, true, "", entry.content.length,
                    status = StEntryRenderStatus.SKIPPED_BLANK,
                    matchedTriggerWords = match.matchedWords))
                return@forEach
            }
            if (rendered.length > MAX_SINGLE_MESSAGE_CHARS) {
                throw IllegalArgumentException("单条消息超过 120,000 字符上限（条目「${entry.identifier}」）")
            }
            renderedEntries.add(StRenderedEntry(entry.identifier, entry.name, entry.role, true, rendered, entry.content.length,
                status = StEntryRenderStatus.SENT,
                matchedTriggerWords = match.matchedWords))
            totalChars += rendered.length
            if (totalChars > maxTotalChars) {
                throw IllegalArgumentException("渲染结果超过 $maxTotalChars 字符上限，未做静默截断")
            }
            messages.add(ChatMessage(role = roleOf(entry.role), content = rendered))
            sentLabels.add(label)
        }

        if (skippedDisabled > 0) warnings.add("已跳过 $skippedDisabled 条关闭的条目")
        if (skippedBlank > 0) warnings.add("已跳过 $skippedBlank 条内容为空的条目")
        if (skippedCondition > 0) warnings.add("已跳过 $skippedCondition 条条件未命中的条目")

        if (!mergeAdjacent) {
            val adjacentPairs = adjacentSameRolePairs(messages, sentLabels)
            if (adjacentPairs.isNotEmpty()) {
                val first = adjacentPairs.first()
                val extra = if (adjacentPairs.size > 1) "等 ${adjacentPairs.size} 处" else ""
                warnings.add(
                    "条件过滤后出现连续两条 ${first.role.name.lowercase()} 消息" +
                        "（「${first.firstLabel}」「${first.secondLabel}」$extra），已按原预设顺序保留"
                )
            }
        }

        // 兜底：仅按本次渲染实际展开的世界书通道判断缺口，避免误判裸文本或未命中的条件分支。
        if (!usage.usedMerged) {
            val fallbackParts = mutableListOf<String>()
            val fallbackLabels = mutableListOf<String>()
            val finalVariables = variables.toMap()
            if (!usage.usedConstant && vars.constantLoreText.isNotBlank()) {
                fallbackParts.add(renderLoreContent(vars.constantLoreText, finalVariables, warnings))
                fallbackLabels.add("蓝灯常驻设定")
            }
            if (!usage.usedTriggered && vars.triggeredLoreText.isNotBlank()) {
                fallbackParts.add(renderLoreContent(vars.triggeredLoreText, finalVariables, warnings))
                fallbackLabels.add("绿灯触发设定")
            }
            if (fallbackParts.isEmpty() && !usage.usedConstant && !usage.usedTriggered &&
                vars.worldbookTrigger.isNotBlank()
            ) {
                fallbackParts.add(renderLoreContent(vars.worldbookTrigger, finalVariables, warnings))
                fallbackLabels.add("世界书触发设定")
            }
            if (fallbackParts.isNotEmpty()) {
                val fallbackLore = fallbackParts.joinToString("\n\n").trim()
                if (fallbackLore.isNotEmpty()) {
                    totalChars += fallbackLore.length
                    if (totalChars > maxTotalChars) {
                        throw IllegalArgumentException("渲染结果超过 $maxTotalChars 字符上限，未做静默截断")
                    }
                    messages.add(0, ChatMessage(role = ChatRole.SYSTEM, content = fallbackLore))
                    warnings.add(
                        "预设未引用或漏用了部分世界书占位符，已自动将未包含的视觉设定（" +
                            fallbackLabels.joinToString("、") +
                            "）作为独立 SYSTEM 消息兜底注入。"
                    )
                }
            }
        }
        val finalMessages = if (mergeAdjacent) {
            StChatu8Compat.mergeAdjacent(messages, mergeSystemUser)
        } else {
            messages
        }
        return StEntriesRenderResult(renderedEntries, finalMessages, warnings, variables.toMap())
    }

    /**
     * 只读安全子集求值：对注入预设的视觉设定正文展开变量与条件块。
     * 仅允许 `{@getvar::key@}`、`{{getvar::key}}`、`{@if cond@}...{@/if@}`；
     * `{@setvar::...@}` 不会执行也不会修改 [readOnlyVars]，JS / EJS / `<script>` 不会执行。
     * 未定义变量与控制/未知宏均记录中文 warning 并安全处理，不抛异常。
     */
    fun renderLoreContent(
        text: String,
        readOnlyVars: Map<String, String>,
        warnings: MutableList<String>
    ): String = StLoreTemplateSafeEvaluator.render(text, readOnlyVars, warnings)

    /**
     * 按条目原始顺序收集启用条目内的 `{@setvar::k::v@}` 默认值（含嵌套在
     * `{@if…@}` 内的）；同 key 保留首次出现的值，空 key 忽略。
     */
    fun collectSetVars(doc: StPresetDocument): List<StSetVarDefault> {
        val collected = mutableListOf<StSetVarDefault>()
        val seen = mutableSetOf<String>()
        doc.entries.forEachIndexed { index, entry ->
            if (!entry.enabled) return@forEachIndexed
            StChatu8Compat.collectSetVars(entry.content) { key, value ->
                if (key.isEmpty() || key in seen) return@collectSetVars
                seen += key
                collected += StSetVarDefault(key, value, index, entry.name.ifBlank { entry.identifier })
            }
        }
        return collected
    }

    internal fun extractIfBlock(text: String, start: Int): StChatu8Compat.IfBlock? =
        StChatu8Compat.extractIfBlock(text, start)

    internal fun evalCondition(cond: String, vars: Map<String, String>): Boolean =
        StChatu8Compat.evalCondition(cond, vars)

    private fun roleOf(role: String): ChatRole = when (role.lowercase()) {
        "user" -> ChatRole.USER
        "assistant" -> ChatRole.ASSISTANT
        else -> ChatRole.SYSTEM
    }

    private data class SameRolePair(val role: ChatRole, val firstLabel: String, val secondLabel: String)

    private fun adjacentSameRolePairs(messages: List<ChatMessage>, labels: List<String>): List<SameRolePair> {
        val pairs = mutableListOf<SameRolePair>()
        for (i in 1 until messages.size) {
            val role = messages[i].role
            if (role == messages[i - 1].role && (role == ChatRole.USER || role == ChatRole.ASSISTANT)) {
                pairs.add(SameRolePair(role, labels[i - 1], labels[i]))
            }
        }
        return pairs
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    // ---------- JSON 取值辅助 ----------

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.boolean(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

    private fun JsonObject.strings(key: String): List<String> = when (val value = this[key]) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .map(String::trim).filter(String::isNotBlank)
        is JsonPrimitive -> value.contentOrNull.orEmpty().split(',')
            .map(String::trim).filter(String::isNotBlank)
        else -> emptyList()
    }
}

/** 从预设条目中收集到的 setvar 默认值。 */
data class StSetVarDefault(val key: String, val value: String, val entryIndex: Int, val entryName: String)