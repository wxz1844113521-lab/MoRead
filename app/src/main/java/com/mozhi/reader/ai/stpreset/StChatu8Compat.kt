package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.StJsonRoleCallExpander
import kotlin.random.Random

/**
 * 对齐智绘姬（st-chatu8）的模板兼容层：注释剥离、嵌套指令配对、宏语法扩展、
 * 相邻同角色消息合并，以及社区预设里 `$角色名$` / `$服装名$` 占位符展开。
 */
internal object StChatu8Compat {

    private val truthyFalse = setOf("关", "off", "false", "0")
    private val rollPairRegex = Regex("""^roll\s+(\d+)d(\d+)$""", RegexOption.IGNORE_CASE)
    private val rollSingleRegex = Regex("""^roll\s+(\d+)$""", RegexOption.IGNORE_CASE)
    private val varRefRegex = Regex(
        """\{@(?:get|getglobal)var::([^{}]*?)@\}|\{\{(?:get|getglobal)var::([^{}]*?)\}\}""",
        RegexOption.IGNORE_CASE
    )
    private val dollarPlaceholderRegex = Regex("""\$([^$\n]{1,40})\$""")

    /** 仅对这些 SillyTavern 原生占位符提示“不识别”，NovelAI 权重 `{{tag}}` 一律静默保留。 */
    private val knownUnsupportedPlaceholders = setOf(
        "chathistory", "chat_history", "chardescription", "char_description",
        "charpersona", "char_persona", "persona", "scenario", "mesexamples", "mes_examples",
        "worldinfo", "world_info", "time", "date", "newline", "user"
    )

    /** 从 `{@` 起点开始按嵌套深度找到真正配对的 `@}`；找不到返回 -1。 */
    fun findDirectiveClose(text: String, start: Int): Int {
        var depth = 0
        var i = start
        while (i < text.length) {
            if (text.startsWith("{@", i)) {
                depth++
                i += 2
            } else if (text.startsWith("@}", i)) {
                depth--
                if (depth == 0) return i
                i += 2
            } else {
                i++
            }
        }
        return -1
    }

    /** 与 st-chatu8 `stripPresetComments` 保持一致：剥离 `{{// ... }}` 与 `//* ... *//` 注释。 */
    fun stripPresetComments(text: String): String {
        if (text.isEmpty()) return text
        var out = text
            .replace(Regex("""\{\{//[\s\S]*?\}\}"""), "")
            // 先剥离同行闭合的 //* ... *//，仅在独占整行时连带吃掉换行，避免误删同行后续正文。
            .replace(Regex("""^[ \t]*//\*[^\r\n]*?(?:\*+/+|\*/)[ \t]*(?:\r?\n|$)""", RegexOption.MULTILINE), "")
            .replace(Regex("""//\*[^\r\n]*?(?:\*+/+|\*/)"""), "")
            // 再剥离剩余行首未闭合 //* 注释、多行闭合注释与行尾未闭合注释。
            .replace(Regex("""^[ \t]*//\*[^\r\n]*[ \t]*(?:\r?\n|$)""", RegexOption.MULTILINE), "")
            .replace(Regex("""//\*[\s\S]*?(?:\*+/+|\*/)"""), "")
            .replace(Regex("""[ \t]+//\*[^\r\n]*(?=$|\r?\n)"""), "")
        out = Regex("""(\r?\n){3,}""").replace(out) { it.groupValues[1] + it.groupValues[1] }
        return out.trim()
    }

    fun renderTemplate(
        text: String,
        vars: MutableMap<String, String>,
        random: Random,
        host: StDirectorVariables,
        warnings: MutableList<String>,
        initialVariables: Map<String, String>,
        usage: StPresetHostPlaceholders.Usage
    ): String {
        val source = stripPresetComments(text)
        val rendered = renderSegment(source, vars, random, host, warnings, initialVariables, usage)
        return if (rendered.contains("<user>")) rendered.replace("<user>", host.userName) else rendered
    }

    private fun renderSegment(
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
                    val close = findDirectiveClose(text, i)
                    if (close < 0) throw IllegalArgumentException("存在未闭合的指令标记")
                    val inner = text.substring(i + 2, close)
                    when {
                        inner.startsWith("if ") -> {
                            val block = extractIfBlock(text, close + 2)
                                ?: throw IllegalArgumentException("if 条件块未闭合")
                            val condition = inner.removePrefix("if ").trim()
                            if (evalCondition(condition, vars)) {
                                out.append(renderSegment(block.inner, vars, random, host, warnings, initialVariables, usage))
                            }
                            i = block.after
                        }
                        inner == "/if" -> throw IllegalArgumentException("多余的 if 结束标记")
                        inner.startsWith("setvar::") || inner.startsWith("setglobalvar::") -> {
                            val marker = if (inner.startsWith("setvar::")) "setvar::" else "setglobalvar::"
                            applySetVar(inner.removePrefix(marker), vars, host, usage, warnings, initialVariables, strict = true)
                            i = close + 2
                        }
                        inner.startsWith("getvar::") || inner.startsWith("getglobalvar::") -> {
                            val key = inner.substringAfter("::").trim()
                            val value = vars[key]
                            if (value == null) {
                                warnings.addOnce("变量「$key」未定义")
                            } else {
                                out.append(value)
                            }
                            i = close + 2
                        }
                        else -> {
                            out.append(text, i, close + 2)
                            warnings.addOnce("未知指令「{@$inner@}」已保留原文")
                            i = close + 2
                        }
                    }
                }
                text.startsWith("{{", i) -> {
                    val close = text.indexOf("}}", i)
                    if (close < 0) {
                        warnings.addOnce("存在未闭合的占位符 {{...}}，已保留原文")
                        out.append(text.substring(i))
                        break
                    }
                    val inner = text.substring(i + 2, close)
                    val trimmed = inner.trim()
                    val lower = trimmed.lowercase()
                    when {
                        lower.startsWith("setvar::") || lower.startsWith("setglobalvar::") -> {
                            val body = trimmed.substring(trimmed.indexOf("::") + 2)
                            applySetVar(body, vars, host, usage, warnings, initialVariables, strict = false)
                        }
                        lower.startsWith("getvar::") || lower.startsWith("getglobalvar::") -> {
                            val key = trimmed.substringAfter("::").trim()
                            val value = vars[key]
                            if (value == null) {
                                warnings.addOnce("变量「$key」未定义")
                            } else {
                                out.append(value)
                            }
                        }
                        lower.startsWith("random::") -> {
                            val parts = trimmed.substring("random::".length).split("::")
                            if (parts.isNotEmpty()) out.append(parts[random.nextInt(parts.size)])
                        }
                        lower == "roll" || lower.startsWith("roll ") || lower.startsWith("roll\t") -> {
                            out.append(roll(trimmed, random, inner))
                        }
                        else -> {
                            val mapped = StPresetHostPlaceholders.resolve(trimmed, host, usage, vars, warnings)
                            if (mapped != null) {
                                out.append(mapped)
                            } else {
                                out.append("{{$inner}}")
                                val name = trimmed.substringBefore("::").trim()
                                if (name.lowercase() in knownUnsupportedPlaceholders && warnings.none { it.contains(inner) }) {
                                    warnings.addOnce("未识别的占位符「$inner」已保留原文")
                                }
                            }
                        }
                    }
                    i = close + 2
                }
                else -> {
                    out.append(text[i])
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun applySetVar(
        body: String,
        vars: MutableMap<String, String>,
        host: StDirectorVariables,
        usage: StPresetHostPlaceholders.Usage,
        warnings: MutableList<String>,
        initialVariables: Map<String, String>,
        strict: Boolean
    ) {
        val sep = body.indexOf("::")
        if (sep < 0) {
            if (strict) throw IllegalArgumentException("setvar 指令格式非法")
            return
        }
        val key = body.substring(0, sep).trim()
        if (key.isNotEmpty() && key !in initialVariables) {
            vars[key] = StPresetHostPlaceholders.expand(body.substring(sep + 2), host, usage, vars, warnings)
        }
    }

    private fun roll(trimmed: String, random: Random, inner: String): String {
        val pair = rollPairRegex.matchEntire(trimmed)
        if (pair != null) {
            val n = pair.groupValues[1].toIntOrNull() ?: 0
            val m = pair.groupValues[2].toIntOrNull() ?: 0
            if (n <= 0 || m <= 0) throw IllegalArgumentException("roll 掷骰格式非法：$inner")
            var sum = 0
            repeat(n) { sum += random.nextInt(m) + 1 }
            return sum.toString()
        }
        val single = rollSingleRegex.matchEntire(trimmed)
        if (single != null) {
            val faces = single.groupValues[1].toIntOrNull() ?: 0
            if (faces <= 0) throw IllegalArgumentException("roll 掷骰格式非法：$inner")
            return (random.nextInt(faces) + 1).toString()
        }
        throw IllegalArgumentException("roll 掷骰格式非法：$inner")
    }

    fun collectSetVars(text: String, onVar: (String, String) -> Unit) {
        val source = stripPresetComments(text)
        var i = 0
        while (i < source.length) {
            when {
                source.startsWith("{@setvar::", i) || source.startsWith("{@setglobalvar::", i) -> {
                    val close = findDirectiveClose(source, i)
                    if (close < 0) return
                    val marker = if (source.startsWith("{@setvar::", i)) "{@setvar::" else "{@setglobalvar::"
                    val body = source.substring(i + marker.length, close)
                    val sep = body.indexOf("::")
                    if (sep >= 0) onVar(body.substring(0, sep).trim(), body.substring(sep + 2).trim())
                    i = close + 2
                }
                source.startsWith("{{", i) -> {
                    val close = source.indexOf("}}", i)
                    if (close < 0) return
                    val inner = source.substring(i + 2, close).trim()
                    val lower = inner.lowercase()
                    if (lower.startsWith("setvar::") || lower.startsWith("setglobalvar::")) {
                        val body = inner.substringAfter("::")
                        val sep = body.indexOf("::")
                        if (sep >= 0) onVar(body.substring(0, sep).trim(), body.substring(sep + 2).trim())
                    }
                    i = close + 2
                }
                else -> i++
            }
        }
    }

    class IfBlock(val inner: String, val after: Int)

    fun extractIfBlock(text: String, start: Int): IfBlock? {
        var depth = 1
        var i = start
        while (i < text.length) {
            val openIdx = text.indexOf("{@if ", i)
            val closeIdx = text.indexOf("{@/if@}", i)
            when {
                closeIdx < 0 -> return null
                openIdx >= 0 && openIdx < closeIdx -> {
                    depth++
                    i = openIdx + 6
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

    fun evalCondition(cond: String, vars: Map<String, String>): Boolean {
        var negated = false
        var expr = cond.trim()
        if (expr.startsWith("!")) {
            negated = true
            expr = expr.removePrefix("!").trim()
        }
        val op = when {
            expr.contains("==") -> "=="
            expr.contains("!=") -> "!="
            else -> null
        }
        val result: Boolean
        if (op != null) {
            val sep = expr.indexOf(op)
            val rawLeft = expr.substring(0, sep).trim()
            val rawRight = expr.substring(sep + op.length).trim().stripQuotes()
            val expandedLeft = expandVarRefs(rawLeft, vars).trim()
            val left = (if (expandedLeft != rawLeft) expandedLeft else resolveRef(rawLeft, vars)).trim()
            val expandedRight = expandVarRefs(rawRight, vars).trim().stripQuotes()
            result = if (op == "==") left == expandedRight else left != expandedRight
        } else {
            val expanded = expandVarRefs(expr, vars).trim()
            val value = if (expanded != expr) expanded else resolveRef(expr, vars)
            result = value.isNotBlank() && value.trim().lowercase() !in truthyFalse
        }
        return if (negated) !result else result
    }

    private fun expandVarRefs(text: String, vars: Map<String, String>): String =
        varRefRegex.replace(text) { match ->
            val key = match.groupValues[1].ifBlank { match.groupValues[2] }.trim()
            vars[key].orEmpty()
        }

    private fun resolveRef(ref: String, vars: Map<String, String>): String {
        val key = if (ref.startsWith("{@getvar::") && ref.endsWith("@}")) {
            ref.removePrefix("{@getvar::").removeSuffix("@}").trim()
        } else {
            ref
        }
        return vars[key].orEmpty()
    }

    private fun String.stripQuotes(): String {
        if (length >= 2 && first() == '"' && last() == '"') return substring(1, length - 1)
        if (length >= 2 && first() == '\'' && last() == '\'') return substring(1, length - 1)
        return this
    }

    /** 连续同 role 消息像 st-chatu8 一样用 `\n` 合并；可选先把 system 转成 user 再合并。 */
    fun mergeAdjacent(messages: List<ChatMessage>, mergeSystemUser: Boolean): List<ChatMessage> {
        if (messages.isEmpty()) return emptyList()
        val normalized = if (mergeSystemUser) {
            messages.map { if (it.role == ChatRole.SYSTEM) it.copy(role = ChatRole.USER) else it }
        } else {
            messages
        }
        val result = mutableListOf<ChatMessage>()
        for (message in normalized) {
            if (message.content.isBlank()) continue
            val last = result.lastOrNull()
            if (last != null && last.role == message.role) {
                result[result.lastIndex] = last.copy(content = last.content + "\n" + message.content)
            } else {
                result.add(message)
            }
        }
        return result
    }

    /** 把 `$角色名$` / `$服装名$` 替换为外貌/服装标签；未命中的 `$...$` 占位词整体剥除。 */
    /**
     * 展开 st-chatu8 的 JSON 角色调用宏：`${"name":"...", "angle":..., "upperBody":..., "lowerBody":...}$`。
     * 必须先于普通 `$角色名$` 展开执行；未命中 name 与未知键安全剥除，绝不留引号/花括号/`$` 残渣。
     */
    fun expandJsonRoleCalls(
        text: String,
        characters: Map<String, String>,
        outfits: Map<String, String>,
        warnings: MutableList<String>? = null
    ): String = StJsonRoleCallExpander.expand(text, characters, outfits, warnings)

    fun expandDollarPlaceholders(
        text: String,
        characters: Map<String, String>,
        outfits: Map<String, String>,
        warnings: MutableList<String>? = null
    ): String {
        val afterJson = expandJsonRoleCalls(text, characters, outfits, warnings)
        if (!afterJson.contains('$')) return afterJson
        fun lookup(key: String): String? =
            characters[key] ?: outfits[key]
                ?: characters.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
                ?: outfits.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
        val replaced = dollarPlaceholderRegex.replace(afterJson) { match ->
            lookup(match.groupValues[1].trim()).orEmpty()
        }
        var cleaned = replaced
            .replace(Regex("""[ \t]*[,，][ \t]*[,，][ \t,，]*"""), ", ")
            .replace(Regex("""^[ \t]*[,，][ \t]*"""), "")
            .replace(Regex("""[ \t]*[,，][ \t]*$"""), "")
            .replace(Regex("""[ \t]{2,}"""), " ")
        cleaned = cleaned.trim()
        return cleaned
    }

    private fun MutableList<String>.addOnce(message: String) {
        if (none { it == message }) add(message)
    }
}