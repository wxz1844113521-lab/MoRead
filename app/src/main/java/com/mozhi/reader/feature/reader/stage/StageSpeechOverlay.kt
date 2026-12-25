package com.mozhi.reader.feature.reader.stage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import kotlinx.coroutines.delay

/** Auto-dim delay for the Stage translucent speech bar when idle. */
internal const val STAGE_SPEECH_BAR_HIDE_MILLIS = 3_000L

/** View state rendered by [StageSpeechOverlay]. */
@Immutable
internal data class StageSpeechOverlayModel(
    val speakerLabel: String,
    val voiceLabel: String,
    val statusLabel: String,
    val isWorking: Boolean = false,
    val isPlaying: Boolean = false,
    val isFollowActive: Boolean = false,
    val versionTag: String? = null,
    val canAdjustVoice: Boolean = true,
    val stateToken: String = ""
)

/**
 * Translucent ink-wash floating bar anchored above the Stage bottom toolbar.
 * Shows current speaker, bound voice, synthesis/playback state, and a crisp single-line
 * action row: Tune / Voice / Follow / Stop (or Cancel).
 * Gently fades after 3s of inactivity and restores on touch without obstructing reading.
 */
@Composable
internal fun StageSpeechOverlay(
    visible: Boolean,
    model: StageSpeechOverlayModel,
    palette: StagePalette,
    fonts: StageFonts,
    onTune: () -> Unit,
    onChangeVoice: () -> Unit,
    onToggleFollow: () -> Unit,
    onStopOrCancel: () -> Unit,
    modifier: Modifier = Modifier,
    autoDim: Boolean = true,
    speakNarrationButtons: Boolean = false,
    onToggleSpeakScope: (() -> Unit)? = null
) {
    var dimmed by remember { mutableStateOf(false) }
    var touchTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(visible, model.stateToken, model.statusLabel, model.isWorking, model.isFollowActive, touchTick, autoDim) {
        dimmed = false
        if (visible && autoDim && !model.isWorking) {
            delay(STAGE_SPEECH_BAR_HIDE_MILLIS)
            dimmed = true
        }
    }
    val barAlpha by animateFloatAsState(
        targetValue = if (dimmed && !model.isWorking) 0.28f else 1f,
        animationSpec = tween(durationMillis = 360),
        label = "stage-speech-overlay-alpha"
    )
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 2 },
        exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 2 },
        modifier = modifier
    ) {
        StageSpeechOverlayCard(
            model = model,
            palette = palette,
            fonts = fonts,
            onTouch = {
                dimmed = false
                touchTick++
            },
            onTune = {
                dimmed = false
                touchTick++
                onTune()
            },
            onChangeVoice = {
                dimmed = false
                touchTick++
                onChangeVoice()
            },
            onToggleFollow = {
                dimmed = false
                touchTick++
                onToggleFollow()
            },
            onStopOrCancel = {
                dimmed = false
                touchTick++
                onStopOrCancel()
            },
            speakNarrationButtons = speakNarrationButtons,
            onToggleSpeakScope = onToggleSpeakScope?.let { toggle ->
                {
                    dimmed = false
                    touchTick++
                    toggle()
                }
            },
            modifier = Modifier.alpha(barAlpha)
        )
    }
}

/** Stateless ink-wash card body (also rendered directly in light/dark UI preview tests). */
@Composable
internal fun StageSpeechOverlayCard(
    model: StageSpeechOverlayModel,
    palette: StagePalette,
    fonts: StageFonts,
    onTouch: () -> Unit = {},
    onTune: () -> Unit = {},
    onChangeVoice: () -> Unit = {},
    onToggleFollow: () -> Unit = {},
    onStopOrCancel: () -> Unit = {},
    modifier: Modifier = Modifier,
    speakNarrationButtons: Boolean = false,
    onToggleSpeakScope: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(18.dp)
    val surfaceColor = palette.slip.copy(alpha = if (palette.isDark) 0.88f else 0.92f)
    val borderColor = palette.inkFaint.copy(alpha = if (palette.isDark) 0.34f else 0.30f)
    val stopLabel = stringResource(
        if (model.isWorking && !model.isPlaying) R.string.stage_speech_cancel else R.string.stage_speech_stop
    )
    Surface(
        shape = shape,
        color = surfaceColor,
        contentColor = palette.ink,
        border = BorderStroke(0.6.dp, borderColor),
        shadowElevation = 0.dp,
        modifier = modifier
            .widthIn(max = 368.dp)
            .fillMaxWidth()
            .testTag("stage-speech-overlay")
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTouch
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            // Top status line: speaker · bound voice on the left, optional version + state on the right.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (model.isWorking) {
                    CircularProgressIndicator(
                        color = palette.accent,
                        strokeWidth = 1.6.dp,
                        modifier = Modifier.size(13.dp)
                    )
                } else {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (model.isPlaying || model.isFollowActive) palette.accent else palette.inkFaint)
                    )
                }
                Spacer(Modifier.width(8.dp))
                val identity = buildString {
                    append(model.speakerLabel)
                    if (model.voiceLabel.isNotBlank()) {
                        append(" · ")
                        append(model.voiceLabel)
                    }
                }
                Text(
                    text = identity,
                    color = palette.ink,
                    fontFamily = fonts.body,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.04.em,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!model.versionTag.isNullOrBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = model.versionTag,
                        color = palette.accent,
                        fontFamily = fonts.body,
                        fontSize = 10.sp,
                        letterSpacing = 0.06.em,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accentSoft)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                if (onToggleSpeakScope != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (speakNarrationButtons) R.string.v141_stage_speak_mode_short_all
                            else R.string.v141_stage_speak_mode_short_dialogue
                        ),
                        color = palette.accent,
                        fontFamily = fonts.body,
                        fontSize = 10.sp,
                        letterSpacing = 0.04.em,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accentSoft)
                            .clickable(onClick = onToggleSpeakScope)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("stage-speech-scope-toggle")
                    )
                }
                if (model.statusLabel.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = model.statusLabel,
                        color = if (model.isWorking || model.isPlaying) palette.accent else palette.inkSoft,
                        fontFamily = fonts.body,
                        fontSize = 11.sp,
                        letterSpacing = 0.04.em,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            HorizontalDivider(thickness = 0.5.dp, color = palette.inkFaint.copy(alpha = 0.18f))
            Spacer(Modifier.height(3.dp))
            // Single-line action row: Tune / Voice / Follow / Stop(Cancel)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OverlayActionChip(
                    label = stringResource(R.string.stage_speech_tune),
                    palette = palette,
                    fonts = fonts,
                    enabled = model.canAdjustVoice,
                    highlighted = false,
                    tag = "stage-speech-tune",
                    onClick = onTune
                )
                OverlayActionChip(
                    label = stringResource(R.string.stage_speech_change_voice),
                    palette = palette,
                    fonts = fonts,
                    enabled = model.canAdjustVoice,
                    highlighted = false,
                    tag = "stage-speech-voice",
                    onClick = onChangeVoice
                )
                OverlayActionChip(
                    label = stringResource(
                        if (model.isFollowActive) R.string.stage_speech_follow_on
                        else R.string.stage_speech_follow
                    ),
                    palette = palette,
                    fonts = fonts,
                    enabled = true,
                    highlighted = model.isFollowActive,
                    tag = "stage-speech-follow",
                    onClick = onToggleFollow
                )
                OverlayActionChip(
                    label = stopLabel,
                    palette = palette,
                    fonts = fonts,
                    enabled = true,
                    highlighted = true,
                    tag = "stage-speech-stop",
                    onClick = onStopOrCancel
                )
            }
        }
    }
}

@Composable
private fun OverlayActionChip(
    label: String,
    palette: StagePalette,
    fonts: StageFonts,
    enabled: Boolean,
    highlighted: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val color = when {
        !enabled -> palette.inkFaint.copy(alpha = 0.55f)
        highlighted -> palette.accent
        else -> palette.inkSoft
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlighted && enabled) palette.accentSoft else palette.background.copy(alpha = 0f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = color,
            fontFamily = fonts.body,
            fontSize = 12.sp,
            fontWeight = if (highlighted && enabled) FontWeight.SemiBold else FontWeight.Normal,
            letterSpacing = 0.06.em,
            maxLines = 1,
            softWrap = false
        )
    }
}
