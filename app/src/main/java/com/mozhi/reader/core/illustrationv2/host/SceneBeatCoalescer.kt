package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.SelectedPassage

/**
 * CicaTavern 式「视觉幕（Scene Beat）」合并器。
 *
 * 连续几段描写同一时间、同一地点、同一场交互与情绪高光时，应合并为 1 个完整高光视觉幕，
 * 而不是把同一幕切碎成多张高度雷同的碎片镜头。本模块为纯逻辑，不依赖 Android 或模型调用。
 */
internal fun coalesceAdjacentBeats(
    body: String,
    selectedFragmentIndexes: List<Int>,
    fragments: List<IntRange>,
    maxMergedChars: Int = 900,
    requireParagraphGap: Boolean = false
): List<IntRange> = coalesceAdjacentBeatsImpl(body, selectedFragmentIndexes, fragments, maxMergedChars, requireParagraphGap)

internal fun coalesceSelectedPassages(
    body: String,
    passages: List<SelectedPassage>,
    maxMergedChars: Int = 900
): List<SelectedPassage> = coalesceSelectedPassagesImpl(body, passages, maxMergedChars)

/** 兼容对象限定的调用方式，与同名顶层纯函数行为完全一致。 */
internal object SceneBeatCoalescer {
    fun coalesceAdjacentBeats(
        body: String,
        selectedFragmentIndexes: List<Int>,
        fragments: List<IntRange>,
        maxMergedChars: Int = 900,
        requireParagraphGap: Boolean = false
    ): List<IntRange> = coalesceAdjacentBeatsImpl(body, selectedFragmentIndexes, fragments, maxMergedChars, requireParagraphGap)

    fun coalesceSelectedPassages(
        body: String,
        passages: List<SelectedPassage>,
        maxMergedChars: Int = 900
    ): List<SelectedPassage> = coalesceSelectedPassagesImpl(body, passages, maxMergedChars)
}

private fun coalesceAdjacentBeatsImpl(
    body: String,
    selectedFragmentIndexes: List<Int>,
    fragments: List<IntRange>,
    maxMergedChars: Int,
    requireParagraphGap: Boolean
): List<IntRange> {
    if (fragments.isEmpty() || selectedFragmentIndexes.isEmpty()) return emptyList()
    val ordered = selectedFragmentIndexes.filter { it in fragments.indices }.distinct().sorted()
    if (ordered.isEmpty()) return emptyList()
    val result = mutableListOf<IntRange>()
    var currentStart = fragments[ordered.first()].first
    var currentEnd = fragments[ordered.first()].last
    var currentLastFragmentIndex = ordered.first()
    var currentIsSeparator = fragmentHasSceneSeparator(body, fragments[ordered.first()])
    for (fragmentIndex in ordered.drop(1)) {
        val previousRange = fragments[currentLastFragmentIndex]
        val nextRange = fragments[fragmentIndex]
        val nextIsSeparator = fragmentHasSceneSeparator(body, nextRange)
        val mergedLength = nextRange.last - currentStart + 1
        val canMerge = fragmentIndex == currentLastFragmentIndex + 1 &&
            !currentIsSeparator &&
            !nextIsSeparator &&
            mergedLength in 1..maxMergedChars &&
            !fragmentStartsWithSceneJump(body, nextRange) &&
            canBridgeSceneGap(body, previousRange, nextRange, requireParagraphGap)
        if (canMerge) {
            currentEnd = maxOf(currentEnd, nextRange.last)
            currentLastFragmentIndex = fragmentIndex
        } else {
            result += currentStart..currentEnd
            currentStart = nextRange.first
            currentEnd = nextRange.last
            currentLastFragmentIndex = fragmentIndex
            currentIsSeparator = nextIsSeparator
        }
    }
    result += currentStart..currentEnd
    return result
}

private fun coalesceSelectedPassagesImpl(
    body: String,
    passages: List<SelectedPassage>,
    maxMergedChars: Int
): List<SelectedPassage> {
    if (passages.isEmpty()) return emptyList()
    val ordered = passages.sortedBy { it.startOffset }
    val result = mutableListOf<SelectedPassage>()
    var current = ordered.first()
    var currentIsSeparator = hasSceneSeparatorLine(current.text)
    for (next in ordered.drop(1)) {
        val merged = tryMergePassages(body, current, next, currentIsSeparator, maxMergedChars)
        if (merged != null) {
            current = merged
        } else {
            result += current
            current = next
            currentIsSeparator = hasSceneSeparatorLine(next.text)
        }
    }
    result += current
    return result
}

private fun tryMergePassages(
    body: String,
    current: SelectedPassage,
    next: SelectedPassage,
    currentIsSeparator: Boolean,
    maxMergedChars: Int
): SelectedPassage? {
    if (currentIsSeparator || current.chapterIndex != next.chapterIndex) return null
    if (current.startOffset < 0 || current.endOffset > body.length || next.endOffset > body.length) return null
    if (next.startOffset < current.endOffset || next.endOffset <= next.startOffset) return null
    if (hasSceneSeparatorLine(next.text) || startsWithSceneJump(next.text)) return null
    val gap = body.substring(current.endOffset, next.startOffset)
    if (!isBridgeableGap(gap, requireParagraphGap = false)) return null
    val mergedLength = next.endOffset - current.startOffset
    if (mergedLength !in 1..maxMergedChars) return null
    return current.copy(
        endOffset = next.endOffset,
        text = body.substring(current.startOffset, next.endOffset),
        stableAnchor = ""
    )
}

private fun canBridgeSceneGap(
    body: String,
    previous: IntRange,
    next: IntRange,
    requireParagraphGap: Boolean
): Boolean {
    val gapStart = previous.last + 1
    val gapEnd = next.first
    if (gapStart < 0 || gapEnd < gapStart || gapEnd > body.length) return false
    return isBridgeableGap(body.substring(gapStart, gapEnd), requireParagraphGap)
}

private fun isBridgeableGap(gap: String, requireParagraphGap: Boolean): Boolean {
    if (hasSceneSeparatorLine(gap)) return false
    if (gap.any { !it.isWhitespace() }) return false
    val breaks = countLineBreaks(gap)
    if (requireParagraphGap && breaks < 1) return false
    return breaks < 3
}

private fun fragmentHasSceneSeparator(body: String, range: IntRange): Boolean =
    hasSceneSeparatorLine(fragmentText(body, range))

private fun fragmentStartsWithSceneJump(body: String, range: IntRange): Boolean =
    startsWithSceneJump(fragmentText(body, range))

private fun fragmentText(body: String, range: IntRange): String {
    if (range.first < 0 || range.last >= body.length || range.first > range.last) return ""
    return body.substring(range.first, range.last + 1)
}

private fun startsWithSceneJump(text: String): Boolean =
    SCENE_JUMP_MARKER.containsMatchIn(text.trimStart())

private fun hasSceneSeparatorLine(text: String): Boolean =
    text.lineSequence().any(::isSceneSeparatorLine)

private fun isSceneSeparatorLine(line: String): Boolean {
    val compact = line.filterNot { it.isWhitespace() }
    if (compact.length < 3) return false
    val first = compact.first()
    if (SEPARATOR_CHARS.indexOf(first) < 0) return false
    return compact.all { it == first }
}

private const val SEPARATOR_CHARS = "*=-—–_~＿＝－＊"

private fun countLineBreaks(text: String): Int {
    var count = 0
    var index = 0
    while (index < text.length) {
        when (text[index]) {
            '\r' -> {
                count++
                if (index + 1 < text.length && text[index + 1] == '\n') index++
            }
            '\n', '\u2028', '\u2029' -> count++
        }
        index++
    }
    return count
}

private val SCENE_JUMP_MARKER = Regex(
    "^(?:" +
        "次日|翌日|隔天|隔日|第二天|头一天|当晚|当天夜里|当天晚上|" +
        "与此同时|同一时刻|同一时间|另一边|另一头|另一侧|在另一边|在另一头|在另一侧|在另一座|而在另一边|而在另一头|" +
        "镜头一转|画面一转|场景一转|场景切换|" +
        "场景\\s*[0-9零〇一二三四五六七八九十百]+(?:[。：:.、，,\\-—\\s]|$)|" +
        "第[0-9零〇一二三四五六七八九十百千万两]+(?:天|日|夜|晚|年|个月|月|周|星期|个小时|小时|分钟)|" +
        "[0-9零〇一二三四五六七八九十百千万两数几]+(?:天|日|夜|年|个月|小时|分钟|周|星期)(?:之)?后|" +
        "清晨|黎明|拂晓|黄昏|傍晚|入夜|深夜|午夜|凌晨" +
        ")"
)