package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.ui.theme.isDarkTheme

/**
 * Refined frameless bottom scrim dialogue area:
 * - No heavy card shell or thick pill wall.
 * - Restrained nameplate (speaker + faint emotion/version note; light "Narrator" for narration).
 * - Stratified body text: calm narration, warm highlighted quoted dialogue.
 * - Strictly single-line action row: 5-bar waveform speak + Tune / Auto / Hide on left, Prev / Next on right.
 */
@Composable
internal fun VnDialogueBox(
    beat: NovelVnBeat,
    visibleText: String,
    textRevealed: Boolean,
    currentIndex: Int,
    total: Int,
    hasNextChapter: Boolean,
    hasPrevChapter: Boolean,
    autoPlay: Boolean,
    onToggleAutoPlay: () -> Unit,
    onSpeak: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onHideDialogue: () -> Unit,
    textSize: Float,
    textMaxHeight: Dp,
    modifier: Modifier = Modifier,
    isSpeaking: Boolean = false,
    versionLabel: String? = null,
    onTune: (() -> Unit)? = null
) {
    val scroll = rememberScrollState()
    LaunchedEffect(beat.index, beat.charStart) { scroll.scrollTo(0) }
    LaunchedEffect(visibleText, scroll.maxValue) { if (!textRevealed) scroll.scrollTo(scroll.maxValue) }

    val dark = isDarkTheme()
    val isNarration = beat.speaker.isNullOrBlank()
    val accent = remember(beat.speaker, dark) { vnSpeakerAccent(beat.speaker, dark) }
    val controlAccent = if (dark) VnSage else VnCeladonInk
    val narrationInk = if (dark) Color(0xFFD2DAD5) else Color(0xFF36332E)
    val dialogueInk = if (dark) Color(0xFFF3EEE3) else Color(0xFF1E1B17)
    val quoteInk = if (isNarration) {
        if (dark) Color(0xFFEBD9B8) else Color(0xFF9E3F29)
    } else {
        accent
    }
    val narratorLabelInk = if (dark) Color(0xFFAAB8B3) else Color(0xFF5E6A65)
    val metaInk = if (dark) Color.White.copy(alpha = 0.56f) else Color(0xFF5A5348).copy(alpha = 0.86f)
    val counterInk = if (dark) Color.White.copy(alpha = 0.42f) else Color(0xFF665E52).copy(alpha = 0.80f)
    val hairlineInk = if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF1E1B17).copy(alpha = 0.12f)
    val rowDividerInk = if (dark) Color.White.copy(alpha = 0.22f) else Color(0xFF1E1B17).copy(alpha = 0.18f)
    val actionMutedInk = if (dark) Color.White.copy(alpha = 0.72f) else Color(0xFF3A352E).copy(alpha = 0.84f)
    val chevronEnabledInk = if (dark) Color.White.copy(alpha = 0.80f) else Color(0xFF1E1B17).copy(alpha = 0.86f)
    val chevronDisabledInk = if (dark) Color.White.copy(alpha = 0.24f) else Color(0xFF1E1B17).copy(alpha = 0.24f)
    val panelSurface = if (dark) Color(0xF20B1317) else Color(0xFAF5F1E8)

    val styled = remember(visibleText, isNarration, quoteInk) {
        buildAnnotatedString {
            append(visibleText)
            var start = -1
            visibleText.forEachIndexed { i, char ->
                if (char == '“' || char == '「') start = i
                if ((char == '”' || char == '」') && start >= 0) {
                    addStyle(SpanStyle(color = quoteInk, fontWeight = FontWeight.Medium), start, i + 1)
                    start = -1
                }
            }
            if (start >= 0) {
                addStyle(SpanStyle(color = quoteInk, fontWeight = FontWeight.Medium), start, visibleText.length)
            }
        }
    }

    val metaNote = remember(beat.face, versionLabel) {
        listOfNotNull(
            beat.face.takeIf(String::isNotBlank),
            versionLabel?.takeIf(String::isNotBlank)
        ).joinToString(" · ")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("vn-dialogue")
    ) {
        // Pure feather transition above the text panel so the gradient never washes out the top lines of text.
        Box(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, panelSurface)))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(panelSurface)
                .padding(start = 24.dp, end = 22.dp, top = 12.dp, bottom = 20.dp)
        ) {
            Column(Modifier.fillMaxWidth()) {
            // Top nameplate row (restrained, zero bulky pill box)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isNarration) {
                    Text(
                        text = stringResource(R.string.vn_narrator),
                        color = narratorLabelInk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 1.sp,
                        maxLines = 1,
                        modifier = Modifier.testTag("vn-narrator-label")
                    )
                } else {
                    Box(
                        Modifier
                            .width(2.5.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(accent)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = beat.speaker.orEmpty(),
                        color = accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp).testTag("vn-speaker-label")
                    )
                }
                if (metaNote.isNotEmpty()) {
                    Text(
                        text = " · $metaNote",
                        color = metaInk,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${currentIndex + 1} / $total",
                    color = counterInk,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Stratified dialogue / narration text
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 10.dp)
                    .heightIn(min = 44.dp, max = textMaxHeight)
                    .verticalScroll(scroll)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onNext
                    )
                    .testTag("vn-dialogue-text")
            ) {
                Text(
                    text = styled,
                    color = if (isNarration) narrationInk else dialogueInk,
                    fontFamily = FontFamily.Serif,
                    fontStyle = if (isNarration) FontStyle.Normal else FontStyle.Normal,
                    fontSize = textSize.sp,
                    lineHeight = (textSize * 1.68f).sp
                )
            }

            // Subtle hairline divider above controls
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(hairlineInk)
            )

            // Strictly single-line frameless control row:
            // Hide · Auto | Speak · Tune | < >
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .heightIn(min = 42.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                VnFlatActionItem(
                    icon = Icons.Outlined.VisibilityOff,
                    label = stringResource(R.string.sw3_stage_hide),
                    contentDescription = stringResource(R.string.vn_hide_dialogue),
                    tint = actionMutedInk,
                    onClick = onHideDialogue,
                    modifier = Modifier.testTag("vn-hide-dialogue")
                )
                VnFlatActionItem(
                    icon = if (autoPlay) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    label = stringResource(if (autoPlay) R.string.sw3_stage_auto_on else R.string.sw3_stage_auto),
                    contentDescription = stringResource(if (autoPlay) R.string.vn_pause_auto else R.string.vn_start_auto),
                    tint = if (autoPlay) controlAccent else actionMutedInk,
                    onClick = onToggleAutoPlay
                )
                VnRowDivider(rowDividerInk)
                Spacer(Modifier.weight(1f))
                VnWaveformSpeakButton(isSpeaking = isSpeaking, accent = controlAccent, onClick = onSpeak)
                if (onTune != null) {
                    VnFlatActionItem(
                        icon = Icons.Outlined.Tune,
                        label = stringResource(R.string.sw3_stage_tune),
                        tint = controlAccent,
                        onClick = onTune,
                        modifier = Modifier.testTag("vn-tune-line")
                    )
                }
                VnRowDivider(rowDividerInk)
                VnCompactChevron(
                    icon = Icons.Outlined.ChevronLeft,
                    contentDescription = stringResource(R.string.vn_previous_line),
                    enabled = currentIndex > 0 || hasPrevChapter,
                    tint = if (currentIndex > 0 || hasPrevChapter) chevronEnabledInk else chevronDisabledInk,
                    onClick = onPrev
                )
                VnCompactChevron(
                    icon = Icons.Outlined.ChevronRight,
                    contentDescription = stringResource(
                        if (!textRevealed) R.string.vn_reveal_all
                        else if (currentIndex >= total - 1 && hasNextChapter) R.string.vn_next_chapter
                        else R.string.vn_next_line
                    ),
                    enabled = !textRevealed || currentIndex < total - 1 || hasNextChapter,
                    tint = controlAccent,
                    onClick = onNext
                )
            }
        }
        }
    }
}

@Composable
private fun VnWaveformSpeakButton(isSpeaking: Boolean, accent: Color, onClick: () -> Unit) {
    val heights = if (isSpeaking) {
        val transition = rememberInfiniteTransition(label = "vn-wave")
        listOf(0, 140, 260, 180, 90).mapIndexed { i, delayMs ->
            transition.animateFloat(
                initialValue = 0.35f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 480 + i * 70, delayMillis = delayMs),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "vn-wave-bar-$i"
            ).value
        }
    } else {
        listOf(0.45f, 0.85f, 0.62f, 0.95f, 0.50f)
    }
    Row(
        modifier = Modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp)
            .testTag("vn-speak-wave"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        heights.forEach { frac ->
            Box(
                Modifier
                    .width(2.dp)
                    .height((13f * frac).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent.copy(alpha = if (isSpeaking) 0.98f else 0.82f))
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.sw3_stage_speak),
            color = accent,
            fontSize = 11.5.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun VnFlatActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = label
) {
    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(15.dp))
        Text(text = label, color = tint, fontSize = 11.5.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun VnRowDivider(color: Color) {
    Box(
        Modifier
            .padding(horizontal = 3.dp)
            .width(0.5.dp)
            .height(14.dp)
            .background(color)
    )
}

@Composable
private fun VnCompactChevron(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 42.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(21.dp))
    }
}

internal fun vnSpeakerAccent(speaker: String?, dark: Boolean = true): Color {
    if (speaker.isNullOrBlank()) return if (dark) Color(0xFFB5C2BE) else Color(0xFF5A6560)
    val palette = if (dark) {
        listOf(Color(0xFFE7C794), Color(0xFFA9CBD6), Color(0xFFCEB8DE), Color(0xFFBBD6B0), Color(0xFFE0AFA9))
    } else {
        listOf(Color(0xFFB0442B), Color(0xFF2B6478), Color(0xFF6B4C7A), Color(0xFF3E6A4E), Color(0xFF8C5327))
    }
    return palette[(kotlin.math.abs(speaker.hashCode().toLong()) % palette.size).toInt()]
}
