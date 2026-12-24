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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.feature.reader.stage.stageGestures

internal val VnSage = Color(0xFFC1D9C5)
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
    val beat = state.currentBeat
    BoxWithConstraints(Modifier.fillMaxSize().testTag("vn-stage").stageGestures(
        onAdvance = { if (chrome.dialogueVisible) onAdvance() else chrome.restoreDialogue() },
        onPrevious = { if (chrome.dialogueVisible) onPrevious() else chrome.restoreDialogue() },
        onSwipeUp = chrome::revealTools,
        onExit = onHideDialogue,
        onSkipping = { if (it) chrome.revealTools() }
    )) {
        val wideLayout = maxWidth > maxHeight * 1.2f
        val dialogueWidthFraction = if (wideLayout) .62f else 1f
        val dialogueMaxWidth = if (wideLayout) 720.dp else 860.dp
        val dialogueAlignment = if (wideLayout) Alignment.BottomEnd else Alignment.BottomCenter
        var zoomPath by remember { mutableStateOf<String?>(null) }
        VnSceneArtwork(beat, settings.novelEnsemble, motion, Modifier.fillMaxSize(), onImageClick = { zoomPath = it })
        zoomPath?.let { path ->
            com.mozhi.reader.feature.illustration.ImageZoomDialog(path) { zoomPath = null }
        }
        val panelHeight = maxHeight * if (wideLayout) .48f else .42f
        AnimatedVisibility(chrome.toolsVisible, Modifier.align(if (wideLayout) Alignment.TopEnd else Alignment.TopCenter)
            .widthIn(max = if (wideLayout) 520.dp else maxWidth).fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(8.dp).testTag("vn-tools"), enter = fadeIn(), exit = fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = Color(0xD9162326), shape = RoundedCornerShape(28.dp), border = BorderStroke(.5.dp, Color.White.copy(alpha = .18f))) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onExit) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.vn_return_reader), tint = Color.White) }
                        Text(state.chapterTitle.ifBlank { state.bookTitle }, Modifier.weight(1f), color = Color.White,
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onFullscreen, Modifier.testTag("vn-fullscreen")) {
                            Icon(if (settings.novelFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                stringResource(if (settings.novelFullscreen) R.string.vn_leave_fullscreen else R.string.vn_enter_fullscreen), tint = VnSage)
                        }
                        IconButton(onBacklog) { Icon(Icons.Outlined.History, stringResource(R.string.vn_backlog), tint = Color.White) }
                        IconButton(onCatalog) { Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, stringResource(R.string.vn_catalog), tint = Color.White) }
                        IconButton(onSettings) { Icon(Icons.Outlined.Tune, stringResource(R.string.vn_controls), tint = Color.White) }
                    }
                }
                val location = listOf(beat?.place.orEmpty(), beat?.time.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
                if (location.isNotBlank()) VnSceneLabel(location)
                if (state.readOnlyPreview) VnSceneLabel(stringResource(R.string.wb_preview_readonly))
                if (state.positionEstimated) VnSceneLabel(stringResource(R.string.vn_position_estimated))
                if (!state.hasStageMarks && beat != null) TextButton(onClick = onSettings,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFE5C58B))) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.vn_unmarked_hint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (artNotice != null) TextButton(onClick = onSettings, colors = ButtonDefaults.textButtonColors(contentColor = VnSage)) { Text(artNotice) }
                if (chrome.dialogueVisible && beat?.cgPath != null && !state.loading && !state.needsStartChoice) {
                    FilledTonalButton({ onCg(beat.cgPath) }, Modifier.align(Alignment.End),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xCC18282B), contentColor = VnSage)) {
                        Icon(Icons.Outlined.Photo, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.vn_view_cg))
                    }
                }
            }
        }
        if (!chrome.toolsVisible) {
            Column(Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                .padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
                FilledIconButton(chrome::revealTools, Modifier.size(48.dp).testTag("vn-reveal-tools"), shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0x9C152024), contentColor = VnSage)) {
                    Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.vn_show_tools))
                }
                if (chrome.dialogueVisible && beat?.cgPath != null && !state.loading && !state.needsStartChoice) {
                    FilledIconButton({ onCg(beat.cgPath) }, shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xCC18282B), contentColor = VnSage)) {
                        Icon(Icons.Outlined.Photo, stringResource(R.string.vn_view_cg))
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
            when {
                state.needsStartChoice -> Unit
                state.loading -> Box(Modifier.align(dialogueAlignment).fillMaxWidth(dialogueWidthFraction)
                    .widthIn(max = dialogueMaxWidth).height(150.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = VnSage) }
                state.failed || beat == null -> Surface(Modifier.align(dialogueAlignment).fillMaxWidth(dialogueWidthFraction)
                    .widthIn(max = dialogueMaxWidth).padding(16.dp), color = Color(0xEA142126), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.vn_load_failed), color = Color.White)
                        TextButton(onRetry) { Text(stringResource(R.string.wb_retry), color = VnSage) }
                    }
                }
                chrome.dialogueVisible -> VnDialogueBox(beat, visibleText, textRevealed, state.currentBeatIndex,
                    state.beats.size, state.hasNextChapter, state.hasPrevChapter, autoPlay,
                    onToggleAuto, onSpeak, onPrevious, onAdvance, onHideDialogue,
                    settings.novelTextSize, (panelHeight - 108.dp).coerceIn(44.dp, 220.dp),
                    Modifier.align(dialogueAlignment).fillMaxWidth(dialogueWidthFraction).widthIn(max = dialogueMaxWidth),
                    isSpeaking = isSpeaking, versionLabel = versionLabel, onTune = onTune)
            }
        }
    }
}

@Composable
private fun VnSceneLabel(text: String) {
    Surface(color = Color(0xB318282B), shape = RoundedCornerShape(16.dp)) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = VnSage,
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
