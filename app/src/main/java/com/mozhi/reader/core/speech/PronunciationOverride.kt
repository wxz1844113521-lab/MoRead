package com.mozhi.reader.core.speech

/**
 * Read-only TTS pronunciation override parser and applier.
 * Rules use `original=replacement` or `original:replacement` (newline, comma, or semicolon separated).
 * Applied strictly to the text sent to TTS engines — never mutates original book text or subtitles.
 */
object PronunciationOverride {
    private val PAIR_SEPARATORS = charArrayOf('=', '＝', ':', '：')
    private val RULE_SPLIT = Regex("[,，;；\\r\\n]+")

    fun parse(rawRules: String): List<Pair<String, String>> {
        if (rawRules.isBlank()) return emptyList()
        return rawRules.split(RULE_SPLIT)
            .mapNotNull { entry ->
                val trimmed = entry.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                val sepIndex = trimmed.indexOfAny(PAIR_SEPARATORS)
                if (sepIndex <= 0 || sepIndex >= trimmed.lastIndex) return@mapNotNull null
                val source = trimmed.substring(0, sepIndex).trim()
                val target = trimmed.substring(sepIndex + 1).trim()
                if (source.isEmpty() || target.isEmpty()) null else source to target
            }
            .sortedByDescending { it.first.length }
    }

    /** Returns a copy of [originalText] with pronunciation replacements applied only for TTS. */
    fun apply(originalText: String, rawRules: String): String {
        val rules = parse(rawRules)
        if (rules.isEmpty() || originalText.isEmpty()) return originalText
        var result = originalText
        for ((source, target) in rules) {
            result = result.replace(source, target)
        }
        return result
    }
}
