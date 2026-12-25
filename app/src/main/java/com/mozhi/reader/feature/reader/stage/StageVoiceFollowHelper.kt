package com.mozhi.reader.feature.reader.stage

import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.core.stage.BeatKind
import com.mozhi.reader.core.stage.StageBeat
import com.mozhi.reader.core.stage.StageVoice
import com.mozhi.reader.core.stage.StageVoiceClip
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.floatToHundredths
import com.mozhi.reader.ui.components.formatDecimalFactor
import kotlin.math.roundToInt

/** Half-beat breathing pause after speech ends before auto/follow advances to the next beat. */
internal const val STAGE_VOICE_TAIL_PAUSE_MS = 350L

/** Short debounce before background prefetching so rapid taps do not waste synthesis calls. */
internal const val STAGE_PREFETCH_DEBOUNCE_MS = 180L

/** Startup grace window waiting for System/AI TTS to flip into working/playing. */
internal const val STAGE_TTS_START_TIMEOUT_MS = 1_800L

/** Resolved speech input for one Stage beat (dialogue, thought, or narration). */
internal data class StageSpeechTarget(
    val bookId: Long,
    val chapterIndex: Int,
    val text: String,
    val speaker: String?,
    val characterKey: String? = null
) {
    val key: String get() = stageSpeakingKey(speaker, text)
}

/**
 * Audio source priority for a Stage beat:
 * 1. Finished audiobook clips win whenever present (prevents duplicate billing).
 * 2. Live TTS kicks in for follow-read / auto+voice-over when no finished clips exist.
 * 3. Silent otherwise.
 */
internal sealed interface StageVoiceSource {
    data class AudiobookClips(val clips: List<StageVoiceClip>) : StageVoiceSource
    data class LiveTts(val target: StageSpeechTarget) : StageVoiceSource
    data object Silent : StageVoiceSource
}

/** Dialogue, inner monologue/thought, and prose narration are all directly speakable on Stage. */
internal fun isSpeakableStageBeat(beat: StageBeat?): Boolean {
    if (beat == null || beat.text.isBlank()) return false
    return when (beat.kind) {
        BeatKind.DIALOGUE, BeatKind.THOUGHT, BeatKind.NARRATION -> true
        else -> false
    }
}

/** Builds a [StageSpeechTarget] for any speakable Stage beat. */
internal fun stageSpeechTargetFor(
    beat: StageBeat?,
    bookId: Long,
    chapterIndex: Int,
    characterKeyForSpeaker: (String) -> String? = { null }
): StageSpeechTarget? {
    if (!isSpeakableStageBeat(beat)) return null
    val safeBeat = requireNotNull(beat)
    val speaker = safeBeat.speaker?.label?.takeIf(String::isNotBlank)
    return StageSpeechTarget(
        bookId = bookId,
        chapterIndex = chapterIndex,
        text = safeBeat.text.trim(),
        speaker = speaker,
        characterKey = speaker?.let(characterKeyForSpeaker)
    )
}

/**
 * Resolves what should play when [beat] enters on Stage.
 * Finished audiobook clips always take precedence over live synthesis to avoid double billing.
 */
internal fun resolveStageVoiceSource(
    beat: StageBeat?,
    chapterVoice: List<StageVoiceClip>,
    voiceOverEnabled: Boolean,
    liveFollowEnabled: Boolean,
    bookId: Long,
    chapterIndex: Int,
    characterKeyForSpeaker: (String) -> String? = { null }
): StageVoiceSource {
    if (beat == null) return StageVoiceSource.Silent
    val clips = if (voiceOverEnabled || liveFollowEnabled) {
        StageVoice.clipsFor(beat, chapterVoice)
    } else {
        emptyList()
    }
    if (clips.isNotEmpty()) return StageVoiceSource.AudiobookClips(clips)
    if (!liveFollowEnabled) return StageVoiceSource.Silent
    val target = stageSpeechTargetFor(beat, bookId, chapterIndex, characterKeyForSpeaker)
        ?: return StageVoiceSource.Silent
    return StageVoiceSource.LiveTts(target)
}

/**
 * Picks up to [limit] upcoming speakable beats for silent background prefetching.
 * Skips non-speakable beats, beats already backed by finished audiobook clips,
 * and duplicate (speaker, text) entries.
 */
internal fun upcomingSpeakableTargets(
    beats: List<StageBeat>,
    currentIndex: Int,
    chapterVoice: List<StageVoiceClip>,
    bookId: Long,
    chapterIndex: Int,
    limit: Int = 2,
    alreadyPrefetched: Set<String> = emptySet(),
    characterKeyForSpeaker: (String) -> String? = { null }
): List<StageSpeechTarget> {
    if (limit <= 0 || currentIndex >= beats.lastIndex) return emptyList()
    val start = (currentIndex + 1).coerceAtLeast(0)
    val seen = HashSet<String>(alreadyPrefetched)
    val out = ArrayList<StageSpeechTarget>(limit)
    for (idx in start..beats.lastIndex) {
        val candidate = beats[idx]
        if (!isSpeakableStageBeat(candidate)) continue
        if (StageVoice.clipsFor(candidate, chapterVoice).isNotEmpty()) continue
        val target = stageSpeechTargetFor(candidate, bookId, chapterIndex, characterKeyForSpeaker) ?: continue
        val dedupeKey = "$chapterIndex:${target.key}"
        if (!seen.add(dedupeKey)) continue
        out += target
        if (out.size >= limit) break
    }
    return out
}

/** Returns true when auto/follow playback should advance after [beatKey] settles. */
internal fun shouldStageAutoAdvance(
    autoOrFollow: Boolean,
    revealed: Boolean,
    voiceDone: Boolean,
    blocked: Boolean
): Boolean = autoOrFollow && revealed && voiceDone && !blocked

/** Computes Stage ambience ducking state from all speech sources (audiobook, manual tap, live follow). */
internal fun shouldDuckStageAmbience(
    audiobookClipPlaying: Boolean,
    liveTtsPlaying: Boolean
): Boolean = audiobookClipPlaying || liveTtsPlaying

/**
 * Tracks whether live TTS playback for a beat actually started and finished,
 * preventing premature auto-advance before asynchronous synthesis begins.
 */
internal class StageLivePlaybackTracker {
    var startedBeatKey: String? = null
        private set
    var completedBeatKey: String? = null
        private set

    fun beginBeat(beatKey: String): Boolean {
        if (startedBeatKey == beatKey || completedBeatKey == beatKey) return false
        startedBeatKey = beatKey
        return true
    }

    fun markCompletedIfIdle(beatKey: String, speechBusy: Boolean): Boolean {
        if (startedBeatKey == beatKey && !speechBusy) {
            completedBeatKey = beatKey
            return true
        }
        return false
    }

    fun isWaitingForVoice(beatKey: String, speechBusy: Boolean): Boolean =
        completedBeatKey != beatKey && (startedBeatKey == beatKey || speechBusy)

    fun reset() {
        startedBeatKey = null
        completedBeatKey = null
    }
}

/** Returns active global TTS speed matching the current engine mode (system vs AI). */
internal fun stageTtsSpeedValue(settings: TtsSettings): Float =
    if (settings.engineMode == TtsEngineMode.SYSTEM) settings.systemRate else settings.aiSpeed

/** Returns supported global TTS speed range matching the current engine mode. */
internal fun stageTtsSpeedRange(settings: TtsSettings): ClosedFloatingPointRange<Float> =
    if (settings.engineMode == TtsEngineMode.SYSTEM) 0.5f..2.0f else settings.aiSpeedRange

/** Builds discrete wheel options (0.1x steps) for the Stage sound tab speed picker. */
internal fun stageTtsSpeedOptions(
    settings: TtsSettings,
    formatValue: (String) -> String
): List<MoReadWheelOption> {
    val range = stageTtsSpeedRange(settings)
    val start = (range.start * 10f).roundToInt()
    val end = (range.endInclusive * 10f).roundToInt()
    return (start..end).map { tenth ->
        val hundredths = tenth * 10
        MoReadWheelOption(
            value = hundredths,
            label = formatValue(formatDecimalFactor(hundredths))
        )
    }
}

/** Applies a wheel-selected speed (in hundredths, e.g. 120 = 1.2x) onto [TtsSettings]. */
internal fun applyStageTtsSpeed(settings: TtsSettings, scaledHundredths: Int): TtsSettings {
    val range = stageTtsSpeedRange(settings)
    val clamped = (scaledHundredths / 100f).coerceIn(range.start, range.endInclusive)
    return if (settings.engineMode == TtsEngineMode.SYSTEM) {
        settings.copy(systemRate = clamped)
    } else {
        settings.copy(aiSpeed = clamped)
    }
}

/** Helper converting a float speed to the nearest wheel hundredths value. */
internal fun stageTtsSpeedHundredths(settings: TtsSettings): Int =
    floatToHundredths(stageTtsSpeedValue(settings))

/** Formats the Stage speed setting row label value consistently. */
internal fun formatStageTtsSpeed(settings: TtsSettings): String =
    formatDecimalFactor(stageTtsSpeedHundredths(settings))
