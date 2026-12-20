package com.mozhi.reader.feature.reader

import com.mozhi.reader.feature.reader.engine.ChapterStrip
import kotlin.math.abs

/**
 * 滚动模式下视口顶部行与行内微偏移快照。
 * 当当前章因新插图落位/占位替换发生重排且条带总高度变化时，
 * 用它在新条带里重算 [anchorY]，避免视口上方插图把正在阅读的文字顶跳。
 */
internal data class ScrollTopAnchor(
    val chapterIndex: Int,
    val charOffset: Int,
    val linePixelOffset: Float
)

internal fun captureScrollTopAnchor(
    chapterIndex: Int,
    strip: ChapterStrip,
    anchorY: Float
): ScrollTopAnchor {
    val charOffset = strip.charOffsetAt(anchorY)
    val lineTopY = strip.stripYOf(charOffset)
    return ScrollTopAnchor(
        chapterIndex = chapterIndex,
        charOffset = charOffset,
        linePixelOffset = (anchorY - lineTopY).coerceAtLeast(0f)
    )
}

internal fun reanchorAnchorY(
    anchor: ScrollTopAnchor,
    newStrip: ChapterStrip,
    maxAnchor: Float
): Float = (newStrip.stripYOf(anchor.charOffset) + anchor.linePixelOffset).coerceIn(0f, maxAnchor)

internal fun shouldPreserveScrollAnchor(
    oldHeight: Float,
    newHeight: Float,
    oldAnchorY: Float = 0f,
    newAnchorY: Float = 0f
): Boolean = abs(newHeight - oldHeight) > SCROLL_REANCHOR_HEIGHT_EPSILON ||
    abs(newAnchorY - oldAnchorY) > SCROLL_REANCHOR_HEIGHT_EPSILON

internal const val SCROLL_REANCHOR_HEIGHT_EPSILON = 0.5f
