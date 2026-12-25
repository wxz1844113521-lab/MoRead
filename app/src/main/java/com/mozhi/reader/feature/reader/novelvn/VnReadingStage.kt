package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.ui.theme.isDarkTheme

internal val VnSage = Color(0xFFC1D9C5)
internal val VnCeladonInk = Color(0xFF2F5E55)
internal val VnInk = Color(0xFF10201D)

@Composable
internal fun VnReadingStage(
    state: NovelVnUiState, settings: StageSettings, chrome: VnChromeState,
    visibleText: String, textRevealed: Boolean, autoPlay: Boolean, motion: Boolean,
    artNotice: String?, onExit: () -> Unit, onPrevious: () -> Unit, onAdvance: () -> Unit,
    onCatalog: () -> Unit, onBacklog: () -> Unit, onSettings: () -> Unit,
    onFullscreen: () -> Unit, onHideDialogue: () -> Unit, onToggleAuto: () -> Unit,
    onSpeak: () -> Unit, onRetry: () -> Unit, onCg: (String) -> Unit,
    isSpeaking: Boolean = false, versionLabel: String? = null, onTune: (() -> Unit)? = null
) {
    val dark = isDarkTheme()
    val accent = if (dark) VnSage else VnCeladonInk
    val barBg = if (dark) Color(0xD9162326) else Color(0xE8F7F3EB)
    val barBorder = if (dark) Color.White.copy(alpha = .18f) else Color(0xFF1F1C18).copy(alpha = .12f)
    val barInk = if (dark) Color.White else Color(0xFF1F1C18)
    val revealBg = if (dark) Color(0x9C152024) else Color(0xDCF7F3EB)
    val sceneLabelBg = if (dark) Color(0xB318282B) else Color(0xDCF7F3EB)
    val errorCardBg = if (dark) Color(0xEA142126) else Color(0xF2F7F3EB)
    val beat = state.currentBeat
    val previewableArtwork = beat?.cgPath?.takeIf(String::isNotBlank) ?: beat?.backgroundPath?.takeIf(String::isNotBlank)
    BoxWithConstraints(Modifier.fillMaxSize().testTag("vn-stage").vnStageGestures(
        onPrevious = { if (chrome.dialogueVisible) onPrevious() else chrome.restoreDialogue() },
        onAdvance = { if (chrome.dialogueVisible) onAdvance() else chrome.restoreDialogue() },
        onLongPressArtwork = {
            if (chrome.dialogueVisible && previewableArtwork != null && !state.loading && !state.needsStartChoice) {
                onCg(previewableArtwork)
            }
        },
        onSwipeUp = chrome::revealTools,
        onSwipeDown = onHideDialogue
    )) {
        val wideLayout = maxWidth > maxHeight * 1.2f
        val dialogueWidthFraction = if (wideLayout) .62f else 1f
        val dialogueMaxWidth = if (wideLayout) 720.dp else 860.dp
        val dialogueAlignment = if (wideLayout) Alignment.BottomEnd else Alignment.BottomCenter
        VnSceneArtwork(beat, settings.novelEnsemble, motion, Modifier.fillMaxSize())
        val panelHeight = maxHeight * if (wideLayout) .48f else .42f
        AnimatedVisibility(chrome.toolsVisible, Modifier.align(if (wideLayout) Alignment.TopEnd else Alignment.TopCenter)
            .widthIn(max = if (wideLayout) 520.dp else maxWidth).fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(8.dp).testTag("vn-tools"), enter = fadeIn(), exit = fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(color = barBg, shape = RoundedCornerShape(28.dp), border = BorderStroke(.5.dp, barBorder)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onExit) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.vn_return_reader), tint = barInk) }
                        Text(state.chapterTitle.ifBlank { state.bookTitle }, Modifier.weight(1f), color = barInk,
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (previewableArtwork != null && !state.loading && !state.needsStartChoice) {
                            IconButton({ onCg(previewableArtwork) }, Modifier.testTag("vn-view-artwork")) {
                                Icon(Icons.Outlined.Photo, stringResource(R.string.vn_view_artwork), tint = accent)
                            }
                        }
                        IconButton(onFullscreen, Modifier.testTag("vn-fullscreen")) {
                            Icon(if (settings.novelFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                stringResource(if (settings.novelFullscreen) R.string.vn_leave_fullscreen else R.string.vn_enter_fullscreen), tint = accent)
                        }
                        IconButton(onBacklog) { Icon(Icons.Outlined.History, stringResource(R.string.vn_backlog), tint = barInk) }
                        IconButton(onCatalog) { Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, stringResource(R.string.vn_catalog), tint = barInk) }
                        IconButton(onSettings) { Icon(Icons.Outlined.Tune, stringResource(R.string.vn_controls), tint = barInk) }
                    }
                }
                val location = listOf(beat?.place.orEmpty(), beat?.time.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
                if (location.isNotBlank()) VnSceneLabel(location, sceneLabelBg, accent, barBorder)
                if (state.readOnlyPreview) VnSceneLabel(stringResource(R.string.wb_preview_readonly), sceneLabelBg, accent, barBorder)
                if (artNotice != null) TextButton(onClick = onSettings, colors = ButtonDefaults.textButtonColors(contentColor = accent)) { Text(artNotice) }
            }
        }
        if (!chrome.toolsVisible) {
            Column(Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                .padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
                Surface(
                    shape = CircleShape,
                    color = revealBg,
                    border = if (dark) null else BorderStroke(.5.dp, barBorder)
                ) {
                    IconButton(chrome::revealTools, Modifier.size(48.dp).testTag("vn-reveal-tools")) {
                        Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.vn_show_tools), tint = accent)
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
            when {
                state.needsStartChoice -> Unit
                state.loading -> Box(Modifier.align(dialogueAlignment).fillMaxWidth(dialogueWidthFraction)
                    .widthIn(max = dialogueMaxWidth).height(150.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent) }
                state.failed || beat == null -> Surface(Modifier.align(dialogueAlignment).fillMaxWidth(dialogueWidthFraction)
                    .widthIn(max = dialogueMaxWidth).padding(16.dp), color = errorCardBg, shape = RoundedCornerShape(16.dp),
                    border = if (dark) null else BorderStroke(.5.dp, barBorder)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.vn_load_failed), color = barInk)
                        TextButton(onRetry) { Text(stringResource(R.string.wb_retry), color = accent) }
                    }
                }
                chrome.dialogueVisible -> VnDialogueBox(beat, visibleText, textRevealed, state.currentBeatIndex,
                    state.beats.size, state.hasNextChapter, state.hasPrevChapter, autoPlay,
                    onToggleAuto, onSpeak, onPrevious, onAdvance, onHideDialogue,
                    settings.novelTextSize, (panelHeight - 126.dp).coerceIn(44.dp, 220.dp),
                    Modifier.align(dialogueAlignment).fillMaxWidth(dialogueWidthFraction).widthIn(max = dialogueMaxWidth),
                    isSpeaking = isSpeaking, versionLabel = versionLabel, onTune = onTune)
            }
        }
    }
}

@Composable
private fun VnSceneLabel(text: String, backgroundColor: Color, textColor: Color, borderColor: Color) {
    Surface(color = backgroundColor, shape = RoundedCornerShape(16.dp), border = BorderStroke(.5.dp, borderColor)) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = textColor,
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
