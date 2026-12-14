package com.mozhi.reader.feature.reader.stage

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.mozhi.reader.core.stage.StageSpeaker
import com.mozhi.reader.ui.theme.MoReadSpacing

internal val LocalStageAdvance = staticCompositionLocalOf<() -> Unit> { {} }

/** 名牌：一方小印加称呼；称呼是原文此处的写法。主角在右侧时印在名字右边。 */
@Composable
internal fun StageNameTag(
    speaker: StageSpeaker,
    knownName: Boolean,
    palette: StagePalette,
    fonts: StageFonts,
    stamp: Boolean,
    mirrored: Boolean = false,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = LocalStageAdvance.current
) {
    val color = when {
        speaker.unknown -> palette.inkSoft
        speaker.isProtagonist -> palette.accent
        else -> palette.roleColor(speaker.label)
    }
    val portrait = LocalStagePortraits.current[speaker.label].takeUnless { speaker.unknown }
    val edit = LocalStageCharacterEdit.current
    Row(modifier.testTag("stage-character-${speaker.label}")
        .combinedClickable(onClick = onTap, onLongClick = { edit(speaker.label) }), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start) {
        val seal: @Composable () -> Unit = {
            val stampSeal: @Composable (Dp) -> Unit = { size ->
                StageSeal(
                    text = if (speaker.unknown) "?" else sealText(speaker.label, knownName),
                    color = color,
                    paper = palette.background,
                    fonts = fonts,
                    size = size,
                    stamp = stamp,
                    key = speaker.label,
                    outline = speaker.unknown
                )
            }
            // 有定妆图的人物：小像为主，印缩小压在角上；没有的仍是一方印。
            if (portrait != null) {
                StagePortraitMedallion(portrait, color, palette.background, key = speaker.label, animate = stamp) { stampSeal(14.dp) }
            } else stampSeal(19.dp)
        }
        if (!mirrored) {
            seal()
            Spacer(Modifier.width(MoReadSpacing.xs + 3.dp))
        }
        Text(
            speaker.label,
            color = color,
            fontFamily = fonts.body,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.12.em,
            maxLines = 1
        )
        if (mirrored) {
            Spacer(Modifier.width(MoReadSpacing.xs + 3.dp))
            seal()
        }
    }
}
