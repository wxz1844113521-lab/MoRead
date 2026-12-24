package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.novel.NovelVnPlayback
import com.mozhi.reader.feature.listen.SegmentTuneSheet
import com.mozhi.reader.feature.reader.ReaderLocateRequest
import com.mozhi.reader.feature.reader.ReaderSelectionMediaViewModel
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.asString
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelVnScreen(
    onExit: (ReaderLocateRequest?) -> Unit,
    onOpenAiServices: () -> Unit = {},
    onOpenImageGenSettings: () -> Unit = {},
    viewModel: NovelVnViewModel = hiltViewModel(),
    selectionMediaViewModel: ReaderSelectionMediaViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val playbackActive = lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) viewModel.flushProgress()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); viewModel.flushProgress() }
    }
    if (state.needsStartChoice) AlertDialog(
        onDismissRequest = { onExit(null) },
        title = { Text(stringResource(R.string.vn_start_title)) },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(if (state.missingSavedChapter) R.string.vn_missing_chapter else R.string.vn_independent_hint))
            if (state.missingSavedChapter) state.chapters.forEach { chapter -> TextButton(onClick = { viewModel.chooseChapterStart(chapter.chapterIndex) }) { Text(chapter.title) } }
        } },
        confirmButton = { TextButton(onClick = { viewModel.chooseStart(true) }) { Text(stringResource(R.string.vn_start_current)) } },
        dismissButton = { Column {
            TextButton(onClick = { viewModel.chooseStart(false) }) { Text(stringResource(R.string.vn_start_beginning)) }
            TextButton(onClick = { onExit(null) }) { Text(stringResource(R.string.common_cancel)) }
        } }
    )
    val stageSettings by viewModel.stageSettings.collectAsStateWithLifecycle()
    val stageStatus by viewModel.stageStatus.collectAsStateWithLifecycle()
    val billingSummary by viewModel.artBillingSummary.collectAsStateWithLifecycle()
    val selectionMediaState by selectionMediaViewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCatalog by remember { mutableStateOf(false) }
    var showBacklog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var zoomImagePath by remember { mutableStateOf<String?>(null) }
    var autoPlay by remember(viewModel.bookId) { mutableStateOf(false) }
    var tuneRoles by remember { mutableStateOf<List<com.mozhi.reader.core.database.entity.AudiobookRoleEntity>?>(null) }

    val modalBlocked = !playbackActive || state.loading || state.failed || state.needsStartChoice ||
        showBacklog || showCatalog || showSettings || zoomImagePath != null || tuneRoles != null
    val chrome = rememberVnChromeState(stageSettings.novelFullscreen, modalBlocked)
    VnSystemBars(stageSettings.novelFullscreen)
    val motion = stageSettings.novelMotion && systemAllowsVnMotion() && playbackActive
    androidx.activity.compose.BackHandler {
        if (!chrome.restoreBeforeExit()) { viewModel.flushProgress(); onExit(null) }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val beat = state.currentBeat
    val beatKey = "${state.chapterIndex}:${beat?.index}:${beat?.charStart}"
    val isTypewriter = stageSettings.novelTypewriter
    val revealSchedule = remember(beat?.text, isTypewriter, stageSettings.typingSpeed) {
        beat?.takeIf { isTypewriter }?.let { NovelVnPlayback.schedule(it.text, stageSettings.typingSpeed) }
    }
    var revealElapsed by remember(beatKey, revealSchedule) { mutableLongStateOf(0L) }
    var revealSkipped by remember(beatKey, revealSchedule) { mutableStateOf(false) }
    LaunchedEffect(beatKey, revealSchedule, isTypewriter, revealSkipped) {
        if (revealSkipped || revealSchedule == null) return@LaunchedEffect
        val started = withFrameMillis { it }
        while (true) {
            val elapsed = (withFrameMillis { it } - started).coerceAtLeast(0L)
            revealElapsed = elapsed
            if (elapsed >= revealSchedule.totalMillis) break
        }
    }
    val textRevealed = revealSkipped || revealSchedule == null || revealElapsed >= revealSchedule.totalMillis
    val visibleText = remember(beat?.text, revealSchedule, revealElapsed, revealSkipped) {
        val text = beat?.text.orEmpty()
        if (revealSkipped || revealSchedule == null) text
        else text.substring(0, NovelVnPlayback.visibleEndOffset(revealSchedule, revealElapsed))
    }
    val requestAdvance = {
        if (!chrome.dialogueVisible) {
            chrome.restoreDialogue()
        } else if (isTypewriter && !textRevealed) {
            revealSkipped = true
        } else {
            viewModel.advance()
        }
    }
    val playbackBlocked = modalBlocked || !chrome.dialogueVisible
    LaunchedEffect(autoPlay, beatKey, beat?.text, textRevealed, playbackBlocked, stageSettings.autoSpeed) {
        if (!autoPlay || !textRevealed || beat == null || playbackBlocked) return@LaunchedEffect
        delay(NovelVnPlayback.autoHoldMillis(beat.text.length, stageSettings.autoSpeed))
        val latest = viewModel.uiState.value
        val latestBeat = latest.currentBeat
        if (!latest.loading && !latest.failed && latest.chapterIndex == state.chapterIndex && latestBeat != null &&
            latestBeat.index == beat.index && latestBeat.charStart == beat.charStart && latestBeat.text == beat.text
        ) {
            if (latest.atChapterEnd && !latest.hasNextChapter) autoPlay = false else viewModel.advance()
        }
    }
    val artBusy = state.artWorking || stageStatus?.generatingArtItem != null
    val failedCount = stageStatus?.failedArtItems?.size ?: 0
    val artNotice = when {
        artBusy -> stringResource(R.string.vn_art_busy, stageStatus?.completedArtItemsCount ?: 0, stageStatus?.totalArtItemsCount ?: 0)
        failedCount > 0 -> stringResource(R.string.vn_art_failed, failedCount)
        else -> null
    }
    val activeTap = selectionMediaState.tapSpeak?.takeIf {
        it.bookId == viewModel.bookId && it.chapterIndex == state.chapterIndex && beat != null && it.text == beat.text.trim()
    }
    val beatVersionLabel = activeTap?.takeIf { it.takes.size >= 2 && it.adoptedTakeIndex >= 0 }
        ?.let { stringResource(R.string.sw3_stage_version_tag, it.adoptedTakeIndex + 1) }
    Scaffold(containerColor = Color(0xFF0E161B), contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) }) { _ ->
        VnReadingStage(state, stageSettings, chrome, visibleText, textRevealed, autoPlay, motion, artNotice,
            onExit = { viewModel.flushProgress(); onExit(viewModel.locateRequest()) },
            onPrevious = viewModel::previous, onAdvance = requestAdvance,
            onCatalog = { chrome.revealTools(); showCatalog = true },
            onBacklog = { chrome.revealTools(); showBacklog = true },
            onSettings = { chrome.revealTools(); showSettings = true },
            onFullscreen = { chrome.revealTools(); viewModel.setFullscreen(!stageSettings.novelFullscreen) },
            onHideDialogue = { autoPlay = false; chrome.hideDialogue() },
            onToggleAuto = { autoPlay = !autoPlay },
            onSpeak = {
                autoPlay = false
                viewModel.currentSpeakable()?.let { (text, speaker) ->
                    selectionMediaViewModel.speakSentence(viewModel.bookId, state.chapterIndex, text, speaker)
                }
            },
            onRetry = { viewModel.openChapter(state.chapterIndex, 0) },
            onCg = { zoomImagePath = it },
            isSpeaking = selectionMediaState.isPlaying || selectionMediaState.isWorking,
            versionLabel = beatVersionLabel,
            onTune = {
                autoPlay = false
                viewModel.currentSpeakable()?.let { (text, speaker) ->
                    coroutineScope.launch {
                        selectionMediaViewModel.prepareTapLine(viewModel.bookId, state.chapterIndex, text, speaker)
                        tuneRoles = selectionMediaViewModel.loadBookRoles(viewModel.bookId)
                    }
                }
            })
    }

    if (showCatalog) VnCatalogSheet(state, { showCatalog = false; chrome.revealTools() }) {
        showCatalog = false; chrome.revealTools(); viewModel.openChapter(it, 0)
    }
    if (showBacklog) VnBacklogSheet(state, { showBacklog = false; chrome.revealTools() }) {
        showBacklog = false; chrome.revealTools(); viewModel.jumpToBeat(it)
    }
    tuneRoles?.let { roles ->
        val tap = selectionMediaState.tapSpeak
        val lineText = tap?.text ?: beat?.text.orEmpty()
        SegmentTuneSheet(
            originalText = lineText,
            roles = roles,
            initialRoleId = tap?.roleId,
            initialInstruction = tap?.instruction.orEmpty(),
            isWorking = selectionMediaState.isWorking,
            progressLabel = selectionMediaState.status?.asString(),
            onDismiss = { tuneRoles = null; chrome.revealTools() },
            onRevoice = { roleId, instruction ->
                selectionMediaViewModel.revoiceTapSentence(roleId, instruction)
            },
            onCancelRevoice = selectionMediaViewModel::cancelOperation,
            allowSkipRole = false,
            takes = tap?.takes.orEmpty(),
            adoptedTakeIndex = tap?.adoptedTakeIndex ?: -1,
            onPreviewTake = { take -> selectionMediaViewModel.playCachedSpeech(take.audioPath) },
            onAdoptTake = { idx, take -> selectionMediaViewModel.adoptTapTake(idx, take) }
        )
    }

    if (showSettings) {
        MoReadBottomSheet(onDismissRequest = { showSettings = false; chrome.revealTools() }) {
            if (viewModel.isPreview) {
                Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
                    VnPlaybackSettings(stageSettings, viewModel::setTypewriterEnabled, viewModel::setTypingSpeed, viewModel::setAutoSpeed,
                        viewModel::setFullscreen, viewModel::setMotion, viewModel::setEnsemble, viewModel::setTextSize)
                    Text(stringResource(R.string.wb_preview_readonly), Modifier.padding(vertical = 24.dp))
                }
            } else VnControlSheet(
                state = state,
                settings = stageSettings,
                status = stageStatus,
                billingSummary = billingSummary,
                onRefreshArt = viewModel::refreshArt,
                onRetrySingleArt = viewModel::retrySingleArt,
                onRetryFailedArt = viewModel::retryFailedArt,
                onCancelArt = viewModel::cancelArt,
                onRetryMark = viewModel::retryMark,
                onConfirmOutfit = viewModel::confirmOutfit,
                onIgnoreOutfit = viewModel::ignoreOutfit,
                onBackgroundModeChange = viewModel::setBackgroundMode,
                onSpriteModeChange = viewModel::setSpriteMode,
                onCgChange = viewModel::setCgEnabled,
                onMarkingChange = viewModel::setMarkingEnabled,
                onPregenerateChange = viewModel::setPregenerateArt,
                onBatchMark = viewModel::startBatchMark,
                onStopBatch = viewModel::stopBatchMark,
                onOpenAiServices = { showSettings = false; onOpenAiServices() },
                onOpenImageGenSettings = { showSettings = false; onOpenImageGenSettings() },
                onPreviewImage = { zoomImagePath = it },
                onTypewriterChange = viewModel::setTypewriterEnabled,
                onTypingSpeedChange = viewModel::setTypingSpeed,
                onAutoSpeedChange = viewModel::setAutoSpeed,
                onFullscreenChange = viewModel::setFullscreen,
                onMotionChange = viewModel::setMotion,
                onEnsembleChange = viewModel::setEnsemble,
                onTextSizeChange = viewModel::setTextSize
            )
        }
    }

    zoomImagePath?.let { path ->
        com.mozhi.reader.feature.illustration.ImageZoomDialog(path) { zoomImagePath = null; chrome.revealTools() }
    }
}
