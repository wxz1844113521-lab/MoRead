package com.mozhi.reader.ai.illustrationv2

/** One contiguous, paragraph-aligned slice of a chapter that can be planned independently. */
data class ChapterFloor(
    val index: Int,
    val startOffset: Int,
    val endOffset: Int,
    val text: String
) {
    /** Stable resume key for [ChapterFloorSplitter.split]'s `completedFloorKeys`. */
    val key: String get() = keyOf(index, startOffset, endOffset)

    companion object {
        fun keyOf(index: Int, startOffset: Int, endOffset: Int): String =
            "floor-$index-$startOffset-$endOffset"
    }
}

/**
 * Splits an over-long chapter into paragraph-bounded floors. Every floor keeps
 * `text == body.substring(startOffset, endOffset)`; boundaries prefer newline breaks, then sentence
 * punctuation, and only hard-wrap a single sentence when it alone exceeds `maxFloorChars`.
 */
object ChapterFloorSplitter {
    const val DEFAULT_MAX_FLOOR_CHARS = 4_000

    fun split(
        body: String,
        maxFloorChars: Int = DEFAULT_MAX_FLOOR_CHARS,
        completedFloorKeys: Set<String> = emptySet(),
        readableEnd: Int = body.length
    ): List<ChapterFloor> {
        require(maxFloorChars > 0) { "maxFloorChars 必须大于 0" }
        require(readableEnd in 0..body.length) { "readableEnd 超出正文范围" }
        if (readableEnd == 0) return emptyList()
        val ranges = splitRanges(body, readableEnd, maxFloorChars)
        return ranges.mapIndexed { index, range ->
            ChapterFloor(index, range.first, range.second, body.substring(range.first, range.second))
        }.filterNot { it.key in completedFloorKeys }
    }

    private fun splitRanges(body: String, endOffset: Int, maxFloorChars: Int): List<Pair<Int, Int>> {
        if (endOffset <= maxFloorChars) return listOf(0 to endOffset)
        val units = paragraphUnits(body, endOffset, maxFloorChars)
        val floors = ArrayList<Pair<Int, Int>>()
        var floorStart = 0
        var cursorEnd = 0
        for (unit in units) {
            if (cursorEnd > floorStart && unit.second - floorStart > maxFloorChars) {
                floors += floorStart to cursorEnd
                floorStart = unit.first
            }
            cursorEnd = unit.second
        }
        if (cursorEnd > floorStart) floors += floorStart to cursorEnd
        return if (floors.isEmpty()) listOf(0 to endOffset) else floors
    }

    /** Splits [start, end) into contiguous units no longer than [maxChars]. */
    private fun paragraphUnits(body: String, endOffset: Int, maxChars: Int): List<Pair<Int, Int>> {
        val units = ArrayList<Pair<Int, Int>>()
        var paragraphStart = 0
        var index = 0
        while (index < endOffset) {
            val c = body[index]
            if (c == '\n' || c == '\r') {
                var next = index + 1
                while (next < endOffset && (body[next] == '\n' || body[next] == '\r')) next++
                appendSentenceUnits(body, paragraphStart, next, maxChars, units)
                paragraphStart = next
                index = next
            } else {
                index++
            }
        }
        if (paragraphStart < endOffset) {
            appendSentenceUnits(body, paragraphStart, endOffset, maxChars, units)
        }
        return units
    }

    private fun appendSentenceUnits(
        body: String,
        start: Int,
        end: Int,
        maxChars: Int,
        out: MutableList<Pair<Int, Int>>
    ) {
        if (end - start <= maxChars) {
            out += start to end
            return
        }
        var sentenceStart = start
        var index = start
        while (index < end) {
            val c = body[index]
            if (isSentenceBoundary(body, index, end)) {
                var next = index + 1
                while (next < end && isRepeatedBoundary(body[next], c)) next++
                while (next < end && body[next] in CLOSING_MARKS) next++
                addBoundedUnit(body, sentenceStart, next, maxChars, out)
                sentenceStart = next
                index = next
            } else {
                index++
            }
        }
        if (sentenceStart < end) addBoundedUnit(body, sentenceStart, end, maxChars, out)
    }

    private fun addBoundedUnit(
        body: String,
        start: Int,
        end: Int,
        maxChars: Int,
        out: MutableList<Pair<Int, Int>>
    ) {
        if (end - start <= maxChars) {
            out += start to end
            return
        }
        var position = start
        while (position < end) {
            var next = position
            var length = 0
            while (next < end) {
                val codePoint = body.codePointAt(next)
                val count = Character.charCount(codePoint)
                if (length + count > maxChars && next > position) break
                next += count
                length += count
            }
            if (next == position) next = minOf(end, position + maxChars)
            out += position to next
            position = next
        }
    }

    private fun isSentenceBoundary(body: String, index: Int, end: Int): Boolean {
        val c = body[index]
        if (c in "。！？!?；;…") return true
        return c == '.' && (index + 1 >= end || body[index + 1].isWhitespace())
    }

    private fun isRepeatedBoundary(c: Char, boundary: Char): Boolean =
        c == boundary && (c == '…' || c == '.' || c == '!' || c == '?' || c == '！' || c == '？')

    private const val CLOSING_MARKS = "\"'”’」』》）)】]"
}