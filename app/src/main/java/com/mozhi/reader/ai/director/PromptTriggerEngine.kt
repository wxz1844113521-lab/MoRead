package com.mozhi.reader.ai.director

import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.stpreset.StShotAnchorMapper
import kotlinx.serialization.Serializable

@Serializable
enum class PromptTriggerScope { POSITIVE, ALL }

/** Deterministic post-processing rule that reacts to a keyword or a safe regex in the prompt. */
@Serializable
data class PromptTriggerRule(
    val id: String,
    val keywords: List<String> = emptyList(),
    val pattern: String = "",
    val scope: PromptTriggerScope = PromptTriggerScope.POSITIVE,
    val prependPositive: List<String> = emptyList(),
    val appendPositive: List<String> = emptyList(),
    val appendNegative: List<String> = emptyList(),
    val removeMatchedPattern: Boolean = false
)

data class PromptTriggerResult(
    val positive: String,
    val negative: String,
    val matchedRuleIds: List<String> = emptyList()
)

/**
 * Zero-LLM deterministic prompt post-processor. Rules match keywords (case-insensitive substring) or a
 * safe regex validated by [StShotAnchorMapper.isSafeRegex], then prepend/append positive tags, append
 * negative tags and optionally remove the trigger marker itself. Default ambient rules are opt-in.
 */
object PromptTriggerEngine {
    val DEFAULT_RULES: List<PromptTriggerRule> = listOf(
        PromptTriggerRule(
            id = "ambient-rain",
            pattern = """\b(?:rain|rainy|drizzle|downpour)\b|雨""",
            appendPositive = listOf("rain", "wet ground", "puddle reflections")
        ),
        PromptTriggerRule(
            id = "ambient-snow",
            pattern = """\b(?:snow|snowy|snowfall)\b|雪""",
            appendPositive = listOf("snow", "snowflakes", "cold breath")
        ),
        PromptTriggerRule(
            id = "ambient-sunset",
            pattern = """\b(?:sunset|dusk|twilight|sunrise)\b|黄昏|夕阳|晚霞""",
            appendPositive = listOf("warm lighting", "orange sky", "long shadows")
        ),
        PromptTriggerRule(
            id = "ambient-night",
            pattern = """\b(?:midnight|night|moonlit|starlight|nighttime)\b|夜色|月夜""",
            appendPositive = listOf("night", "dark blue sky", "moonlight"),
            appendNegative = listOf("daylight", "bright sun")
        )
    )

    fun apply(
        positive: String,
        negative: String = "",
        rules: List<PromptTriggerRule> = emptyList(),
        includeDefaultRules: Boolean = false
    ): PromptTriggerResult {
        val effectiveRules = if (includeDefaultRules) rules + DEFAULT_RULES else rules
        if (effectiveRules.isEmpty()) return PromptTriggerResult(positive, negative)
        var positiveText = positive
        var negativeText = negative
        val prepend = ArrayList<String>()
        val appendPositive = ArrayList<String>()
        val appendNegative = ArrayList<String>()
        val matchedIds = ArrayList<String>()
        for (rule in effectiveRules) {
            val haystack = when (rule.scope) {
                PromptTriggerScope.POSITIVE -> positiveText
                PromptTriggerScope.ALL -> positiveText + "\n" + negativeText
            }
            val keywordHits = rule.keywords.filter { it.isNotBlank() && haystack.contains(it, ignoreCase = true) }
            val regex = safeRegex(rule.pattern)
            val patternHit = regex?.containsMatchIn(haystack) == true
            if (keywordHits.isEmpty() && !patternHit) continue
            matchedIds += rule.id
            if (rule.removeMatchedPattern) {
                for (keyword in keywordHits) {
                    positiveText = removeKeyword(positiveText, keyword)
                    if (rule.scope == PromptTriggerScope.ALL) negativeText = removeKeyword(negativeText, keyword)
                }
                if (regex != null && patternHit) {
                    positiveText = cleanupTags(regex.replace(positiveText, " "))
                    if (rule.scope == PromptTriggerScope.ALL) {
                        negativeText = cleanupTags(regex.replace(negativeText, " "))
                    }
                }
            }
            prepend += rule.prependPositive.filter(String::isNotBlank)
            appendPositive += rule.appendPositive.filter(String::isNotBlank)
            appendNegative += rule.appendNegative.filter(String::isNotBlank)
        }
        if (matchedIds.isEmpty()) return PromptTriggerResult(positive, negative)
        val finalPositive = ImagePromptQuality.mergeUniqueTags(
            prepend.joinToString(", "),
            positiveText,
            appendPositive.joinToString(", ")
        )
        val finalNegative = if (appendNegative.isEmpty()) negativeText else ImagePromptQuality.mergeUniqueTags(
            negativeText,
            appendNegative.joinToString(", ")
        )
        return PromptTriggerResult(
            positive = finalPositive,
            negative = finalNegative,
            matchedRuleIds = matchedIds.distinct()
        )
    }

    private fun safeRegex(pattern: String): Regex? {
        if (pattern.isBlank() || !StShotAnchorMapper.isSafeRegex(pattern)) return null
        return runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()
    }

    private fun removeKeyword(text: String, keyword: String): String {
        if (keyword.isBlank()) return text
        val replaced = Regex(Regex.escape(keyword), RegexOption.IGNORE_CASE).replace(text, " ")
        return cleanupTags(replaced)
    }

    private fun cleanupTags(text: String): String =
        ImageClientSupport.splitWeightAwareTags(text.replace('\n', ',').replace('，', ','))
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter(String::isNotEmpty)
            .joinToString(", ")
}