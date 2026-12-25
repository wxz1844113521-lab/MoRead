package com.mozhi.reader.feature.reader.stage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.stage.StageBeat
import com.mozhi.reader.feature.listen.SegmentTuneSheet
import com.mozhi.reader.feature.reader.ReaderSelectionMediaViewModel
import com.mozhi.reader.feature.reader.SelectionMediaUiState
import com.mozhi.reader.feature.reader.TapVoiceCatalog
import com.mozhi.reader.ui.components.VoiceChoice
import com.mozhi.reader.ui.components.VoiceChoiceDialog
import com.mozhi.reader.ui.components.asString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates Stage speech playback, live follow-read, debounced background prefetching,
 * tune sheet, and voice picker while keeping `StageScreen.kt` compact under governance limits.
 */
@Stable
internal class StageSpeechSession(
    private val scope: CoroutineScope,
    private val voice: StageVoiceController,
    private val viewModel: StageViewModel,
    private val speechViewModel: ReaderSelectionMediaViewModel
) {
    var tuneRoles by mutableStateOf<List<AudiobookRoleEntity>?>(null)
    var voiceCatalog by mutableStateOf<TapVoiceCatalog?>(null)
    var pendingBeat by mutableStateOf<StageBeat?>(null)
    var liveFollowActive by mutableStateOf(false)
    var prefetchJob: Job? = null
    private val tracker = StageLivePlaybackTracker()
    private val prefetchedKeys = mutableSetOf<String>()

    val modalOpen: Boolean get() = tuneRoles != null || voiceCatalog != null

    fun resetChapterPrefetch() {
        cancelPrefetch()
        prefetchedKeys.clear()
        tracker.reset()
    }

    fun cancelPrefetch() {
        prefetchJob?.cancel()
        prefetchJob = null
    }

    fun stopAll(clearFollow: Boolean = false) {
        cancelPrefetch()
        tracker.reset()
        voice.stop()
        speechViewModel.stopAudio()
        if (clearFollow) liveFollowActive = false
    }

    fun stopOrCancel(speechState: SelectionMediaUiState) {
        cancelPrefetch()
        tracker.reset()
        voice.stop()
        liveFollowActive = false
        if (speechState.isWorking && !speechState.isPlaying) {
            speechViewModel.cancelOperation()
        } else {
            speechViewModel.stopAudio()
        }
    }

    fun toggleSpeak(
        beat: StageBeat,
        chapterIndex: Int,
        speakingKey: String?,
        onPauseAuto: () -> Unit
    ) {
        if (!isSpeakableStageBeat(beat)) return
        val target = stageSpeechTargetFor(beat, viewModel.bookId, chapterIndex, viewModel::characterKeyForSpeaker)
            ?: return
        if (speakingKey == target.key) {
            stopAll(clearFollow = false)
            return
        }
        onPauseAuto()
        cancelPrefetch()
        voice.stop()
        pendingBeat = beat
        speechViewModel.speakSentence(
            bookId = target.bookId,
            chapterIndex = target.chapterIndex,
            text = target.text,
            speaker = target.speaker,
            characterKey = target.characterKey
        )
    }

    fun openTune(beat: StageBeat, chapterIndex: Int, onPauseAuto: () -> Unit) {
        if (!isSpeakableStageBeat(beat)) return
        val target = stageSpeechTargetFor(beat, viewModel.bookId, chapterIndex, viewModel::characterKeyForSpeaker)
            ?: return
        onPauseAuto()
        cancelPrefetch()
        voice.stop()
        speechViewModel.stopAudio()
        pendingBeat = beat
        scope.launch {
            speechViewModel.prepareTapLine(
                bookId = target.bookId,
                chapterIndex = target.chapterIndex,
                text = target.text,
                speaker = target.speaker,
                characterKey = target.characterKey
            )
            tuneRoles = speechViewModel.loadBookRoles(target.bookId)
        }
    }

    fun openVoicePicker(fallbackBeat: StageBeat?, chapterIndex: Int, speechState: SelectionMediaUiState, onPauseAuto: () -> Unit) {
        onPauseAuto()
        cancelPrefetch()
        voice.stop()
        scope.launch {
            if (speechState.tapSpeak == null && isSpeakableStageBeat(fallbackBeat)) {
                val target = stageSpeechTargetFor(fallbackBeat, viewModel.bookId, chapterIndex, viewModel::characterKeyForSpeaker)
                if (target != null) {
                    speechViewModel.prepareTapLine(target.bookId, target.chapterIndex, target.text, target.speaker, target.characterKey)
                }
            }
            voiceCatalog = speechViewModel.loadTapVoiceCatalog()
        }
    }

    fun schedulePrefetch(chapter: StageChapter, index: Int) {
        cancelPrefetch()
        val targets = upcomingSpeakableTargets(
            beats = chapter.beats,
            currentIndex = index,
            chapterVoice = chapter.voice,
            bookId = viewModel.bookId,
            chapterIndex = chapter.index,
            limit = 2,
            alreadyPrefetched = prefetchedKeys,
            characterKeyForSpeaker = viewModel::characterKeyForSpeaker
        )
        if (targets.isEmpty()) return
        prefetchJob = scope.launch {
            delay(STAGE_PREFETCH_DEBOUNCE_MS)
            targets.forEach { target ->
                val dedupeKey = "${chapter.index}:${target.key}"
                if (prefetchedKeys.add(dedupeKey)) {
                    speechViewModel.prefetchSentence(
                        bookId = target.bookId,
                        chapterIndex = target.chapterIndex,
                        text = target.text,
                        speaker = target.speaker,
                        characterKey = target.characterKey
                    )
                }
            }
        }
    }

    fun beginTrackerBeat(beatKey: String): Boolean = tracker.beginBeat(beatKey)
    fun markTrackerIdle(beatKey: String, busy: Boolean): Boolean = tracker.markCompletedIfIdle(beatKey, busy)
}

@Composable
internal fun rememberStageSpeechSession(
    voice: StageVoiceController,
    viewModel: StageViewModel,
    speechViewModel: ReaderSelectionMediaViewModel
): StageSpeechSession {
    val scope = rememberCoroutineScope()
    val session = remember(voice, viewModel, speechViewModel) {
        StageSpeechSession(scope, voice, viewModel, speechViewModel)
    }
    DisposableEffect(session) {
        onDispose { session.stopAll(clearFollow = true) }
    }
    return session
}

/**
 * Plays audiobook clips first (avoiding duplicate billing), falling back to live TTS when
 * follow-read or auto+voice-over is active. Silently prefetches the next 1-2 speakable beats.
 */
@Composable
internal fun rememberStageVoiceDone(
    session: StageSpeechSession,
    voice: StageVoiceController,
    chapter: StageChapter,
    beat: StageBeat?,
    index: Int,
    beatKey: String,
    settings: StageSettings,
    autoActive: Boolean,
    skipping: Boolean,
    blocked: Boolean,
    speechState: SelectionMediaUiState,
    viewModel: StageViewModel,
    speechViewModel: ReaderSelectionMediaViewModel
): Pair<Boolean, Boolean> {
    val liveFollow = session.liveFollowActive || (autoActive && settings.voiceOver)
    val source = remember(chapter.voice, beat, settings.voiceOver, liveFollow, chapter.index, index) {
        resolveStageVoiceSource(
            beat = beat,
            chapterVoice = chapter.voice,
            voiceOverEnabled = settings.voiceOver,
            liveFollowEnabled = liveFollow,
            bookId = viewModel.bookId,
            chapterIndex = chapter.index,
            characterKeyForSpeaker = viewModel::characterKeyForSpeaker
        )
    }
    val hasVoice = source !is StageVoiceSource.Silent
    var voiceDone by remember(beatKey, source) { mutableStateOf(!hasVoice) }

    LaunchedEffect(chapter.index) { session.resetChapterPrefetch() }
    LaunchedEffect(beatKey, source, skipping, blocked) {
        session.cancelPrefetch()
        if (skipping || blocked) {
            voice.stop()
            voiceDone = true
            return@LaunchedEffect
        }
        when (source) {
            is StageVoiceSource.Silent -> voiceDone = true
            is StageVoiceSource.AudiobookClips -> {
                voiceDone = false
                speechViewModel.stopAudio()
                if (liveFollow) session.schedulePrefetch(chapter, index)
                try {
                    voice.play(source.clips)
                } finally {
                    voice.stop()
                    voiceDone = true
                }
            }
            is StageVoiceSource.LiveTts -> {
                voiceDone = false
                voice.stop()
                session.pendingBeat = beat
                if (session.beginTrackerBeat(beatKey)) {
                    speechViewModel.speakSentence(
                        bookId = source.target.bookId,
                        chapterIndex = source.target.chapterIndex,
                        text = source.target.text,
                        speaker = source.target.speaker,
                        characterKey = source.target.characterKey
                    )
                }
                session.schedulePrefetch(chapter, index)
                try {
                    // Wait briefly for System/AI TTS to enter working or playing state.
                    withTimeoutOrNull(STAGE_TTS_START_TIMEOUT_MS) {
                        speechViewModel.uiState.first { it.isWorking || it.isPlaying }
                    }
                    // Wait until synthesis and playback have both settled.
                    speechViewModel.uiState.first { !it.isWorking && !it.isPlaying }
                    session.markTrackerIdle(beatKey, false)
                } finally {
                    voiceDone = true
                }
            }
        }
    }
    return voiceDone to hasVoice
}

/** Builds the overlay model from active speech, audiobook voice-over, or follow-read state. */
@Composable
internal fun rememberStageSpeechOverlayModel(
    session: StageSpeechSession,
    voice: StageVoiceController,
    speechState: SelectionMediaUiState,
    beat: StageBeat?
): StageSpeechOverlayModel? {
    val tap = speechState.tapSpeak
    val active = speechState.isWorking || speechState.isPlaying || voice.isPlaying || session.liveFollowActive
    if (!active && tap == null) return null
    val narrator = stringResource(R.string.stage_speech_narrator)
    val speakerLabel = tap?.speakerLabel?.takeIf(String::isNotBlank)
        ?: beat?.speaker?.label?.takeIf(String::isNotBlank)
        ?: narrator
    val voiceLabel = tap?.voiceLabel?.asString().orEmpty()
    val statusLabel = when {
        speechState.isWorking && !speechState.isPlaying ->
            speechState.status?.asString() ?: stringResource(R.string.stage_speech_synthesizing)
        speechState.isPlaying || voice.isPlaying -> stringResource(R.string.stage_speech_speaking)
        session.liveFollowActive -> stringResource(R.string.stage_speech_preparing)
        else -> ""
    }
    val versionTag = tap?.takeIf { it.takes.size >= 2 && it.adoptedTakeIndex >= 0 }
        ?.let { stringResource(R.string.stage_speech_version_tag, it.adoptedTakeIndex + 1) }
    val canAdjust = tap != null || isSpeakableStageBeat(beat)
    return StageSpeechOverlayModel(
        speakerLabel = speakerLabel,
        voiceLabel = voiceLabel,
        statusLabel = statusLabel,
        isWorking = speechState.isWorking,
        isPlaying = speechState.isPlaying || voice.isPlaying,
        isFollowActive = session.liveFollowActive,
        versionTag = versionTag,
        canAdjustVoice = canAdjust,
        stateToken = "${tap?.bookId}:${tap?.chapterIndex}:${tap?.text}:${beat?.text}:${session.liveFollowActive}"
    )
}

/** Hosts [SegmentTuneSheet] and [VoiceChoiceDialog] for Stage sentences. */
@Composable
internal fun StageSpeechModalHost(
    session: StageSpeechSession,
    speechState: SelectionMediaUiState,
    speechViewModel: ReaderSelectionMediaViewModel
) {
    session.tuneRoles?.let { roles ->
        val tap = speechState.tapSpeak
        if (tap == null) {
            session.tuneRoles = null
        } else {
            SegmentTuneSheet(
                originalText = tap.text,
                roles = roles,
                initialRoleId = tap.roleId,
                initialInstruction = tap.instruction,
                isWorking = speechState.isWorking,
                progressLabel = speechState.status?.asString(),
                onDismiss = { session.tuneRoles = null },
                onRevoice = { roleId, instruction ->
                    speechViewModel.revoiceTapSentence(roleId, instruction)
                },
                onRevoiceWithPronunciation = { roleId, instruction, pronunciation ->
                    speechViewModel.revoiceTapSentence(roleId, instruction, pronunciation)
                },
                onCancelRevoice = speechViewModel::cancelOperation,
                allowSkipRole = false,
                takes = tap.takes,
                adoptedTakeIndex = tap.adoptedTakeIndex,
                onPreviewTake = { take -> speechViewModel.playCachedSpeech(take.audioPath) },
                onAdoptTake = { idx, take -> speechViewModel.adoptTapTake(idx, take) }
            )
        }
    }
    session.voiceCatalog?.let { catalog ->
        val tap = speechState.tapSpeak
        if (tap == null) {
            session.voiceCatalog = null
        } else {
            val choices = if (tap.engine == AudiobookEngine.SYSTEM) {
                listOf(
                    VoiceChoice("", stringResource(R.string.reader_speak_follow_default_voice))
                ) + catalog.system.map { VoiceChoice(it.id, it.name, it.description) }
            } else {
                catalog.ai.map { VoiceChoice(it.voiceId, it.displayName, it.tags) }.distinctBy { it.id }
            }
            VoiceChoiceDialog(
                title = stringResource(R.string.reader_speak_change_voice_title, tap.speakerLabel),
                choices = choices,
                selectedId = tap.voiceId,
                onSelect = { id ->
                    session.voiceCatalog = null
                    speechViewModel.changeTapVoice(id, tap.engine)
                },
                onDismiss = { session.voiceCatalog = null }
            )
        }
    }
}
