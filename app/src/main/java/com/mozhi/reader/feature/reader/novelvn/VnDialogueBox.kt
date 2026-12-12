package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.core.novel.NovelVnBeat

/** Cica-style translucent dialogue with one compact control row; source text is unchanged. */
@Composable
internal fun VnDialogueBox(
    beat: NovelVnBeat, visibleText: String, textRevealed: Boolean, currentIndex: Int, total: Int,
    hasNextChapter: Boolean, hasPrevChapter: Boolean, autoPlay: Boolean,
    onToggleAutoPlay: () -> Unit, onSpeak: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit,
    onHideDialogue: () -> Unit, textSize: Float, textMaxHeight: Dp, modifier: Modifier = Modifier
) {
    val scroll = rememberScrollState()
    LaunchedEffect(beat.index, beat.charStart) { scroll.scrollTo(0) }
    LaunchedEffect(visibleText, scroll.maxValue) { if (!textRevealed) scroll.scrollTo(scroll.maxValue) }
    val isNarration = beat.speaker.isNullOrBlank()
    val accent = remember(beat.speaker) { vnSpeakerAccent(beat.speaker) }
    val styled = remember(visibleText, accent) { buildAnnotatedString {
        append(visibleText)
        var start = -1
        visibleText.forEachIndexed { i, char ->
            if (char == '“' || char == '「') start = i
            if ((char == '”' || char == '」') && start >= 0) {
                addStyle(SpanStyle(color = accent), start, i + 1); start = -1
            }
        }
        if (start >= 0) addStyle(SpanStyle(color = accent), start, visibleText.length)
    } }
    Surface(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).testTag("vn-dialogue"),
        shape = RoundedCornerShape(20.dp), color = Color(0xD9142025), border = BorderStroke(.6.dp, Color(0xFFAFBDB3).copy(alpha = .36f))) {
        Column(Modifier.padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = if (isNarration) Color.White.copy(alpha = .12f) else accent, shape = RoundedCornerShape(8.dp)) {
                    Text(beat.speaker?.takeIf(String::isNotBlank) ?: stringResource(R.string.vn_narrator),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp)
                            .widthIn(max = 180.dp)
                            .testTag(if (isNarration) "vn-narrator-label" else "vn-speaker-label"),
                        color = if (isNarration) Color(0xFFD4DDD9) else VnInk,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (beat.face.isNotBlank()) Text(beat.face, Modifier.padding(start = 8.dp).weight(1f),
                    color = accent.copy(alpha = .92f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else Spacer(Modifier.weight(1f))
                Text("${currentIndex + 1} / $total", color = Color.White.copy(alpha = .46f), fontSize = 10.sp)
            }
            Box(Modifier.fillMaxWidth().padding(top = 9.dp).heightIn(min = 44.dp, max = textMaxHeight)
                .verticalScroll(scroll).clickable(onClick = onNext).testTag("vn-dialogue-text")) {
                Text(styled, color = if (isNarration) Color(0xFFDDE3DF) else Color(0xFFE9EAE3),
                    fontFamily = FontFamily.Serif, fontStyle = if (isNarration) FontStyle.Italic else FontStyle.Normal,
                    fontSize = textSize.sp, lineHeight = (textSize * 1.7f).sp)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onSpeak) { Icon(Icons.AutoMirrored.Outlined.VolumeUp, stringResource(R.string.vn_speak_line), tint = VnSage, modifier = Modifier.size(20.dp)) }
                IconButton(onToggleAutoPlay) { Icon(if (autoPlay) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    stringResource(if (autoPlay) R.string.vn_pause_auto else R.string.vn_start_auto), tint = if (autoPlay) VnSage else Color.White.copy(alpha = .65f), modifier = Modifier.size(20.dp)) }
                IconButton(onHideDialogue, Modifier.testTag("vn-hide-dialogue")) { Icon(Icons.Outlined.VisibilityOff, stringResource(R.string.vn_hide_dialogue), tint = Color.White.copy(alpha = .65f), modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.weight(1f))
                IconButton(onPrev, enabled = currentIndex > 0 || hasPrevChapter) { Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.vn_previous_line), tint = Color.White.copy(alpha = if (currentIndex > 0 || hasPrevChapter) .7f else .2f)) }
                IconButton(onNext, enabled = !textRevealed || currentIndex < total - 1 || hasNextChapter) { Icon(Icons.Outlined.ExpandMore,
                    stringResource(if (!textRevealed) R.string.vn_reveal_all else if (currentIndex >= total - 1 && hasNextChapter) R.string.vn_next_chapter else R.string.vn_next_line), tint = VnSage) }
            }
        }
    }
}

private fun vnSpeakerAccent(speaker: String?): Color {
    if (speaker.isNullOrBlank()) return Color(0xFFB5C2BE)
    val palette = listOf(Color(0xFFE4C08C), Color(0xFFA8C9D5), Color(0xFFC7B3D7), Color(0xFFB8D2AE), Color(0xFFD9A8A4))
    return palette[(kotlin.math.abs(speaker.hashCode().toLong()) % palette.size).toInt()]
}
