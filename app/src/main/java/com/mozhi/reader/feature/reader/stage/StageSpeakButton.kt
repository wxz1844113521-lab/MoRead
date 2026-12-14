package com.mozhi.reader.feature.reader.stage

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import kotlin.math.sin

/** 五根声波占的可见宽度：贴着句尾，不抢对白的字。 */
private val SpeakButtonSize = 24.dp
/** 声波旁保留 40dp 点击区；文字排版只为图标留紧凑宽度。 */
private val SpeakButtonTouchSize = 40.dp
private val SpeakBarWidth = 2.4.dp

/**
 * 对白气泡上的「读这一句」键：五根细声波，平时是淡墨；正在读这一句时染朱砂并错峰起伏。
 * 与点句浮条不同，它贴在气泡上，读者指到哪句就能读哪句。
 */
@Composable
internal fun StageSpeakButton(
    speaking: Boolean,
    palette: StagePalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // 只有正在读的这一句才跑无限动画；整页几十个气泡静止时不空转。
    val breath = if (speaking) {
        val transition = rememberInfiniteTransition(label = "stage-speak")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(760), RepeatMode.Reverse),
            label = "stage-speak-breath"
        )
        value
    } else 0f
    val label = stringResource(if (speaking) R.string.stage_speak_stop else R.string.stage_speak_sentence)
    Box(
        modifier = modifier
            .size(SpeakButtonTouchSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(SpeakButtonSize)) {
            // 墨夜里的淡墨只适合装饰，缩小后几乎不可辨认；静止时也用正文次级色。
            val tint = if (speaking) palette.accent else palette.ink
            val w = SpeakBarWidth.toPx()
            val gap = size.width * 0.17f
            val mid = size.width / 2f
            val cy = size.height / 2f
            // 五根竖条：中间最高、两侧渐矮；朗读时按相位错开起伏，像一小段正在走的声音。
            val heights = if (speaking) {
                listOf(
                    0.18f + 0.10f * sin(breath * 6.4f),
                    0.34f + 0.14f * sin(breath * 6.4f + 1.1f),
                    0.56f - 0.10f * sin(breath * 6.4f + 0.4f),
                    0.32f + 0.12f * sin(breath * 6.4f + 2.2f),
                    0.16f + 0.08f * sin(breath * 6.4f + 3.0f)
                )
            } else listOf(0.18f, 0.32f, 0.50f, 0.30f, 0.16f)
            heights.forEachIndexed { i, ratio ->
                val x = mid + (i - 2) * gap
                val half = size.height * ratio / 2f
                drawLine(
                    color = tint,
                    start = Offset(x, cy - half),
                    end = Offset(x, cy + half),
                    strokeWidth = w,
                    cap = StrokeCap.Round
                )
            }
            if (speaking) {
                // 极淡的一圈呼吸波纹，只用来提示「这一句正在响」，不画厚底。
                drawCircle(
                    color = palette.accent.copy(alpha = 0.14f + 0.10f * breath),
                    radius = size.width * 0.44f,
                    center = Offset(mid, cy),
                    style = Stroke(0.9.dp.toPx())
                )
            }
        }
    }
}

/** 正在读的是哪一句：舞台里只允许一句同时发声，换句就停上一句。 */
internal fun stageSpeakingKey(speaker: String?, text: String): String =
    (speaker.orEmpty()) + "\u0000" + text
