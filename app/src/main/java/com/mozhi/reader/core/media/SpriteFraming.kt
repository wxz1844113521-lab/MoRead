package com.mozhi.reader.core.media

/** Display-only framing adapted from CicaTavern spriteFrame (AGPL-3.0). Never writes an asset. */
object SpriteFraming {
    data class Frame(val x: Int, val y: Int, val width: Int, val height: Int)

    fun stageFrame(pixels: IntArray, width: Int, height: Int): Frame {
        require(width > 0 && height > 0 && pixels.size == width * height)
        var left = width
        var right = -1
        var top = height
        var bottom = -1
        for (y in 0 until height) for (x in 0 until width) if (pixels[y * width + x] ushr 24 >= 16) {
            left = minOf(left, x); right = maxOf(right, x)
            top = minOf(top, y); bottom = maxOf(bottom, y)
        }
        if (right < left) return Frame(0, 0, width, height)
        val figureHeight = bottom - top + 1
        val figureWidth = right - left + 1
        // An opaque source means cutout was rejected: do not crop a photograph/background as a figure.
        if (left == 0 && top == 0 && right == width - 1 && bottom == height - 1) return Frame(0, 0, width, height)
        var headWidth = 0
        for (y in top until (top + (figureHeight * .1f).toInt().coerceAtLeast(1))) {
            var first = -1
            var last = -1
            for (x in left..right) if (pixels[y * width + x] ushr 24 > 128) {
                if (first < 0) first = x
                last = x
            }
            if (first >= 0) headWidth = maxOf(headWidth, last - first + 1)
        }
        val framedHeight = if (headWidth > 0 && headWidth.toFloat() / figureHeight < .145f)
            (figureHeight * .58f).toInt().coerceAtLeast(1) else figureHeight
        return Frame(left, top, figureWidth, framedHeight)
    }
}
