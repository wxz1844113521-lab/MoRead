package com.mozhi.reader.ai.client

/** Input payload for four-tier character-budget allocation on NovelAI prompts. */
data class PromptBudgetInput(
    /** P0: headcount tags, core plot action/expression, and multi-panel comic structure tags. */
    val p0Core: String,
    /** P1: invariant character DNA traits (hair color, eye color, facial features). */
    val p1CharacterDna: String = "",
    /** P2: artist / style prefix subject to the soft cap unless [preserveExactStylePrefix] is true. */
    val p2StylePrefix: String = "",
    /** P3: secondary environment, camera, and lighting details filled with remaining budget. */
    val p3SecondaryEnvironment: String = "",
    val maxChars: Int = NovelAiPromptBudgeter.DEFAULT_MAX_CHARS,
    val stylePrefixRatio: Float = NovelAiPromptBudgeter.DEFAULT_STYLE_PREFIX_RATIO,
    /** Explicit bypass for ST presets (`exactRequest = true`) and reader wardrobe swaps. */
    val preserveExactStylePrefix: Boolean = false
)

/** Allocation outcome with per-tier snapshots and trim counts. */
data class PromptBudgetResult(
    val prompt: String,
    val stylePrefix: String,
    val core: String,
    val characterDna: String,
    val environment: String,
    val trimmedStyleTags: Int = 0,
    val trimmedDnaTags: Int = 0,
    val trimmedEnvironmentTags: Int = 0,
    val trimmedCoreTags: Int = 0,
    val bypassedStyleRewrite: Boolean = false
)

/**
 * Four-tier NovelAI prompt character budgeter (default safe budget 1000 chars):
 * - P0 (mandatory): subject headcount, core plot action/expression, comic panel structure tags.
 * - P1 (DNA): constant hair/eye/facial features.
 * - P2 (style/artist prefix): soft-capped at 35% of total budget (350 chars by default), trimmed
 *   from tail by top-level commas without ever slicing `::...::` weight blocks or brackets.
 * - P3 (secondary env/lighting): packed in order into whatever budget remains.
 */
object NovelAiPromptBudgeter {
    const val DEFAULT_MAX_CHARS = 1000
    const val DEFAULT_STYLE_PREFIX_RATIO = 0.35f

    /**
     * Splits text on top-level commas/newlines while keeping `weight::...::` blocks and nested
     * `(...)`, `[...]`, `{...}` groups completely intact.
     */
    fun splitTopLevelTags(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val parts = ArrayList<String>()
        var start = 0
        var weighted = false
        var paren = 0
        var bracket = 0
        var brace = 0
        var index = 0
        while (index < text.length) {
            if (text.startsWith("::", index)) {
                if (!weighted) {
                    if (isWeightOpenerBefore(text, index) && text.indexOf("::", index + 2) >= 0) {
                        weighted = true
                    }
                } else {
                    weighted = false
                }
                index += 2
                continue
            }
            val ch = text[index]
            when (ch) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
            }
            val atTopLevel = !weighted && paren == 0 && bracket == 0 && brace == 0
            if (atTopLevel && (ch == ',' || ch == '，' || ch == '\n' || ch == '\r')) {
                val segment = text.substring(start, index).trim()
                if (segment.isNotEmpty()) parts += segment
                start = index + 1
            }
            index++
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) parts += tail
        return parts
    }

    /**
     * Soft-caps a style/artist prefix at [maxChars] by dropping whole top-level tags from the tail.
     * Never slices inside `::...::` weight blocks or brackets; returns `(trimmedText, droppedCount)`.
     */
    fun trimStylePrefix(prefix: String, maxChars: Int): Pair<String, Int> {
        val tags = splitTopLevelTags(prefix)
        if (tags.isEmpty()) return "" to 0
        val cap = maxChars.coerceAtLeast(0)
        if (cap == 0) return "" to tags.size
        val joined = tags.joinToString(", ")
        if (joined.length <= cap) return joined to 0
        val kept = tags.toMutableList()
        var dropped = 0
        while (kept.size > 1 && kept.joinToString(", ").length > cap) {
            kept.removeAt(kept.lastIndex)
            dropped++
        }
        return kept.joinToString(", ") to dropped
    }

    fun budget(input: PromptBudgetInput): PromptBudgetResult {
        val maxChars = input.maxChars.coerceAtLeast(1)
        val styleRatio = input.stylePrefixRatio.coerceIn(0f, 1f)
        val styleSoftCap = (maxChars * styleRatio).toInt().coerceAtLeast(0)

        val exactStyle = input.p2StylePrefix.trim()
        var styleTags: MutableList<String>
        var trimmedStyle = 0
        if (input.preserveExactStylePrefix) {
            styleTags = if (exactStyle.isEmpty()) mutableListOf() else mutableListOf(exactStyle)
        } else {
            val rawStyle = splitTopLevelTags(exactStyle)
            val (cappedStyle, dropped) = trimStylePrefix(exactStyle, styleSoftCap)
            styleTags = splitTopLevelTags(cappedStyle).toMutableList()
            trimmedStyle = if (rawStyle.isEmpty()) 0 else dropped
        }

        val styleSeen = if (input.preserveExactStylePrefix) {
            splitTopLevelTags(exactStyle).mapTo(HashSet()) { it.lowercase() }
        } else {
            styleTags.mapTo(HashSet()) { it.lowercase() }
        }
        val seen = HashSet(styleSeen)
        val p0Tags = dedupeKeepingOrder(splitTopLevelTags(input.p0Core), seen).toMutableList()
        val p1Tags = dedupeKeepingOrder(splitTopLevelTags(input.p1CharacterDna), seen).toMutableList()
        val p3All = dedupeKeepingOrder(splitTopLevelTags(input.p3SecondaryEnvironment), seen)

        var trimmedDna = 0
        var trimmedCore = 0

        fun totalLength(env: List<String> = emptyList()): Int {
            val segments = ArrayList<String>(4)
            if (styleTags.isNotEmpty()) segments += formatStyle(styleTags, input.preserveExactStylePrefix, exactStyle)
            if (p0Tags.isNotEmpty()) segments += p0Tags.joinToString(", ")
            if (p1Tags.isNotEmpty()) segments += p1Tags.joinToString(", ")
            if (env.isNotEmpty()) segments += env.joinToString(", ")
            return segments.joinToString(", ").length
        }

        // First shrink P2 further (if not exempted) when P2 + P0 + P1 exceeds total budget.
        if (!input.preserveExactStylePrefix) {
            while (styleTags.isNotEmpty() && totalLength() > maxChars) {
                styleTags.removeAt(styleTags.lastIndex)
                trimmedStyle++
            }
        }
        // Next shrink P1 from tail only if mandatory P0 + remaining style still overflow.
        while (p1Tags.isNotEmpty() && totalLength() > maxChars) {
            p1Tags.removeAt(p1Tags.lastIndex)
            trimmedDna++
        }
        // Finally, if even P0 overflows alone (or with exempted style), drop whole tail tags cleanly.
        while (p0Tags.size > 1 && totalLength() > maxChars) {
            p0Tags.removeAt(p0Tags.lastIndex)
            trimmedCore++
        }

        // Pack P3 secondary environment tags strictly in order into remaining budget.
        val p3Kept = ArrayList<String>()
        var trimmedEnv = 0
        val remainingCheck = totalLength()
        if (remainingCheck < maxChars) {
            for (tag in p3All) {
                val candidate = p3Kept + tag
                if (totalLength(candidate) <= maxChars) {
                    p3Kept += tag
                } else {
                    trimmedEnv++
                }
            }
        } else {
            trimmedEnv = p3All.size
        }

        val finalStyle = formatStyle(styleTags, input.preserveExactStylePrefix, exactStyle)
        val finalCore = p0Tags.joinToString(", ")
        val finalDna = p1Tags.joinToString(", ")
        val finalEnv = p3Kept.joinToString(", ")
        val combined = listOf(finalStyle, finalCore, finalDna, finalEnv)
            .filter(String::isNotBlank)
            .joinToString(", ")

        return PromptBudgetResult(
            prompt = combined,
            stylePrefix = finalStyle,
            core = finalCore,
            characterDna = finalDna,
            environment = finalEnv,
            trimmedStyleTags = trimmedStyle,
            trimmedDnaTags = trimmedDna,
            trimmedEnvironmentTags = trimmedEnv,
            trimmedCoreTags = trimmedCore,
            bypassedStyleRewrite = input.preserveExactStylePrefix
        )
    }

    private fun formatStyle(
        styleTags: List<String>,
        preserveExact: Boolean,
        originalExact: String
    ): String = when {
        styleTags.isEmpty() -> ""
        preserveExact -> originalExact
        else -> styleTags.joinToString(", ")
    }

    private fun dedupeKeepingOrder(tags: List<String>, seen: MutableSet<String>): List<String> {
        val out = ArrayList<String>(tags.size)
        for (tag in tags) {
            val clean = tag.trim()
            if (clean.isEmpty()) continue
            if (seen.add(clean.lowercase())) out += clean
        }
        return out
    }

    private fun isWeightOpenerBefore(text: String, colonIdx: Int): Boolean {
        var start = colonIdx
        while (start > 0 && (text[start - 1].isDigit() || text[start - 1] == '.' || text[start - 1] == '-')) {
            start--
        }
        if (start == colonIdx) return false
        val num = text.substring(start, colonIdx)
        if (!WEIGHT_NUMBER_REGEX.matches(num)) return false
        return start == 0 || text[start - 1] in OPENER_BOUNDARIES
    }

    private val WEIGHT_NUMBER_REGEX = Regex("""^-?\d+(?:\.\d+)?$""")
    private val OPENER_BOUNDARIES = charArrayOf(' ', '\t', '\n', '\r', ',', '，', ';')
}
