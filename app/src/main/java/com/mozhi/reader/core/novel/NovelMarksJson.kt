package com.mozhi.reader.core.novel

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * 模型回答的宽容 JSON 解析，移植自 CicaTavern server/forge/prompts.mjs 的 looseJson /
 * innerQuotes（AGPL-3.0）：忽略代码围栏与对象外的杂文字，容忍尾逗号；字符串里模型引用
 * 对白写的直引号会破坏 JSON，先按「引号后面 JSON 还能不能接下去」判断是不是字符串结尾，
 * 不是的换成弯引号再试一次。
 */
object NovelMarksJson {
    private val json = Json { ignoreUnknownKeys = true }
    private val FENCE_START = Regex("^\\s*```(?:json)?\\s*", RegexOption.IGNORE_CASE)
    private val FENCE_END = Regex("\\s*```\\s*$")
    private val TRAILING_COMMA = Regex(",\\s*([}\\]])")

    fun parse(text: String?): JsonElement? {
        val body = (text ?: "").replace(FENCE_START, "").replace(FENCE_END, "").trim()
        if (body.isEmpty()) return null
        runCatching { return json.parseToJsonElement(body) }
        for (allowArray in booleanArrayOf(false, true)) {
            for (balanced in balancedJsonCandidates(body, allowArray = allowArray)) {
                val cleaned = balanced.replace(TRAILING_COMMA, "$1")
                runCatching { return json.parseToJsonElement(cleaned) }
                runCatching { return json.parseToJsonElement(innerQuotes(cleaned)) }
            }
        }
        val start = body.indexOfFirst { it == '[' || it == '{' }
        val end = maxOf(body.lastIndexOf('}'), body.lastIndexOf(']'))
        if (start < 0 || end <= start) return null
        val candidate = body.substring(start, end + 1).replace(TRAILING_COMMA, "$1")
        runCatching { return json.parseToJsonElement(candidate) }
        runCatching { return json.parseToJsonElement(innerQuotes(candidate)) }
        return null
    }

    /**
     * 依次产出引号感知的平衡 JSON 候选片段，跳过外围的 `[说明]`、`{format}` 等杂文字。
     */
    fun balancedJsonCandidates(source: String, allowArray: Boolean = false): List<String> {
        val candidates = mutableListOf<String>()
        var idx = 0
        while (idx < source.length) {
            val open = source[idx]
            val validStart = open == '{' || (allowArray && open == '[')
            if (!validStart) {
                idx++
                continue
            }
            val stack = ArrayDeque<Char>()
            stack.addLast(if (open == '{') '}' else ']')
            var inString = false
            var escaped = false
            var j = idx + 1
            while (j < source.length && stack.isNotEmpty()) {
                val c = source[j]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        c == '\\' -> escaped = true
                        c == '"' -> inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> stack.addLast('}')
                        '[' -> stack.addLast(']')
                        '}', ']' -> if (stack.last() == c) stack.removeLast() else break
                    }
                }
                j++
            }
            if (stack.isEmpty() && !inString) {
                candidates += source.substring(idx, j)
                idx = j
            } else {
                idx++
            }
        }
        return candidates
    }

    /**
     * 字符串内部的直引号换成 “ ”：一个引号只有后面能接 JSON（冒号、闭括号、逗号后跟
     * 下一个值的开头、或已到末尾）时才算字符串结束，否则是引用里的对白。
     */
    private fun innerQuotes(source: String): String {
        val out = StringBuilder(source.length)
        var quoted = false
        var inner = 0
        var i = 0
        while (i < source.length) {
            val char = source[i]
            if (!quoted) {
                if (char == '"') {
                    quoted = true
                    inner = 0
                }
                out.append(char)
            } else if (char == '\\') {
                out.append(char)
                if (i + 1 < source.length) {
                    out.append(source[i + 1])
                    i++
                }
            } else if (char == '"') {
                var j = i + 1
                while (j < source.length && source[j].isWhitespace()) j++
                val first = if (j < source.length) source[j] else null
                var k = j + 1
                while (k < source.length && source[k].isWhitespace()) k++
                val second = if (k < source.length) source[k] else null
                val ends = first == null ||
                    first in ":}]" ||
                    (first == ',' && second != null && (second in "\"{[]}tfn-" || second.isDigit()))
                if (ends) {
                    quoted = false
                    out.append(char)
                } else {
                    out.append(if (inner % 2 == 1) '”' else '“')
                    inner++
                }
            } else {
                out.append(char)
            }
            i++
        }
        return out.toString()
    }
}
