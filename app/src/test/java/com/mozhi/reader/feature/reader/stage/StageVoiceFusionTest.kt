package com.mozhi.reader.feature.reader.stage

import com.mozhi.reader.core.speech.TtsApiProvider
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.core.stage.BeatKind
import com.mozhi.reader.core.stage.SourceRange
import com.mozhi.reader.core.stage.StageBeat
import com.mozhi.reader.core.stage.StageSource
import com.mozhi.reader.core.stage.StageSpeaker
import com.mozhi.reader.core.stage.StageVoiceClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StageVoiceFusionTest {

    private fun beat(
        kind: BeatKind,
        text: String,
        start: Int,
        end: Int = start + text.length,
        speaker: String? = null
    ) = StageBeat(
        kind = kind,
        text = text,
        range = SourceRange(start, end),
        speaker = speaker?.let { StageSpeaker(it, 1f, StageSource.RULE) }
    )

    @Test
    fun speakableBeatSupportsDialogueThoughtAndNarrationOnly() {
        assertTrue(isSpeakableStageBeat(beat(BeatKind.DIALOGUE, "你终于来了。", 0, speaker = "林晚")))
        assertTrue(isSpeakableStageBeat(beat(BeatKind.THOUGHT, "雨声越来越近了。", 10, speaker = "林晚")))
        assertTrue(isSpeakableStageBeat(beat(BeatKind.NARRATION, "檐角的铜铃轻轻响了一声。", 20)))

        assertFalse(isSpeakableStageBeat(beat(BeatKind.DIALOGUE, "   ", 0, speaker = "林晚")))
        assertFalse(isSpeakableStageBeat(beat(BeatKind.BREAK, "", 30, 31)))
        assertFalse(isSpeakableStageBeat(beat(BeatKind.TITLE, "第一章 听雨", 0)))
        assertFalse(isSpeakableStageBeat(beat(BeatKind.SFX, "轰隆！", 40)))
        assertFalse(isSpeakableStageBeat(beat(BeatKind.SYSTEM, "经验 +10", 50)))
        assertFalse(isSpeakableStageBeat(beat(BeatKind.NOTE, "注：古剑名", 60)))
        assertFalse(isSpeakableStageBeat(null))
    }

    @Test
    fun finishedAudiobookClipTakesPriorityOverLiveTtsToPreventDoubleBilling() {
        val line = beat(BeatKind.DIALOGUE, "走吧，趁天还没黑。", 100, 110, speaker = "林玄言")
        val clip = StageVoiceClip(start = 100, end = 110, path = "/tmp/clip.mp3", millis = 1800)

        val source = resolveStageVoiceSource(
            beat = line,
            chapterVoice = listOf(clip),
            voiceOverEnabled = false,
            liveFollowEnabled = true,
            bookId = 7L,
            chapterIndex = 2,
            characterKeyForSpeaker = { "lin" }
        )
        assertTrue("Expected AudiobookClips priority over LiveTts", source is StageVoiceSource.AudiobookClips)
        assertEquals(listOf(clip), (source as StageVoiceSource.AudiobookClips).clips)
    }

    @Test
    fun liveFollowFallsBackToLiveTtsWhenNoAudiobookClipExists() {
        val narration = beat(BeatKind.NARRATION, "长廊尽头的灯火微微摇晃。", 200, 213)
        val source = resolveStageVoiceSource(
            beat = narration,
            chapterVoice = emptyList(),
            voiceOverEnabled = true,
            liveFollowEnabled = true,
            bookId = 9L,
            chapterIndex = 3
        )
        assertTrue(source is StageVoiceSource.LiveTts)
        val target = (source as StageVoiceSource.LiveTts).target
        assertEquals(9L, target.bookId)
        assertEquals(3, target.chapterIndex)
        assertEquals("长廊尽头的灯火微微摇晃。", target.text)
        assertNull(target.speaker)
    }

    @Test
    fun silentReturnedWhenFollowDisabledAndNoClipsMatch() {
        val dialogue = beat(BeatKind.DIALOGUE, "等等我。", 0, 4, speaker = "小塘")
        val source = resolveStageVoiceSource(
            beat = dialogue,
            chapterVoice = emptyList(),
            voiceOverEnabled = true,
            liveFollowEnabled = false,
            bookId = 1L,
            chapterIndex = 0
        )
        assertTrue(source is StageVoiceSource.Silent)
    }

    @Test
    fun upcomingPrefetchSkipsNonSpeakableFinishedClipsAndDuplicates() {
        val beats = listOf(
            beat(BeatKind.NARRATION, "当前句。", 0, 4),
            beat(BeatKind.BREAK, "", 4, 5),
            beat(BeatKind.SFX, "啪！", 5, 7),
            beat(BeatKind.DIALOGUE, "已经有成品配音。", 10, 18, speaker = "甲"),
            beat(BeatKind.THOUGHT, "下一句独白。", 20, 26, speaker = "乙"),
            beat(BeatKind.THOUGHT, "下一句独白。", 27, 33, speaker = "乙"),
            beat(BeatKind.NARRATION, "再下一句旁白。", 40, 47),
            beat(BeatKind.DIALOGUE, "超出预加载上限。", 50, 58, speaker = "丙")
        )
        val chapterVoice = listOf(StageVoiceClip(10, 18, "/tmp/done.mp3", 1200))

        val picked = upcomingSpeakableTargets(
            beats = beats,
            currentIndex = 0,
            chapterVoice = chapterVoice,
            bookId = 5L,
            chapterIndex = 1,
            limit = 2,
            characterKeyForSpeaker = { if (it == "乙") "role_b" else null }
        )

        assertEquals(2, picked.size)
        assertEquals("下一句独白。", picked[0].text)
        assertEquals("role_b", picked[0].characterKey)
        assertEquals("再下一句旁白。", picked[1].text)
        assertNull(picked[1].speaker)
    }

    @Test
    fun upcomingPrefetchRespectsAlreadyPrefetchedSet() {
        val beats = listOf(
            beat(BeatKind.NARRATION, "起。", 0, 2),
            beat(BeatKind.DIALOGUE, "第一句。", 10, 14, speaker = "林晚"),
            beat(BeatKind.DIALOGUE, "第二句。", 20, 24, speaker = "赵念")
        )
        val already = setOf("1:${stageSpeakingKey("林晚", "第一句。")}")
        val picked = upcomingSpeakableTargets(
            beats = beats,
            currentIndex = 0,
            chapterVoice = emptyList(),
            bookId = 5L,
            chapterIndex = 1,
            limit = 2,
            alreadyPrefetched = already
        )
        assertEquals(listOf("第二句。"), picked.map { it.text })
    }

    @Test
    fun livePlaybackTrackerGuardsDuplicateStartAndDetectsCompletion() {
        val tracker = StageLivePlaybackTracker()
        assertTrue(tracker.beginBeat("0:0"))
        assertFalse(tracker.beginBeat("0:0"))
        assertTrue(tracker.isWaitingForVoice("0:0", speechBusy = false))
        assertTrue(tracker.markCompletedIfIdle("0:0", speechBusy = false))
        assertFalse(tracker.isWaitingForVoice("0:0", speechBusy = false))
        assertFalse(tracker.beginBeat("0:0"))

        tracker.reset()
        assertTrue(tracker.beginBeat("0:0"))
    }

    @Test
    fun autoAdvanceAndDuckingPoliciesCoverAllVoiceSources() {
        assertEquals(350L, STAGE_VOICE_TAIL_PAUSE_MS)
        assertTrue(shouldStageAutoAdvance(autoOrFollow = true, revealed = true, voiceDone = true, blocked = false))
        assertFalse(shouldStageAutoAdvance(autoOrFollow = true, revealed = true, voiceDone = false, blocked = false))
        assertFalse(shouldStageAutoAdvance(autoOrFollow = true, revealed = true, voiceDone = true, blocked = true))
        assertFalse(shouldStageAutoAdvance(autoOrFollow = false, revealed = true, voiceDone = true, blocked = false))

        assertFalse(shouldDuckStageAmbience(audiobookClipPlaying = false, liveTtsPlaying = false))
        assertTrue(shouldDuckStageAmbience(audiobookClipPlaying = true, liveTtsPlaying = false))
        assertTrue(shouldDuckStageAmbience(audiobookClipPlaying = false, liveTtsPlaying = true))
        assertTrue(shouldDuckStageAmbience(audiobookClipPlaying = true, liveTtsPlaying = true))
    }

    @Test
    fun ttsSpeedWheelHelpersRespectEngineModeAndProviderRange() {
        val sys = TtsSettings(engineMode = TtsEngineMode.SYSTEM, systemRate = 1.0f)
        val updatedSys = applyStageTtsSpeed(sys, 130)
        assertEquals(1.3f, updatedSys.systemRate, 0.001f)
        assertEquals("1.3", formatStageTtsSpeed(updatedSys))

        val eleven = TtsSettings(
            engineMode = TtsEngineMode.AI,
            aiProvider = TtsApiProvider.ELEVENLABS,
            aiModel = "eleven_multilingual_v2",
            aiSpeed = 1.0f
        )
        val options = stageTtsSpeedOptions(eleven) { "$it×" }
        assertNotNull(options.firstOrNull { it.value == 70 })
        assertNotNull(options.firstOrNull { it.value == 120 })
        assertEquals(1.2f, applyStageTtsSpeed(eleven, 180).aiSpeed, 0.001f)
        assertEquals(0.7f, applyStageTtsSpeed(eleven, 50).aiSpeed, 0.001f)
    }
}
