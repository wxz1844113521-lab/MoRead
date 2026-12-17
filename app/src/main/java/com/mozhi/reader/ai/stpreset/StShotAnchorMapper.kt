package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.stpreset.StImageReplyParser.StParsedImage

/**
 * Maps parsed ST image replies to anchor passages inside the already-read chapter body, and turns
 * those passages into [ProposedShot] candidates for the illustration session.
 */
object StShotAnchorMapper {

    data class StMappedShot(
        val image: StParsedImage,
        val passage: SelectedPassage
    )

    /**
     * Resolves each image's `<regex>` anchor against `chapterBody.substring(0, readableEnd)`.
     *
     * The anchor is first matched literally (`indexOf`); repeated anchors advance to the next
     * occurrence. If the literal text is absent it is tried once as a regular expression; an
     * illegal regex is ignored. Anything still unresolved aborts with [IllegalArgumentException] —
     * matches are never silently dropped or clamped to the read boundary.
     */
    fun map(
        chapterBody: String,
        chapterIndex: Int,
        readableEnd: Int,
        images: List<StParsedImage>,
        stableAnchor: String = ""
    ): List<StMappedShot> {
        require(chapterIndex >= 0) { "章节序号必须 >= 0" }
        require(readableEnd in 0..chapterBody.length) {
            "readableEnd 必须在 0..${chapterBody.length} 范围内"
        }
        if (images.isEmpty()) {
            throw IllegalArgumentException("待映射的图片列表为空")
        }

        val prefix = chapterBody.substring(0, readableEnd)
        var lastStart = -1
        return images.map { image ->
            val n = image.order + 1
            val literal = image.regex

            var start = prefix.indexOf(literal, lastStart + 1)
            var end = if (start >= 0) start + literal.length else -1

            if (start < 0) {
                val match = try { Regex(literal).find(prefix) } catch (_: Throwable) { null }
                if (match != null && match.range.first < match.range.last + 1) {
                    start = match.range.first
                    end = match.range.last + 1
                }
            }

            if (start < 0) {
                throw IllegalArgumentException(
                    "第 $n 张图的插入锚点未在正文已读范围内找到：" + literal.take(40)
                )
            }
            if (end > readableEnd || end > chapterBody.length) {
                throw IllegalArgumentException("第 $n 张图的锚点超出已读范围")
            }

            lastStart = start
            val text = chapterBody.substring(start, end)
            val passage = SelectedPassage(
                id = "st-img-${image.order}",
                chapterIndex = chapterIndex,
                startOffset = start,
                endOffset = end,
                text = text,
                stableAnchor = stableAnchor
            )
            StMappedShot(image, passage)
        }
    }

    /**
     * Converts mapped shots into proposal candidates. `summary` prefers `<title_styled>` and falls
     * back to the anchor regex (truncated to 120 chars); framing and character keys are left empty
     * rather than fabricated.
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
                summary = summaryBase.take(120),
                suggestedFraming = "",
                characterKeys = emptyList()
            )
        }
    }
}
