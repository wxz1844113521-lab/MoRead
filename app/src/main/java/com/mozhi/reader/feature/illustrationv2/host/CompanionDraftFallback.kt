package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.SelectedPassage

/** Upper bound for a companion fallback passage so a single paragraph cannot blow past the quick-select window. */
internal const val COMPANION_FALLBACK_MAX_CHARS = 240

private const val COMPANION_FALLBACK_MIN_CLAUSE = 4
private const val COMPANION_FALLBACK_MAX_PROBE = 20
private const val COMPANION_FALLBACK_WINDOW_BEFORE_MATCH = 16
private val COMPANION_QUOTE_PATTERN =
    Regex("“([^”]{2,})”|「([^」]{2,})」|『([^』]{2,})』|\"([^\"]{2,})\"|‘([^’]{2,})’")
private val COMPANION_CLAUSE_SPLIT =
    Regex("[\\s\\p{Z}，,。.！!？?；;：:、…—\\-（）()《》\\[\\]【】]+")

/**
 * Builds a valid [SelectedPassage] for a companion "illustrate this scene" request that carries only
 * an edit hint (a scene quote or a rewritten description) and no reader-selected passages.
 *
 * Prefers the chapter paragraph containing the most specific snippet of [hint]; when the hint was
 * rewritten and nothing matches, anchors safely to the first non-empty paragraph. Offsets always
 * satisfy the host validation contract: `0 <= startOffset < endOffset <= chapterBody.length`,
 * `chapterBody.substring(startOffset, endOffset) == text`, and no surrogate pair is split.
 */
internal fun resolveFallbackDraftFromChapter(chapterIndex: Int, chapterBody: String, hint: String): SelectedPassage? {
    if (chapterBody.isBlank() || hint.isBlank()) return null
    val span = findHintParagraphSpan(chapterBody, hint) ?: firstParagraphSpan(chapterBody) ?: return null
    val text = chapterBody.substring(span.first, span.second)
    if (text.isBlank()) return null
    return SelectedPassage(
        id = "companion-hint-$chapterIndex-${span.first}",
        chapterIndex = chapterIndex,
        startOffset = span.first,
        endOffset = span.second,
        text = text,
        stableAnchor = ""
    )
}

/** Decision for one incoming request: resolved drafts, normalized hint and a hint deferred until the chapter loads. */
internal data class CompanionAcceptPlan(
    val drafts: List<SelectedPassage>,
    val hint: String?,
    val pendingHint: String?
)

/**
 * Applies the companion fallback rule for [NovelAiIllustrationViewModel.accept]:
 * an empty-passage request with a hint on an empty draft list either resolves immediately from the
 * loaded chapter body, or defers via [CompanionAcceptPlan.pendingHint] until `refresh()` loads it.
 */
internal fun planCompanionAccept(
    currentDrafts: List<SelectedPassage>,
    chapterBody: String?,
    chapterIndex: Int,
    rawHint: String?,
    incoming: List<SelectedPassage>
): CompanionAcceptPlan {
    val hint = rawHint?.trim()?.takeIf { it.isNotEmpty() }
    if (incoming.isNotEmpty() || hint == null || currentDrafts.isNotEmpty()) {
        return CompanionAcceptPlan(incoming, hint, null)
    }
    val fallback = resolveFallbackDraftFromChapter(chapterIndex, chapterBody.orEmpty(), hint)
    return if (fallback != null) CompanionAcceptPlan(listOf(fallback), hint, null)
    else CompanionAcceptPlan(incoming, hint, hint)
}

private fun findHintParagraphSpan(body: String, hint: String): Pair<Int, Int>? {
    var bestIndex = -1
    var bestLength = 0
    for (probe in hintProbes(hint)) {
        val index = body.indexOf(probe)
        if (index < 0) continue
        if (probe.length > bestLength || (probe.length == bestLength && (bestIndex < 0 || index < bestIndex))) {
            bestLength = probe.length
            bestIndex = index
        }
    }
    if (bestIndex < 0) return null
    return paragraphSpanAround(body, bestIndex, bestIndex + bestLength)
}

private fun hintProbes(hint: String): List<String> {
    val probes = LinkedHashSet<String>()
    COMPANION_QUOTE_PATTERN.findAll(hint).forEach { match ->
        val quoted = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        addProbe(probes, quoted, minLength = 2)
        if (quoted.length > COMPANION_FALLBACK_MAX_PROBE) {
            addProbe(probes, quoted.take(COMPANION_FALLBACK_MAX_PROBE))
            addProbe(probes, quoted.takeLast(COMPANION_FALLBACK_MAX_PROBE))
        }
    }
    hint.split(COMPANION_CLAUSE_SPLIT).forEach { raw ->
        val clause = raw.trim()
        if (clause.length < COMPANION_FALLBACK_MIN_CLAUSE) return@forEach
        addProbe(probes, clause.take(COMPANION_FALLBACK_MAX_PROBE))
        if (clause.length > COMPANION_FALLBACK_MAX_PROBE) {
            addProbe(probes, clause.takeLast(COMPANION_FALLBACK_MAX_PROBE))
        }
    }
    return probes.toList()
}

private fun addProbe(probes: MutableSet<String>, value: String, minLength: Int = COMPANION_FALLBACK_MIN_CLAUSE) {
    if (value.length >= minLength) probes += value
}

/** Expands a matched range to its enclosing paragraph, capping very long paragraphs around the match. */
private fun paragraphSpanAround(body: String, matchStart: Int, matchEnd: Int): Pair<Int, Int>? {
    var start = matchStart.coerceIn(0, body.length)
    while (start > 0 && body[start - 1] != '\n' && body[start - 1] != '\r') start--
    var end = matchEnd.coerceIn(start, body.length)
    while (end < body.length && body[end] != '\n' && body[end] != '\r') end++
    start = trimLeadingWhitespace(body, start, end)
    end = trimTrailingWhitespace(body, start, end)
    if (end <= start) return null
    if (end - start <= COMPANION_FALLBACK_MAX_CHARS) return safeSpan(body, start, end)
    val windowStart = (matchStart - COMPANION_FALLBACK_WINDOW_BEFORE_MATCH)
        .coerceAtLeast(start).coerceAtMost(end - COMPANION_FALLBACK_MAX_CHARS)
    val windowEnd = (windowStart + COMPANION_FALLBACK_MAX_CHARS).coerceAtMost(end)
    return safeSpan(body, windowStart, windowEnd)
}

private fun firstParagraphSpan(body: String): Pair<Int, Int>? {
    val start = body.indexOfFirst { !it.isWhitespace() }
    if (start < 0) return null
    var end = start
    while (end < body.length && body[end] != '\n' && body[end] != '\r') end++
    end = trimTrailingWhitespace(body, start, end)
    if (end - start > COMPANION_FALLBACK_MAX_CHARS) end = start + COMPANION_FALLBACK_MAX_CHARS
    return safeSpan(body, start, end)
}

private fun trimLeadingWhitespace(body: String, start: Int, end: Int): Int {
    var index = start.coerceIn(0, body.length)
    while (index < end && body[index].isWhitespace()) index++
    return index
}

private fun trimTrailingWhitespace(body: String, start: Int, end: Int): Int {
    var index = end.coerceIn(start, body.length)
    while (index > start && body[index - 1].isWhitespace()) index--
    return index
}

private fun safeSpan(body: String, rawStart: Int, rawEnd: Int): Pair<Int, Int>? {
    var start = rawStart.coerceIn(0, body.length)
    var end = rawEnd.coerceIn(start, body.length)
    if (start in 1 until body.length && body[start].isLowSurrogate() && body[start - 1].isHighSurrogate()) start--
    if (end in 1 until body.length && body[end].isLowSurrogate() && body[end - 1].isHighSurrogate()) end--
    if (end <= start) return null
    return start to end
}