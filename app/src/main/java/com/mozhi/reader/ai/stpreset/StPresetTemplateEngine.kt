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
    private val rollRegex = Regex("""roll\s+(\d+)d(\d+)""", RegexOption.IGNORE_CASE)
    private val truthyFalse = setOf("关", "off", "false", "0")
    private val validRoles = setOf("system", "user", "assistant")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---------- 解析 ----------

    fun parsePreset(source: String, fallbackName: String = "ST多图导演预设"): StPresetDocument {
        require(source.isNotBlank()) { "预设文件为空" }
        val bytes = source.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_SOURCE_BYTES) { "预设文件超过 8 MB 上限" }

        val root = runCatching { json.parseToJsonElement(source) }
            .getOrElse { throw IllegalArgumentException("预设 JSON 格式无效", it) }
        require(root is JsonObject) { "预设 JSON 根节点必须是对象" }

        val (presetObject, topKey) = locatePreset(root)
        val entriesElement = presetObject["entries"]
            ?: throw IllegalArgumentException("预设中没有可用的 entries 条目")
        val rawEntries: List<JsonElement> = when (entriesElement) {
            is JsonArray -> entriesElement
            is JsonObject -> entriesElement.values.toList()
            else -> throw IllegalArgumentException("entries 必须是数组或对象")
        }
        require(rawEntries.isNotEmpty()) { "预设中没有可用的 entries 条目" }

        val entries = rawEntries.mapIndexed { index, element ->
            val item = element as? JsonObject ?: throw IllegalArgumentException("第 ${index + 1} 条 entries 格式非法")
            val identifier = item.string("id").ifBlank { item.string("identifier") }
            val roleRaw = item.string("role").lowercase()
            val role = if (roleRaw in validRoles) roleRaw else "system"
            StPresetEntry(
                identifier = identifier,
                name = item.string("name"),
                role = role,
                enabled = item.boolean("enabled") ?: true,
                content = item.string("content"),
                order = index,
                triggerMode = item.string("triggerMode").ifBlank { "always" },
                triggerWords = item.strings("triggerWords"),
                andTriggerWords = item.strings("andTriggerWords")
            )
        }

        val name = topKey?.trim().orEmpty().ifBlank { fallbackName }
        return StPresetDocument(
            id = "st-multi-" + UUID.randomUUID(),
            name = name,
            entries = entries,
            sourceSha256 = sha256Hex(bytes),
            createdAt = System.currentTimeMillis()
        )
    }

    private fun locatePreset(root: JsonObject): Pair<JsonObject, String?> {
        if (root["entries"] != null) return root to null
        root.entries.firstOrNull { it.value is JsonObject && (it.value as JsonObject)["entries"] != null }
            ?.let { return it.value as JsonObject to it.key }
        throw IllegalArgumentException("未找到包含 entries 的预设对象")
    }

    // ---------- 渲染 ----------

    fun render(
        doc: StPresetDocument,
        vars: StDirectorVariables,
        random: Random = Random(0),
        maxTotalChars: Int = 400_000,
        initialVariables: Map<String, String> = emptyMap()
    ): StRenderResult {
        val result = renderEntries(doc, vars, random, maxTotalChars, initialVariables)
        return StRenderResult(messages = result.messages, warnings = result.warnings, variables = result.variables)
    }

    fun renderEntries(
        doc: StPresetDocument,
        vars: StDirectorVariables,
        random: Random = Random(0),
        maxTotalChars: Int = 400_000,
        initialVariables: Map<String, String> = emptyMap()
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
                if (entry.content.contains("{@setvar::")) {
                    warnings.add("条目「$label」因条件未命中被跳过，其中的 setvar 变量赋值不会生效，后续 getvar 可能未定义")
                }
                return@forEach
            }
            match.emptyRuleWarning?.let { warnings.add(it) }

            val rendered = renderTemplate(entry.content, variables, random, vars, warnings, initialVariables, usage).trim()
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

        val adjacentPairs = adjacentSameRolePairs(messages, sentLabels)
        if (adjacentPairs.isNotEmpty()) {
            val first = adjacentPairs.first()
            val extra = if (adjacentPairs.size > 1) "等 ${adjacentPairs.size} 处" else ""
            warnings.add(
                "条件过滤后出现连续两条 ${first.role.name.lowercase()} 消息" +
                    "（「${first.firstLabel}」「${first.secondLabel}」$extra），已按原预设顺序保留"
            )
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
        return StEntriesRenderResult(renderedEntries, messages, warnings, variables.toMap())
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
            scanSetVars(entry.content) { key, value ->
                if (key.isEmpty() || key in seen) return@scanSetVars
                seen += key
                collected += StSetVarDefault(key, value, index, entry.name.ifBlank { entry.identifier })
            }
        }
        return collected
    }

    // ---------- 模板指令 ----------

    private fun renderTemplate(
        text: String,
        vars: MutableMap<String, String>,
        random: Random,
        host: StDirectorVariables,
        warnings: MutableList<String>,
        initialVariables: Map<String, String>,
        usage: StPresetHostPlaceholders.Usage
    ): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("{@", i) -> {
                    val close = text.indexOf("@}", i)
                    if (close < 0) throw IllegalArgumentException("存在未闭合的指令标记")
                    val inner = text.substring(i + 2, close)
                    when {
                        inner.startsWith("if ") -> {
                            val block = extractIfBlock(text, close + 2)
                                ?: throw IllegalArgumentException("if 条件块未闭合")
                            val condition = inner.removePrefix("if ").trim()
                            if (evalCondition(condition, vars)) {
                                out.append(renderTemplate(block.inner, vars, random, host, warnings, initialVariables, usage))
                            }
                            i = block.after
                        }
                        inner == "/if" -> throw IllegalArgumentException("多余的 if 结束标记")
                        inner.startsWith("setvar::") -> {
                            val body = inner.removePrefix("setvar::")
                            val sep = body.indexOf("::")
                            if (sep < 0) throw IllegalArgumentException("setvar 指令格式非法")
                            val key = body.substring(0, sep).trim()
                            if (key !in initialVariables) {
                                vars[key] = StPresetHostPlaceholders.expand(body.substring(sep + 2), host, usage, vars, warnings)
                            }
                            i = close + 2
                        }
                        inner.startsWith("getvar::") -> {
                            val key = inner.removePrefix("getvar::").trim()
                            val value = vars[key]
                            if (value == null) {
                                warnings.add("变量「$key」未定义")
                            } else {
                                out.append(value)
                            }
                            i = close + 2
                        }
                        else -> throw IllegalArgumentException("未知指令：{$inner@}")
                    }
                }
                text.startsWith("{{", i) -> {
                    val close = text.indexOf("}}", i)
                    if (close < 0) throw IllegalArgumentException("存在未闭合的占位符 {{...}}")
                    val inner = text.substring(i + 2, close)
                    val trimmed = inner.trim()
                    if (trimmed.lowercase().startsWith("roll")) {
                        val rollMatch = rollRegex.matchEntire(trimmed)
                            ?: throw IllegalArgumentException("roll 掷骰格式非法：$inner")
                        val n = rollMatch.groupValues[1].toInt()
                        val m = rollMatch.groupValues[2].toInt()
                        if (n <= 0 || m <= 0) throw IllegalArgumentException("roll 掷骰格式非法：$inner")
                        var sum = 0
                        repeat(n) { sum += random.nextInt(m) + 1 }
                        out.append(sum.toString())
                    } else {
                        val mapped = StPresetHostPlaceholders.resolve(inner.trim(), host, usage, vars, warnings)
                        if (mapped != null) {
                            out.append(mapped)
                        } else {
                            out.append("{{$inner}}")
                            if (warnings.none { it.contains(inner) }) {
                                warnings.add("未识别的占位符「$inner」已保留原文")
                            }
                        }
                    }
                    i = close + 2
                }
                else -> { out.append(text[i]); i++ }
            }
        }
        return out.toString()
    }

    private fun scanSetVars(text: String, onVar: (String, String) -> Unit) {
        val marker = "{@setvar::"
        var i = 0
        while (i < text.length) {
            if (text.startsWith(marker, i)) {
                val close = text.indexOf("@}", i)
                if (close < 0) throw IllegalArgumentException("存在未闭合的指令标记")
                val body = text.substring(i + marker.length, close)
                val sep = body.indexOf("::")
                if (sep >= 0) onVar(body.substring(0, sep).trim(), body.substring(sep + 2).trim())
                i = close + 2
            } else {
                i++
            }
        }
    }

    internal class IfBlock(val inner: String, val after: Int)

    internal fun extractIfBlock(text: String, start: Int): IfBlock? {
        var depth = 1
        var i = start
        while (i < text.length) {
            val openIdx = text.indexOf("{@if ", i)
            val closeIdx = text.indexOf("{@/if@}", i)
            when {
                closeIdx < 0 -> return null
                openIdx >= 0 && openIdx < closeIdx -> {
                    depth++; i = openIdx + 6
                }
                else -> {
                    depth--
                    if (depth == 0) return IfBlock(text.substring(start, closeIdx), closeIdx + 7)
                    i = closeIdx + 7
                }
            }
        }
        return null
    }

    internal fun evalCondition(cond: String, vars: Map<String, String>): Boolean {
        var negated = false
        var expr = cond.trim()
        if (expr.startsWith("!")) { negated = true; expr = expr.removePrefix("!").trim() }
        val op = when {
            expr.contains("==") -> "=="
            expr.contains("!=") -> "!="
            else -> null
        }
        val left: String
        val right: String?
        if (op != null) {
            val sep = expr.indexOf(op)
            left = expr.substring(0, sep).trim()
            right = expr.substring(sep + op.length).trim().stripQuotes()
        } else {
            left = expr; right = null
        }
        val value = resolveRef(left, vars)
        val result = if (right != null) {
            if (op == "==") value.trim() == right else value.trim() != right
        } else {
            value.isNotBlank() && value.trim().lowercase() !in truthyFalse
        }
        return if (negated) !result else result
    }

    private fun resolveRef(ref: String, vars: Map<String, String>): String {
        val key = if (ref.startsWith("{@getvar::") && ref.endsWith("@}")) {
            ref.removePrefix("{@getvar::").removeSuffix("@}").trim()
        } else ref
        return vars[key].orEmpty()
    }

    private fun String.stripQuotes(): String {
        if (length >= 2 && first() == '"' && last() == '"') return substring(1, length - 1)
        if (length >= 2 && first() == '\'' && last() == '\'') return substring(1, length - 1)
        return this
    }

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
