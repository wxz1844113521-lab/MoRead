package com.mozhi.reader.ai.stpreset

/** 单条预设条目的条件触发判定结果。 */
data class StTriggerMatchResult(
    val matched: Boolean,
    /** `always` 且未配置任何触发词：无条件发送。 */
    val unconditional: Boolean = false,
    /** 本次实际命中的关键词（保留配置中的原始写法）。 */
    val matchedWords: List<String> = emptyList(),
    /** 本次未命中的关键词，用于解释为何跳过该条目。 */
    val unmatchedWords: List<String> = emptyList(),
    /** 非 always 模式但未配置触发词时的温和提示（条目被安全保留）。 */
    val emptyRuleWarning: String? = null
)

/**
 * ST 预设条目条件触发匹配器（纯函数）。
 *
 * 匹配面由正文、前文窗口、用户需求与已命中的视觉设定（蓝灯/绿灯/合并世界书）拼接去重构成；
 * ASCII 英文词使用词边界匹配避免 `cat` 误伤 `catch`，中文等非 ASCII 词使用大小写不敏感子串匹配。
 */
object StPresetTriggerMatcher {

    private const val ALWAYS_MODE = "always"
    private val allModes = setOf("and", "all")

    fun buildMatchSurface(vars: StDirectorVariables): String {
        return listOf(
            vars.body,
            vars.context,
            vars.userRequest,
            vars.constantLoreText,
            vars.triggeredLoreText,
            vars.worldbookTrigger
        )
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n")
    }

    fun evaluate(entry: StPresetEntry, vars: StDirectorVariables): StTriggerMatchResult =
        evaluate(entry, buildMatchSurface(vars))

    fun evaluate(entry: StPresetEntry, surface: String): StTriggerMatchResult {
        val mode = entry.triggerMode.trim().lowercase()
        val orWords = cleanWords(entry.triggerWords)
        val andWords = cleanWords(entry.andTriggerWords)
        if (mode == ALWAYS_MODE && orWords.isEmpty() && andWords.isEmpty()) {
            return StTriggerMatchResult(matched = true, unconditional = true)
        }
        if (orWords.isEmpty() && andWords.isEmpty()) {
            val label = entry.name.ifBlank { entry.identifier }
            val rawMode = entry.triggerMode.trim().ifBlank { "未设置" }
            return StTriggerMatchResult(
                matched = true,
                emptyRuleWarning = "条目「$label」的触发模式为「$rawMode」但未配置触发词，已安全保留并按普通文本发送"
            )
        }

        val requireAllOr = mode in allModes
        val orHits = orWords.filter { matchesWord(surface, it) }
        val andHits = andWords.filter { matchesWord(surface, it) }
        val orSatisfied = orWords.isEmpty() || if (requireAllOr) orHits.size == orWords.size else orHits.isNotEmpty()
        val andSatisfied = andWords.isEmpty() || andHits.size == andWords.size
        val matched = orSatisfied && andSatisfied

        return if (matched) {
            StTriggerMatchResult(
                matched = true,
                matchedWords = (orHits + andHits).distinctBy { it.lowercase() }
            )
        } else {
            val hitKeys = (orHits + andHits).map { it.lowercase() }.toSet()
            StTriggerMatchResult(
                matched = false,
                unmatchedWords = (orWords + andWords)
                    .filter { it.lowercase() !in hitKeys }
                    .distinctBy { it.lowercase() }
            )
        }
    }

    /** 大小写不敏感地判断 [text] 是否包含关键词 [word]。 */
    fun matchesWord(text: String, word: String): Boolean {
        val needle = word.trim()
        if (needle.isEmpty() || text.isEmpty()) return false
        if (needle.any { it.code >= 128 }) {
            return text.contains(needle, ignoreCase = true)
        }
        var from = 0
        while (from <= text.length - needle.length) {
            val index = text.indexOf(needle, from, ignoreCase = true)
            if (index < 0) return false
            val beforeOk = index == 0 || !isAsciiWordChar(text[index - 1])
            val end = index + needle.length
            val afterOk = end >= text.length || !isAsciiWordChar(text[end])
            if (beforeOk && afterOk) return true
            from = index + 1
        }
        return false
    }

    private fun cleanWords(words: List<String>): List<String> =
        words.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    private fun isAsciiWordChar(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_'
}