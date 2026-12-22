package com.mozhi.reader.feature.reader.render

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import com.mozhi.reader.feature.reader.engine.ArtPlaceholderState
import com.mozhi.reader.feature.reader.engine.COLLAPSED_ART_WIRE_KEY
import com.mozhi.reader.feature.reader.engine.defaultLabel

/**
 * 纸墨风内联占位卡绘制器：用于正文段落间的「正在规划此幕 / 正在绘制此幕 / 失败点击重试」
 * 以及「折叠模式」的单行轻胶囊条。使用低饱和度描边与底色，与当前阅读主题协调，不喧宾夺主。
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
        if (kind == COLLAPSED_ART_WIRE_KEY) {
            drawCollapsedPill(canvas, destination, altText, pageStyle, ellipsize)
            return
        }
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

    private fun drawCollapsedPill(
        canvas: Canvas,
        destination: RectF,
        altText: String,
        pageStyle: ReaderPageStyle,
        ellipsize: (String, TextPaint, Float) -> String
    ) {
        val radius = destination.height() / 2f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pageStyle.mutedColor
            alpha = if (pageStyle.isDark) 34 else 20
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (pageStyle.tipSizePx * 0.06f).coerceAtLeast(1f)
            color = pageStyle.mutedColor
            alpha = if (pageStyle.isDark) 82 else 64
        }
        canvas.drawRoundRect(destination, radius, radius, bgPaint)
        canvas.drawRoundRect(destination, radius, radius, borderPaint)

        val padX = (destination.height() * 0.42f).coerceAtLeast(16f)
        val iconSize = (destination.height() * 0.42f).coerceIn(18f, 28f)
        val iconLeft = destination.left + padX
        val iconTop = destination.centerY() - iconSize / 2f
        val iconRect = RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
        val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (iconSize * 0.09f).coerceAtLeast(1.4f)
            color = pageStyle.accentColor
            alpha = 215
        }
        canvas.drawRoundRect(iconRect, 4f, 4f, iconPaint)
        val dotR = iconSize * 0.11f
        val fillIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pageStyle.accentColor; alpha = 215 }
        canvas.drawCircle(iconLeft + iconSize * 0.32f, iconTop + iconSize * 0.34f, dotR, fillIcon)
        val hill = android.graphics.Path().apply {
            moveTo(iconLeft + iconSize * 0.16f, iconTop + iconSize * 0.78f)
            lineTo(iconLeft + iconSize * 0.48f, iconTop + iconSize * 0.48f)
            lineTo(iconLeft + iconSize * 0.70f, iconTop + iconSize * 0.68f)
            lineTo(iconLeft + iconSize * 0.84f, iconTop + iconSize * 0.56f)
            lineTo(iconLeft + iconSize * 0.88f, iconTop + iconSize * 0.78f)
            close()
        }
        canvas.drawPath(hill, fillIcon)

        val chevronPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = (pageStyle.tipSizePx * 1.15f).coerceAtLeast(20f)
            color = pageStyle.mutedColor
            typeface = pageStyle.typeface
            textAlign = Paint.Align.RIGHT
        }
        val chevronX = destination.right - padX
        val centerY = destination.centerY()
        val chevronBaseline = centerY - (chevronPaint.ascent() + chevronPaint.descent()) / 2f
        canvas.drawText("›", chevronX, chevronBaseline, chevronPaint)

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = (pageStyle.tipSizePx * 0.96f).coerceAtLeast(17f)
            color = pageStyle.textColor
            alpha = 210
            typeface = pageStyle.typeface
            textAlign = Paint.Align.LEFT
        }
        val textLeft = iconRect.right + iconSize * 0.48f
        val maxTextW = (chevronX - textLeft - 24f).coerceAtLeast(24f)
        val display = ellipsize(altText.trim(), textPaint, maxTextW)
        val textBaseline = centerY - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(display, textLeft, textBaseline, textPaint)
    }
}
