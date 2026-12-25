package com.mozhi.reader.feature.settings

import com.mozhi.reader.ai.media.ImageCapabilities

/** Safe character budget used to evaluate NovelAI style prefix share before shot tags. */
internal const val NOVELAI_SAFE_PREFIX_BUDGET_CHARS = 1000

/** Prefix length threshold (35% of [NOVELAI_SAFE_PREFIX_BUDGET_CHARS]) above which a warning is raised. */
internal const val STYLE_PREFIX_WARN_RATIO = 0.35f
internal const val STYLE_PREFIX_WARN_CHARS = 350

internal enum class StyleAuditSeverity {
    WARNING,
    INFO
}

internal enum class StyleAuditCode(val priority: Int) {
    UNBALANCED_SYNTAX(0),
    PREFIX_TOO_LONG(1),
    EXCLUSIVE_STYLE_YIELD(2),
    DUPLICATE_TAGS(3),
    CHANNEL_NO_REFERENCES(4),
    CHANNEL_VIBE_ONLY(5),
    CHARACTER_LOCK_SUPPORTED(6)
}

internal data class StyleAuditIssue(
    val code: StyleAuditCode,
    val severity: StyleAuditSeverity,
    val detail: String = "",
    val count: Int = 0
)

internal data class StylePresetAuditReport(
    val prefixCharCount: Int,
    val budgetChars: Int = NOVELAI_SAFE_PREFIX_BUDGET_CHARS,
    val budgetRatio: Float,
    val issues: List<StyleAuditIssue>
) {
    val budgetPercent: Int get() = (budgetRatio * 100f).toInt()
    val hasWarnings: Boolean get() = issues.any { it.severity == StyleAuditSeverity.WARNING }
    val actionableIssues: List<StyleAuditIssue>
        get() = issues.filter { it.code != StyleAuditCode.CHARACTER_LOCK_SUPPORTED }
    val capabilityIssue: StyleAuditIssue?
        get() = issues.firstOrNull {
            it.code == StyleAuditCode.CHARACTER_LOCK_SUPPORTED ||
                it.code == StyleAuditCode.CHANNEL_VIBE_ONLY ||
                it.code == StyleAuditCode.CHANNEL_NO_REFERENCES
        }
}

private val WEIGHT_PREFIX_REGEX = Regex("^(?:[-+]?\\d+(?:\\.\\d+)?\\s*::\\s*|::\\s*)+")
private val WEIGHT_SUFFIX_REGEX = Regex("(?:\\s*::)+$")
private val TAG_SPLIT_REGEX = Regex("[,，\\r\\n]+")
private val WHITESPACE_REGEX = Regex("\\s+")
private val BRACKET_PAIRS = listOf('(' to ')', '[' to ']', '{' to '}')

/**
 * Pure audit engine for a style preset's fixed positive prefix, negative tags, and active channel
 * capabilities. Returns structured diagnostic issues without Android or I/O dependencies.
 */
internal fun auditStylePrompt(
    fixedPositive: String,
    negative: String = "",
    capabilities: ImageCapabilities? = null,
    hasStyleRefs: Boolean = false
): StylePresetAuditReport {
    val trimmedPositive = fixedPositive.trim()
    val prefixCharCount = trimmedPositive.length
    val budgetRatio = prefixCharCount.toFloat() / NOVELAI_SAFE_PREFIX_BUDGET_CHARS.toFloat()
    val issues = mutableListOf<StyleAuditIssue>()

    val unbalancedTokens = findUnbalancedSyntaxTokens(fixedPositive, negative)
    if (unbalancedTokens.isNotEmpty()) {
        issues += StyleAuditIssue(
            code = StyleAuditCode.UNBALANCED_SYNTAX,
            severity = StyleAuditSeverity.WARNING,
            detail = unbalancedTokens.joinToString(" ")
        )
    }

    if (prefixCharCount > STYLE_PREFIX_WARN_CHARS) {
        issues += StyleAuditIssue(
            code = StyleAuditCode.PREFIX_TOO_LONG,
            severity = StyleAuditSeverity.WARNING,
            count = (budgetRatio * 100f).toInt()
        )
    }

    val duplicates = findDuplicateTags(trimmedPositive)
    if (duplicates.isNotEmpty()) {
        issues += StyleAuditIssue(
            code = StyleAuditCode.DUPLICATE_TAGS,
            severity = StyleAuditSeverity.INFO,
            detail = duplicates.take(3).joinToString(", "),
            count = duplicates.size
        )
    }

    if (capabilities != null) {
        val supportsCharLock = capabilities.maxCharacterReferences > 0 && capabilities.maxReferences > 0
        val supportsAnyRef = capabilities.maxReferences > 0 || capabilities.vibe
        when {
            supportsCharLock -> {
                issues += StyleAuditIssue(
                    code = StyleAuditCode.CHARACTER_LOCK_SUPPORTED,
                    severity = StyleAuditSeverity.INFO
                )
                if (capabilities.exclusiveCharacterAndStyle && hasStyleRefs) {
                    issues += StyleAuditIssue(
                        code = StyleAuditCode.EXCLUSIVE_STYLE_YIELD,
                        severity = StyleAuditSeverity.WARNING
                    )
                }
            }
            supportsAnyRef -> {
                issues += StyleAuditIssue(
                    code = StyleAuditCode.CHANNEL_VIBE_ONLY,
                    severity = StyleAuditSeverity.INFO
                )
            }
            else -> {
                issues += StyleAuditIssue(
                    code = StyleAuditCode.CHANNEL_NO_REFERENCES,
                    severity = StyleAuditSeverity.INFO
                )
            }
        }
    }

    val sorted = issues.sortedWith(compareBy<StyleAuditIssue> { it.severity.ordinal }.thenBy { it.code.priority })
    return StylePresetAuditReport(
        prefixCharCount = prefixCharCount,
        budgetChars = NOVELAI_SAFE_PREFIX_BUDGET_CHARS,
        budgetRatio = budgetRatio,
        issues = sorted
    )
}

private fun findUnbalancedSyntaxTokens(vararg texts: String): List<String> {
    val found = LinkedHashSet<String>()
    for (text in texts) {
        if (text.isEmpty()) continue
        if (countWeightMarkers(text) % 2 != 0) {
            found += "::"
        }
        for ((open, close) in BRACKET_PAIRS) {
            if (!isPairBalanced(text, open, close)) {
                found += "$open$close"
            }
        }
    }
    return found.toList()
}

private fun countWeightMarkers(text: String): Int {
    var count = 0
    var index = 0
    while (index + 1 < text.length) {
        val hit = text.indexOf("::", startIndex = index)
        if (hit < 0) break
        count += 1
        index = hit + 2
    }
    return count
}

private fun isPairBalanced(text: String, open: Char, close: Char): Boolean {
    var depth = 0
    for (ch in text) {
        when (ch) {
            open -> depth += 1
            close -> {
                depth -= 1
                if (depth < 0) return false
            }
        }
    }
    return depth == 0
}

private fun findDuplicateTags(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val seen = LinkedHashMap<String, String>()
    val duplicates = LinkedHashMap<String, String>()
    for (raw in text.split(TAG_SPLIT_REGEX)) {
        val display = normalizeTagForDedup(raw)
        if (display.isEmpty()) continue
        val key = display.lowercase()
        if (seen.containsKey(key)) {
            duplicates.putIfAbsent(key, seen.getValue(key))
        } else {
            seen[key] = display
        }
    }
    return duplicates.values.toList()
}

private fun normalizeTagForDedup(raw: String): String {
    var value = raw.trim()
    if (value.isEmpty()) return ""
    value = value.replace(WEIGHT_PREFIX_REGEX, "")
    value = value.replace(WEIGHT_SUFFIX_REGEX, "")
    value = value.trim()
    while (value.isNotEmpty() && value.first() in "([{") {
        value = value.substring(1).trimStart()
    }
    while (value.isNotEmpty() && value.last() in ")]}") {
        value = value.dropLast(1).trimEnd()
    }
    value = value.replace(WEIGHT_PREFIX_REGEX, "")
    value = value.replace(WEIGHT_SUFFIX_REGEX, "")
    value = value.replace('_', ' ').replace(WHITESPACE_REGEX, " ").trim()
    return value
}
