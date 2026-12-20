package com.mozhi.reader.feature.reader.render

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import com.mozhi.reader.feature.reader.engine.ArtPlaceholderState
import com.mozhi.reader.feature.reader.engine.defaultLabel

/**
 * 纸墨风内联占位卡绘制器：用于正文段落间的「正在规划此幕 / 正在绘制此幕 / 失败点击重试」。
 * 使用低饱和度描边与底色，与当前阅读主题协调，不喧宾夺主。
 */
internal object InlineArtPlaceholderPainter {
    private const val CORNER_RADIUS = 14f
    private const val ERROR_ACCENT = 0xFFB84A39.toInt()
    private const val UNKNOWN_ACCENT = 0xFFB58124.toInt()

    fun draw(
        canvas: Canvas,
        destination: RectF,
        altText: String,
        kind: String,
        pageStyle: ReaderPageStyle,
        ellipsize: (String, TextPaint, Float) -> String
    ) {
        val state = ArtPlaceholderState.fromWireKey(kind) ?: ArtPlaceholderState.PLANNING
        val accent = when (state) {
            ArtPlaceholderState.FAILED -> ERROR_ACCENT
            ArtPlaceholderState.UNKNOWN -> UNKNOWN_ACCENT
            else -> pageStyle.accentColor
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (state == ArtPlaceholderState.FAILED) ERROR_ACCENT else pageStyle.mutedColor
            alpha = if (pageStyle.isDark) 28 else if (state == ArtPlaceholderState.FAILED) 20 else 18
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (pageStyle.tipSizePx * 0.08f).coerceAtLeast(1.2f)
            color = accent
            alpha = if (state == ArtPlaceholderState.FAILED) 140 else 86
            if (state != ArtPlaceholderState.FAILED) {
                pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f)
            }
        }
        canvas.drawRoundRect(destination, CORNER_RADIUS, CORNER_RADIUS, bgPaint)
        canvas.drawRoundRect(destination, CORNER_RADIUS, CORNER_RADIUS, borderPaint)

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = (pageStyle.tipSizePx * 1.02f).coerceAtLeast(18f)
            color = if (state == ArtPlaceholderState.FAILED) ERROR_ACCENT else pageStyle.mutedColor
            typeface = pageStyle.typeface
            textAlign = Paint.Align.CENTER
        }
        val label = altText.ifBlank { state.defaultLabel() }
        val maxTextWidth = (destination.width() - 56f).coerceAtLeast(24f)
        val display = ellipsize(label, textPaint, maxTextWidth)
        val textWidth = textPaint.measureText(display)
        val centerY = destination.centerY()
        val baseline = centerY - (textPaint.ascent() + textPaint.descent()) / 2f

        val dotRadius = (pageStyle.tipSizePx * 0.24f).coerceIn(4f, 7f)
        val dotGap = dotRadius * 2.2f
        val dotCenterX = destination.centerX() - textWidth / 2f - dotGap
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            alpha = if (state == ArtPlaceholderState.PLANNING) 150 else 220
        }
        if (dotCenterX > destination.left + dotRadius + 10f) {
            canvas.drawCircle(dotCenterX, centerY, dotRadius, dotPaint)
            canvas.drawText(display, destination.centerX() + dotGap * 0.35f, baseline, textPaint)
        } else {
            canvas.drawText(display, destination.centerX(), baseline, textPaint)
        }
    }
}
