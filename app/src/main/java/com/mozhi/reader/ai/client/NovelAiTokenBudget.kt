package com.mozhi.reader.ai.client

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * NovelAI token-aware prompt budget and priority-based trimming.
 *
 * NovelAI's V4/V4.5 T5-XXL prompt limit is 512 tokens per caption (base and each character caption),
 * not a fixed character count. We estimate tokens with a word/subword + character heuristic and trim
 * low-priority tags before ever refusing a request.
 */
object NovelAiTokenBudget {
    const val BASE_TOKEN_BUDGET = 390
    const val CHARACTER_TOKEN_BUDGET = 300
    const val NEGATIVE_TOKEN_BUDGET = 390

    data class TrimResult(
        val text: String,
        val originalTokens: Int,
        val finalTokens: Int,
        val removedTags: Int,
        val budgetTokens: Int
    ) {
        val wasTrimmed: Boolean get() = removedTags > 0 || finalTokens < originalTokens
    }

    data class TokenLimitError(val limitTokens: Int, val actualTokens: Int?)

    /** Estimates NAI T5-XXL tokens: ~4 chars/token or ~1.3 tokens/word, plus comma separators. */
    fun estimateTokens(text: String): Int {
        val tags = ImageClientSupport.splitWeightAwareTags(text)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tags.isEmpty()) return 0
        return tags.sumOf(::estimateTagTokens) + (tags.size - 1)
    }

    fun estimateTagTokens(rawTag: String): Int {
        val raw = rawTag.trim()
        if (raw.isEmpty()) return 0
        val blockMatch = WEIGHT_BLOCK.matchEntire(raw)
        val content: String
        var wrapperCost = 0
        if (blockMatch != null) {
            wrapperCost = (blockMatch.groupValues[1].length / 3.0).roundToInt().coerceAtLeast(2)
            content = blockMatch.groupValues[2]
        } else {
            content = raw
        }
        val plain = content
            .replace("::", " ")
            .replace(Regex("""[:（）()]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (plain.isEmpty()) return wrapperCost
        val byChars = ceil(plain.length / 4.0).toInt()
        val words = plain.split(Regex("""[\s_\-]+""")).filter { it.isNotEmpty() }
        val bySubwords = words.sumOf { maxOf(1, (it.length + 5) / 6) }
        return maxOf(1, maxOf(byChars, bySubwords)) + wrapperCost
    }

    /**
     * Trims tags by priority: duplicates and long-tail environment/atmosphere tags first, then generic
     * non-weight tail tags, then quality tags, then low-weight non-artist weight blocks.
     * Artist tags, weight blocks containing `artist:`, headcount tags and NSFW/subject cores are kept.
     */
    fun trimToBudget(text: String, budgetTokens: Int, isCharacter: Boolean = false): TrimResult {
        val budget = budgetTokens.coerceAtLeast(1)
        val rawTags = ImageClientSupport.splitWeightAwareTags(text).map { it.trim() }.filter { it.isNotEmpty() }
        val originalTokens = estimateTokens(text)
        if (originalTokens <= budget) {
            return TrimResult(text.trim(), originalTokens, originalTokens, 0, budget)
        }
        // 1) Exact case-insensitive dedupe while keeping weight syntax intact.
        val seen = HashSet<String>()
        val deduped = ArrayList<String>(rawTags.size)
        rawTags.forEach { tag ->
            val key = tag.lowercase()
            if (seen.add(key)) deduped += tag
        }
        val priorities = deduped.map { tag -> dropPriority(tag, isCharacter) }
        val removedIndices = LinkedHashSet<Int>()
        // Tier ascending (0 dropped first); inside a tier: lower numeric weight first, then tail-to-head.
        val order = deduped.indices.sortedWith(
            compareBy<Int> { priorities[it] }
                .thenBy { weightRank(deduped[it]) }
                .thenByDescending { it }
        )
        var currentTokens = estimateTokensOfTags(deduped.filterIndexed { index, _ -> index !in removedIndices })
        for (index in order) {
            if (currentTokens <= budget) break
            val priority = priorities[index]
            if (priority >= NEVER_DROP_PRIORITY) continue
            removedIndices += index
            currentTokens = estimateTokensOfTags(deduped.filterIndexed { i, _ -> i !in removedIndices })
        }
        val kept = deduped.filterIndexed { index, _ -> index !in removedIndices }
        val resultText = kept.joinToString(", ")
        return TrimResult(
            text = resultText,
            originalTokens = originalTokens,
            finalTokens = estimateTokensOfTags(kept),
            removedTags = rawTags.size - kept.size,
            budgetTokens = budget
        )
    }

    /**
     * Returns a prompt guaranteed to fit [budgetTokens], or throws an explicit budget error when even
     * the protected core tags alone exceed the budget.
     */
    fun enforceBudget(text: String, budgetTokens: Int, label: String, isCharacter: Boolean = false): String {
        val result = trimToBudget(text, budgetTokens, isCharacter)
        if (result.finalTokens > budgetTokens || (text.isNotBlank() && result.text.isBlank())) {
            val budget = budgetTokens.coerceAtLeast(1)
            throw IllegalArgumentException(
                "${label}超出 token 预算：原文约 ${result.originalTokens} token，" +
                    "按优先级自动裁剪低权重重复与长尾标签后仍约 ${result.finalTokens} token（预算 $budget token；" +
                    "已保留画师前缀、权重块、人数 tag 与核心主体/NSFW tag）。请手动精简该段提示词后重试。"
            )
        }
        return result.text
    }

    /** Computes a tighter base budget for a single token-limit retry against a relay's reported cap. */
    fun tighterRetryBudget(limitTokens: Int, firstPromptEstimatedTokens: Int): Int {
        val fromLimit = (limitTokens.coerceAtLeast(128) * 0.58).toInt()
        val fromActual = (firstPromptEstimatedTokens * 0.65).toInt()
        return minOf(BASE_TOKEN_BUDGET, fromLimit, fromActual).coerceIn(96, BASE_TOKEN_BUDGET)
    }

    fun tighterCharacterRetryBudget(limitTokens: Int): Int =
        minOf(CHARACTER_TOKEN_BUDGET, (limitTokens.coerceAtLeast(128) * 0.45).toInt()).coerceIn(80, CHARACTER_TOKEN_BUDGET)

    /** Parses provider `prompt_tokens ... <= 512` style token overflow errors. */
    fun parseTokenLimitError(detail: String?): TokenLimitError? {
        if (detail.isNullOrBlank() || !isTokenLimitDetail(detail)) return null
        val actual = ACTUAL_TOKEN_REGEX.find(detail)?.groupValues?.get(1)?.toIntOrNull()
            ?: ACTUAL_ALT_REGEX.find(detail)?.groupValues?.get(1)?.toIntOrNull()
        val limit = LIMIT_REGEX.find(detail)?.groupValues?.get(1)?.toIntOrNull()
            ?: LIMIT_AFTER_NUM_REGEX.find(detail)?.groupValues?.get(1)?.toIntOrNull()
            ?: findFallbackLimit(detail, actual)
            ?: DEFAULT_REPORTED_LIMIT
        return TokenLimitError(limitTokens = limit, actualTokens = actual)
    }

    fun isTokenLimitDetail(detail: String?): Boolean {
        if (detail.isNullOrBlank()) return false
        val lower = detail.lowercase()
        if (!lower.contains("token") && !lower.contains("上下文")) return false
        return TOKEN_OVERFLOW_SIGNALS.any { signal -> lower.contains(signal) }
    }

    private fun findFallbackLimit(detail: String, actual: Int?): Int? {
        val candidates = TOKEN_NUMBER_REGEX.findAll(detail).map { it.groupValues[1].toInt() }.toList()
        val distinct = candidates.distinct().filter { it in 64..8192 }
        return distinct.firstOrNull { it != actual } ?: distinct.firstOrNull()
    }

    private fun estimateTokensOfTags(tags: List<String>): Int =
        if (tags.isEmpty()) 0 else tags.sumOf(::estimateTagTokens) + (tags.size - 1)

    private fun dropPriority(rawTag: String, isCharacter: Boolean): Int {
        val normalized = normalizeTagKey(rawTag)
        if (isProtectedCore(normalized, rawTag, isCharacter)) return NEVER_DROP_PRIORITY
        if (rawTag.contains("::")) return TIER_WEIGHT_BLOCK
        if (normalized in ENVIRONMENT_TAIL_TAGS || normalized.startsWith("background_")) return TIER_ENVIRONMENT
        if (normalized in QUALITY_TAGS) return TIER_QUALITY
        return TIER_GENERIC_TAIL
    }

    private fun isProtectedCore(normalized: String, rawTag: String, isCharacter: Boolean): Boolean {
        if (normalized.contains("artist:") || normalized == "artist_collaboration") return true
        if (HEAD_COUNT_REGEX.matches(normalized)) return true
        if (normalized in NSFW_CORE_TAGS) return true
        if (normalized in SUBJECT_CORE_TAGS) return true
        // Weight blocks with artist tags or strong positive weights are protected up to last resort.
        if (rawTag.contains("::") && (normalized.contains("artist") || weightOf(rawTag) >= 1.0f)) {
            if (normalized in ENVIRONMENT_TAIL_TAGS) return false
            if (!isCharacter && normalized in GENERIC_DECORATIVE_TAGS) return false
            return true
        }
        return false
    }

    private fun normalizeTagKey(rawTag: String): String {
        val blockMatch = WEIGHT_BLOCK.matchEntire(rawTag)
        val inner = blockMatch?.groupValues?.get(2) ?: rawTag
        return inner.replace(Regex("""^\(?\s*[-+]?\d+(?:\.\d+)?\s*:"""), "")
            .replace("_", " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', ',', '(', ')')
            .lowercase()
    }

    private fun weightOf(rawTag: String): Float =
        WEIGHT_BLOCK.matchEntire(rawTag)?.groupValues?.get(1)
            ?.removeSuffix("::")?.toFloatOrNull() ?: 1.0f

    private fun weightRank(rawTag: String): Float {
        val w = weightOf(rawTag)
        return if (w < 0f) w + 1000f else w
    }

    private const val NEVER_DROP_PRIORITY = Int.MAX_VALUE
    private const val TIER_ENVIRONMENT = 0
    private const val TIER_GENERIC_TAIL = 1
    private const val TIER_QUALITY = 2
    private const val TIER_WEIGHT_BLOCK = 3
    private const val DEFAULT_REPORTED_LIMIT = 512

    private val WEIGHT_BLOCK = Regex("""^(-?\d+(?:\.\d+)?::)([\s\S]*?)::$""")
    private val ACTUAL_TOKEN_REGEX = Regex("""prompt_tokens\s*[=:]\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val ACTUAL_ALT_REGEX = Regex("""prompt_tokens\D{0,12}(\d+)""", RegexOption.IGNORE_CASE)
    private val LIMIT_REGEX = Regex(
        """(?:<=|≤|exceeds?\s+(?:the\s+)?maximum|maximum(?:\s+(?:of|context|length|prompt|tokens))?|max(?:imum)?(?:\s+(?:of|tokens|context))?|limit(?:ed)?(?:\s+(?:to|of))?|at\s+most|上限(?:为|是)?|不超过)\s*(?:of\s+|is\s+|为\s+)?(\d{2,5})""",
        RegexOption.IGNORE_CASE
    )
    private val LIMIT_AFTER_NUM_REGEX = Regex("""(\d{3,5})\s*tokens?\s*(?:max|limit|maximum|上限)""", RegexOption.IGNORE_CASE)
    private val TOKEN_NUMBER_REGEX = Regex("""(\d{2,5})\s*tokens?\b""", RegexOption.IGNORE_CASE)
    private val TOKEN_OVERFLOW_SIGNALS = listOf(
        "prompt_tokens", "exceed", "too long", "too many", "maximum", "context length",
        "context_length", "token limit", "max token", "<=", "≤", "exceeds", "超过", "超出", "上限"
    )
    private val HEAD_COUNT_REGEX = Regex(
        """^(?:\d+\s*(?:girls?|boys?|others?|men|women)|solo|solo male|solo female|multiple girls|multiple boys|multiple others|group|crowd|everyone)$"""
    )
    private val NSFW_CORE_TAGS = setOf(
        "nsfw", "nude", "naked", "nipples", "pussy", "penis", "sex", "cum", "topless", "bottomless",
        "undressing", "lingerie", "bra", "panties", "areolae", "erection", "orgasm", "ahegao", "paizuri",
        "fellatio", "masturbation", "bondage", "sex toy", "dildo", "vibrator", "creampie", "bukkake"
    )
    private val SUBJECT_CORE_TAGS = setOf(
        "girl", "boy", "woman", "man", "human", "chibi", "catgirl", "foxgirl", "monster girl", "angel",
        "demon", "elf", "kemonomimi", "anthro", "1girl", "1boy"
    )
    private val QUALITY_TAGS = setOf(
        "masterpiece", "best quality", "amazing quality", "very aesthetic", "absurdres", "highres",
        "8k", "4k", "ultra detailed", "ultra-detailed", "high resolution", "extremely detailed",
        "incredibly absurdres", "best illustration", "high quality"
    )
    private val GENERIC_DECORATIVE_TAGS = setOf(
        "cinematic", "fantasy", "aesthetic", "beautiful", "detailed", "intricate details", "micro details",
        "masterpiece", "best quality", "highres", "absurdres"
    )
    private val ENVIRONMENT_TAIL_TAGS = setOf(
        "scenery", "background", "detailed background", "highly detailed background", "outdoors", "indoors",
        "sky", "cloud", "clouds", "night sky", "sunset", "sunrise", "sunlight", "moonlight", "lighting",
        "shadow", "shadows", "depth of field", "bokeh", "film grain", "lens flare", "light particles",
        "particles", "atmospheric", "atmosphere", "mist", "fog", "trees", "tree", "grass", "mountain",
        "mountains", "ocean", "sea", "city", "street", "buildings", "building", "architecture", "room",
        "classroom", "forest", "water", "rain", "snow", "wind", "bloom", "subtle bloom", "ray tracing reflections",
        "ambient occlusion", "volumetric lighting", "complex lighting", "intricate linework", "color harmony",
        "balanced contrast", "low saturation", "soft colors", "warm gentle palette"
    )
}
