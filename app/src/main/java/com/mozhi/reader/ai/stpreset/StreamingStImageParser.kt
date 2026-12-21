package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.illustrationv2.StreamingMultiShotParser

/**
 * Streaming parser for SillyTavern `<images><image>...</image></images>` replies.
 * Invokes [onImageClosed] immediately when each complete `<image>...</image>` block closes,
 * allowing downstream consumers to anchor, expand placeholders and begin drawing shot #1
 * before later shots finish generating.
 */
class StreamingStImageParser(
    private val maxImages: Int = StImageReplyParser.MAX_IMAGES,
    private val onImageClosed: (StImageReplyParser.StParsedImage, List<String>) -> Unit
) {
    private val rawBuffer = StringBuilder()
    private var nextOrder = 0
    private var finished = false

    private val delegate = StreamingMultiShotParser { block ->
        if (nextOrder >= maxImages) return@StreamingMultiShotParser
        val parsed = runCatching {
            StImageReplyParser.parseSingleImageBlock(nextOrder, block)
        }.getOrNull() ?: return@StreamingMultiShotParser
        nextOrder++
        onImageClosed(parsed.first, parsed.second)
    }

    val closedImageCount: Int get() = nextOrder

    fun feed(delta: String) {
        if (finished || delta.isEmpty()) return
        rawBuffer.append(delta)
        delegate.feed(delta)
    }

    fun finish() {
        if (finished) return
        finished = true
        delegate.finish()
    }

    fun rawText(): String = rawBuffer.toString()

    fun extractLedger(): String = StImageReplyParser.extractLedger(
        com.mozhi.reader.ai.client.ThinkingBlockStripper.strip(rawBuffer.toString())
    )
}
