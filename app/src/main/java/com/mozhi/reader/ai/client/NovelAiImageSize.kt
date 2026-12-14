package com.mozhi.reader.ai.client

/**
 * NovelAI 要求宽高为 64 的倍数；单边上限 2048，且总面积不得超过 1536x2048。
 * 非法输入回落竖版 832x1216；超出面积时等比缩小后再对齐。
 */
internal fun parseNovelAiSize(size: String, maxPixelArea: Long): Pair<Int, Int> {
    val parts = size.lowercase().split('x', '×')
    val width = parts.getOrNull(0)?.trim()?.toIntOrNull()
    val height = parts.getOrNull(1)?.trim()?.toIntOrNull()
    if (width == null || height == null || width <= 0 || height <= 0) return 832 to 1216
    if (maxPixelArea <= NovelAiImageClient.FREE_TIER_MAX_PIXEL_AREA) {
        if (width == 1536 && height == 1024) return 1216 to 832
        if (width == 1024 && height == 1536) return 832 to 1216
    }
    fun align(value: Int): Int = (value / 64 * 64).coerceIn(64, 2048)
    var w = align(width)
    var h = align(height)
    while (w.toLong() * h > maxPixelArea) {
        val scale = kotlin.math.sqrt(maxPixelArea.toDouble() / (w.toLong() * h)).toFloat() * 0.99f
        val nextW = align((w * scale).toInt())
        val nextH = align((h * scale).toInt())
        if (nextW == w && nextH == h) break
        w = nextW
        h = nextH
    }
    return w to h
}
