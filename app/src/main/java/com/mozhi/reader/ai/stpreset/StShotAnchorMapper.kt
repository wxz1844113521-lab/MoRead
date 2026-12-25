package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.stpreset.StImageReplyParser.StParsedImage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Maps parsed ST image replies to anchor passages inside the already-read chapter body, and turns
 * those passages into [ProposedShot] candidates for the illustration session.
 */
object StShotAnchorMapper {

    private const val MIN_ANCHOR_EXPANSION_CHARS = 6
    private const val MAX_EXPANDED_ANCHOR_CHARS = 80
    private const val SUMMARY_BOUNDARY_CHARS = "。！？!?；;，,、.…：:—\n\r \t　\"”」』）)"

    data class StMappedShot(
        val image: StParsedImage,
        val passage: SelectedPassage
    )

    data class StMappedBatch(
        val shots: List<StMappedShot>,
        val lastStart: Int
    )

    /**
     * Resolves each image's `<regex>` anchor against `chapterBody.substring(0, readableEnd)`.
     *
     * The anchor is first matched literally (`indexOf`); repeated anchors advance to the next
     * occurrence. If the literal text is absent it is tried once as a regular expression; an
     * illegal regex is ignored. With [flexible] = false (the default) anything still unresolved
     * aborts with [IllegalArgumentException] — matches are never silently dropped or clamped.
     *
     * With [flexible] = true the mapper additionally filters unsafe nested-quantifier regexes and
     * falls back in order to punctuation/whitespace-normalized matching, ordered sliding-window
     * similarity scoring, and finally a uniform paragraph-range distribution. Every returned
     * passage always satisfies `0 <= startOffset < endOffset <= readableEnd` and
     * `text == chapterBody.substring(startOffset, endOffset)`.
     */
    fun map(
        chapterBody: String,
        chapterIndex: Int,
        readableEnd: Int,
        images: List<StParsedImage>,
        stableAnchor: String = "",
        flexible: Boolean = false
    ): List<StMappedShot> = mapWithCursor(
        chapterBody, chapterIndex, readableEnd, images, stableAnchor, flexible
    ).shots

    fun mapWithCursor(
        chapterBody: String,
        chapterIndex: Int,
        readableEnd: Int,
        images: List<StParsedImage>,
        stableAnchor: String = "",
        flexible: Boolean = false,
        initialLastStart: Int = -1,
        streamingOrder: Boolean = false
    ): StMappedBatch {
        require(chapterIndex >= 0) { "章节序号必须 >= 0" }
        require(readableEnd in 0..chapterBody.length) {
            "readableEnd 必须在 0..${chapterBody.length} 范围内"
        }
        require(initialLastStart in -1 until readableEnd) { "initialLastStart 超出已读范围" }
        if (images.isEmpty()) {
            throw IllegalArgumentException("待映射的图片列表为空")
        }

        val prefix = chapterBody.substring(0, readableEnd)
        val normalizedPrefix = if (flexible) normalizeWithMap(prefix) else null
        var lastStart = initialLastStart
        val mapped = images.mapIndexed { index, image ->
            val n = image.order + 1
            val literal = image.regex

            val strict = resolveStrictRange(prefix, literal, lastStart, allowAnyRegex = !flexible)
            val (start, end) = when {
                strict != null -> strict
                flexible -> resolveFlexibleRange(
                    prefix, normalizedPrefix!!, literal, lastStart, index, images.size, streamingOrder
                ) ?: throw IllegalArgumentException(
                    "第 $n 张图的插入锚点未在正文已读范围内找到：" + literal.take(40)
                )
                else -> throw IllegalArgumentException(
                    "第 $n 张图的插入锚点未在正文已读范围内找到：" + literal.take(40)
                )
            }
            if (!flexible && (end > readableEnd || end > chapterBody.length)) {
                throw IllegalArgumentException("第 $n 张图的锚点超出已读范围")
            }
            require(start in 0 until end && end <= readableEnd && end <= chapterBody.length) {
                "第 $n 张图的锚点范围无效"
            }

            val matchedStart = start
            // Degenerate matches (e.g. a single character) expand to the surrounding sentence/paragraph.
            val floor = if (matchedStart > lastStart) lastStart + 1 else 0
            val (expandedStart, expandedEnd) = expandShortAnchor(prefix, start, end, floor, readableEnd)
            lastStart = matchedStart
            val text = chapterBody.substring(expandedStart, expandedEnd)
            val passage = SelectedPassage(
                id = "st-img-${image.order}",
                chapterIndex = chapterIndex,
                startOffset = expandedStart,
                endOffset = expandedEnd,
                text = text,
                stableAnchor = stableAnchor
            )
            StMappedShot(image, passage)
        }
        return StMappedBatch(mapped, lastStart)
    }

    private fun resolveStrictRange(
        prefix: String,
        literal: String,
        lastStart: Int,
        allowAnyRegex: Boolean
    ): Pair<Int, Int>? {
        val literalStart = prefix.indexOf(literal, lastStart + 1)
        if (literalStart >= 0) return literalStart to (literalStart + literal.length)
        if (literal.isBlank()) return null
        if (!allowAnyRegex && !isSafeRegex(literal)) return null
        val startIndex = (lastStart + 1).coerceIn(0, prefix.length)
        val match = try { Regex(literal).find(prefix, startIndex) } catch (_: Throwable) { null } ?: return null
        val start = match.range.first
        val end = match.range.last + 1
        return if (start < end) start to end else null
    }

    private fun resolveFlexibleRange(
        prefix: String,
        normalizedPrefix: NormalizedText,
        literal: String,
        lastStart: Int,
        imageIndex: Int,
        totalImages: Int,
        streamingOrder: Boolean
    ): Pair<Int, Int>? {
        val normalizedAnchor = normalizeWithMap(literal)
        if (normalizedAnchor.text.isNotEmpty()) {
            findNormalizedMatch(prefix, normalizedPrefix, normalizedAnchor.text, lastStart)?.let { return it }
            findSimilarWindow(prefix, normalizedPrefix, normalizedAnchor.text, lastStart)?.let { return it }
        }
        if (streamingOrder) return findNextParagraphRange(prefix, lastStart)
        return findUniformParagraphRange(prefix, lastStart, imageIndex, totalImages)
    }

    private fun findNextParagraphRange(prefix: String, lastStart: Int): Pair<Int, Int>? {
        var first = (lastStart + 1).coerceAtLeast(0)
        while (first < prefix.length && prefix[first].isWhitespace()) first++
        if (first >= prefix.length) return null
        val lastExclusive = prefix.indexOfLast { !it.isWhitespace() } + 1
        val spans = paragraphSpans(prefix, first, lastExclusive)
        val chosen = spans.firstOrNull { it.second > first } ?: (first to lastExclusive)
        val rangeStart = max(chosen.first, first).coerceAtMost(chosen.second - 1)
        return validRange(prefix, rangeStart, min(chosen.second, rangeStart + 80))
    }

    private fun findNormalizedMatch(
        prefix: String,
        source: NormalizedText,
        anchor: String,
        lastStart: Int
    ): Pair<Int, Int>? {
        if (source.text.length < anchor.length) return null
        val from = source.lowerBound(lastStart + 1)
        val found = source.text.indexOf(anchor, from)
        if (found < 0) return null
        val start = source.starts[found]
        val end = source.ends[found + anchor.length - 1]
        return validRange(prefix, start, end)
    }

    /**
     * Sliding-window bigram similarity in the normalized text. Candidates are searched only after
     * the previous anchor so image order keeps advancing; a small distance penalty breaks ties in
     * favor of the earliest admissible passage.
     */
    private fun findSimilarWindow(
        prefix: String,
        source: NormalizedText,
        anchor: String,
        lastStart: Int
    ): Pair<Int, Int>? {
        val text = source.text
        val anchorLength = anchor.length
        if (anchorLength < 2 || text.length < 2) return null
        val anchorBigrams = HashSet<Int>()
        for (i in 0 until anchorLength - 1) {
            anchorBigrams += bigramKey(anchor[i], anchor[i + 1])
        }
        if (anchorBigrams.isEmpty()) return null
        val textBigrams = IntArray(text.length - 1) { i -> bigramKey(text[i], text[i + 1]) }
        val from = source.lowerBound(lastStart + 1)
        var bestScore = 0f
        var bestStart = -1
        var bestLength = 0
        val lengths = intArrayOf(anchorLength, anchorLength - 1, anchorLength + 1)
        for (candidateLength in lengths) {
            if (candidateLength < 2 || candidateLength > text.length) continue
            val lastCandidateStart = text.length - candidateLength
            if (lastCandidateStart < from) continue
            for (start in from..lastCandidateStart) {
                var common = 0
                val windowBigramCount = candidateLength - 1
                for (j in start until start + windowBigramCount) {
                    if (textBigrams[j] in anchorBigrams) common++
                }
                val similarity = (2f * common) / (anchorBigrams.size + windowBigramCount).toFloat()
                val distancePenalty = 0.03f * (start - from).toFloat() / text.length
                val score = similarity - distancePenalty
                if (score > bestScore) {
                    bestScore = score
                    bestStart = start
                    bestLength = candidateLength
                }
            }
        }
        if (bestStart < 0 || bestScore < 0.5f) return null
        val start = source.starts[bestStart]
        val end = source.ends[bestStart + bestLength - 1]
        return validRange(prefix, start, end)
    }

    private fun findUniformParagraphRange(
        prefix: String,
        lastStart: Int,
        imageIndex: Int,
        totalImages: Int
    ): Pair<Int, Int>? {
        val first = prefix.indexOfFirst { !it.isWhitespace() }
        if (first < 0) return null
        val lastExclusive = prefix.indexOfLast { !it.isWhitespace() } + 1
        if (lastExclusive <= first) return null
        val spans = paragraphSpans(prefix, first, lastExclusive)
        val target = first + ((imageIndex + 0.5f) / totalImages.coerceAtLeast(1) * (lastExclusive - first)).toInt()
        val chosen = spans.minByOrNull { span -> abs((span.first + span.second) / 2 - target) } ?: (first to lastExclusive)
        val desiredLength = ((lastExclusive - first) / (totalImages.coerceAtLeast(1) * 2)).coerceIn(12, 120)
        var start = (target - desiredLength / 2).coerceIn(chosen.first, chosen.second - 1)
        if (start <= lastStart) {
            val next = max(lastStart + 1, chosen.first)
            if (next < chosen.second && next < lastExclusive) start = next
        }
        var end = min(chosen.second, start + desiredLength)
        if (end <= start) end = min(lastExclusive, start + 1)
        if (end <= start) return null
        return validRange(prefix, start, end) ?: validRange(prefix, first, lastExclusive)
    }

    private fun paragraphSpans(text: String, first: Int, lastExclusive: Int): List<Pair<Int, Int>> {
        val spans = ArrayList<Pair<Int, Int>>()
        var spanStart = -1
        var i = first
        while (i < lastExclusive) {
            val c = text[i]
            val boundary = c == '\n' || c == '\r' || c == '。' || c == '！' || c == '？' ||
                c == '!' || c == '?' || c == '；' || c == ';'
            if (boundary) {
                if (spanStart >= 0 && i > spanStart) spans += spanStart to i
                spanStart = -1
            } else if (!c.isWhitespace() && spanStart < 0) {
                spanStart = i
            } else if (c.isWhitespace() && spanStart >= 0 && i > spanStart) {
                spans += spanStart to i
                spanStart = -1
            }
            i++
        }
        if (spanStart >= 0 && lastExclusive > spanStart) spans += spanStart to lastExclusive
        return if (spans.isEmpty()) listOf(first to lastExclusive) else spans
    }

    /**
     * Expands an anchor shorter than [MIN_ANCHOR_EXPANSION_CHARS] to its containing sentence/paragraph,
     * stopping at line breaks or sentence punctuation and capping around [MAX_EXPANDED_ANCHOR_CHARS].
     */
    internal fun expandShortAnchor(prefix: String, start: Int, end: Int, floor: Int = 0,
        ceiling: Int = prefix.length): Pair<Int, Int> {
        val length = end - start
        if (length >= MIN_ANCHOR_EXPANSION_CHARS) return start to end
        val lowerBound = floor.coerceIn(0, start)
        val upperBound = ceiling.coerceIn(end, prefix.length)
        var left = start
        while (left > lowerBound && !isSentenceStop(prefix[left - 1])) left--
        var right = end
        while (right < upperBound) {
            val current = prefix[right]
            right++
            if (isSentenceStop(current)) break
        }
        if (right - left > MAX_EXPANDED_ANCHOR_CHARS) {
            val leftRoom = start - left
            val leftExtra = min(leftRoom, (MAX_EXPANDED_ANCHOR_CHARS - length) / 2)
            var newLeft = start - leftExtra
            var newRight = min(right, newLeft + MAX_EXPANDED_ANCHOR_CHARS)
            if (newRight < end) {
                newRight = end
                newLeft = max(left, newRight - MAX_EXPANDED_ANCHOR_CHARS)
            }
            left = newLeft
            right = newRight
        }
        return validRange(prefix, left, right) ?: (start to end)
    }

    private fun isSentenceStop(c: Char): Boolean = c == '。' || c == '！' || c == '？' || c == '!' ||
        c == '?' || c == '；' || c == ';' || c == '\n' || c == '\r'

    /**
     * Truncates a summary to at most [maxChars] UTF-16 chars, preferring the nearest punctuation or
     * whitespace boundary and appending an ellipsis so words are not sliced in half.
     */
    fun truncateSummary(text: String, maxChars: Int): String {
        if (maxChars <= 0) return ""
        if (text.length <= maxChars) return text
        if (maxChars == 1) return "…"
        val contentLimit = maxChars - 1
        var boundary = -1
        for (index in (contentLimit - 1) downTo 0) {
            if (text[index] in SUMMARY_BOUNDARY_CHARS) {
                boundary = index
                break
            }
        }
        var end = if (boundary >= 0 && boundary + 1 >= contentLimit / 2) boundary + 1 else contentLimit
        if (end > 0 && end < text.length && text[end - 1].isHighSurrogate()) end--
        return text.substring(0, end).trimEnd() + "…"
    }

    private fun validRange(prefix: String, start: Int, end: Int): Pair<Int, Int>? {
        if (start < 0 || end <= start || end > prefix.length) return null
        return start to end
    }

    private fun bigramKey(first: Char, second: Char): Int = (first.code shl 16) or second.code

    private data class NormalizedText(
        val text: String,
        val starts: IntArray,
        val ends: IntArray
    ) {
        /** First normalized character whose original offset starts at or after [offset]. */
        fun lowerBound(offset: Int): Int {
            var low = 0
            var high = starts.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (starts[mid] < offset) low = mid + 1 else high = mid
            }
            return low
        }
    }

    private fun normalizeWithMap(source: String): NormalizedText {
        val builder = StringBuilder(source.length)
        val starts = ArrayList<Int>(source.length)
        val ends = ArrayList<Int>(source.length)
        var i = 0
        while (i < source.length) {
            val codePoint = source.codePointAt(i)
            val count = Character.charCount(codePoint)
            if (!isRemovableForNormalization(codePoint)) {
                val appendedAt = builder.length
                builder.appendCodePoint(codePoint)
                for (k in appendedAt until builder.length) {
                    starts += i
                    ends += i + count
                }
            }
            i += count
        }
        return NormalizedText(builder.toString(), starts.toIntArray(), ends.toIntArray())
    }

    private fun isRemovableForNormalization(codePoint: Int): Boolean {
        if (Character.isWhitespace(codePoint)) return true
        return when (Character.getType(codePoint)) {
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt() -> true
            else -> false
        }
    }

    /** Rejects obviously dangerous nested quantifiers and backreferences before running regex. */
    internal fun isSafeRegex(pattern: String): Boolean {
        if (pattern.isBlank() || pattern.length > 200) return false
        if (Regex("""\\[1-9]""").containsMatchIn(pattern)) return false
        val groupHasQuantifier = ArrayDeque<Boolean>()
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\\' -> i += 2
                c == '[' -> {
                    i++
                    while (i < pattern.length && pattern[i] != ']') {
                        if (pattern[i] == '\\') i++
                        i++
                    }
                    i++
                }
                c == '(' -> {
                    groupHasQuantifier.addLast(false)
                    i++
                    if (i < pattern.length && pattern[i] == '?') {
                        i++
                        while (i < pattern.length && pattern[i] in ":=!<") i++
                    }
                }
                c == ')' -> {
                    val hadQuantifier = groupHasQuantifier.removeLastOrNull() ?: false
                    i++
                    val quantified = i < pattern.length &&
                        (pattern[i] == '*' || pattern[i] == '+' || pattern[i] == '?' || pattern[i] == '{')
                    if (hadQuantifier && quantified) return false
                    if (hadQuantifier || quantified) {
                        if (groupHasQuantifier.isNotEmpty()) {
                            groupHasQuantifier[groupHasQuantifier.lastIndex] = true
                        }
                    }
                }
                c == '*' || c == '+' || c == '?' || c == '{' -> {
                    if (groupHasQuantifier.isNotEmpty()) {
                        groupHasQuantifier[groupHasQuantifier.lastIndex] = true
                    }
                    i++
                }
                else -> i++
            }
        }
        return true
    }

    /**
     * Converts mapped shots into proposal candidates. `summary` prefers `<title_styled>` and falls
     * back to the anchor regex (truncated to 120 chars at a punctuation/word boundary with an ellipsis);
     * framing and character keys are left empty rather than fabricated.
     */
    fun proposedShots(
        mapped: List<StMappedShot>,
        @Suppress("UNUSED_PARAMETER") maxCharactersPerShot: Int = 6
    ): List<ProposedShot> {
        return mapped.map { mappedShot ->
            val image = mappedShot.image
            val summaryBase = image.titleStyled.ifBlank { image.regex }
            ProposedShot(
                passageIds = listOf(mappedShot.passage.id),
                summary = truncateSummary(summaryBase, 120),
                suggestedFraming = "",
                characterKeys = emptyList()
            )
        }
    }
}
