package com.mozhi.reader.ai.listen

import com.mozhi.reader.ai.audiobook.PerformanceDirector
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.SegmentVoiceTake
import com.mozhi.reader.core.speech.SegmentVoiceTakeStore
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.core.speech.TheaterSettingsStore
import com.mozhi.reader.core.speech.TtsApiProvider
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.VoiceArchetype
import com.mozhi.reader.core.speech.filterVoicesForProvider
import com.mozhi.reader.core.speech.formatVoiceDisplayTags
import com.mozhi.reader.feature.reader.ReaderSelectionMediaViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MoonDockAuditFixesTest {

    @Test
    fun ambientMutesOnPauseAndRestoresOnResume() {
        assertEquals(0f, resolveAmbientTargetGain(active = true, paused = true, speaking = false, baseVolume = 0.6f, sceneOff = false), 0.0001f)
        assertEquals(0f, resolveAmbientTargetGain(active = false, paused = false, speaking = false, baseVolume = 0.6f, sceneOff = false), 0.0001f)
        assertEquals(0f, resolveAmbientTargetGain(active = true, paused = false, speaking = false, baseVolume = 0.6f, sceneOff = true), 0.0001f)
        val ducked = resolveAmbientTargetGain(active = true, paused = false, speaking = true, baseVolume = 0.6f, sceneOff = false)
        val idle = resolveAmbientTargetGain(active = true, paused = false, speaking = false, baseVolume = 0.6f, sceneOff = false)
        assertTrue("Speaking should duck ambience below idle gain", ducked in 0.01f..idle)
        assertEquals(0.6f, idle, 0.0001f)
    }

    @Test
    fun customAmbientTrackSwitchesWhenNewFileImported() {
        assertTrue(shouldSwitchCustomAudioTrack(hasPlayer = false, playingPath = "", requestedPath = "/a.mp3"))
        assertFalse(shouldSwitchCustomAudioTrack(hasPlayer = true, playingPath = "/a.mp3", requestedPath = "/a.mp3"))
        assertTrue(shouldSwitchCustomAudioTrack(hasPlayer = true, playingPath = "/a.mp3", requestedPath = "/b.mp3"))
    }

    @Test
    fun providerFilterIsolatesOtherProviderVoicesAndKeepsLegacyBlankHint() {
        val voices = listOf(
            TtsVoiceEntity(voiceId = "mm_1", displayName = "MiniMax", providerHint = "MINIMAX_CN"),
            TtsVoiceEntity(voiceId = "fish_1", displayName = "Fish", providerHint = "FISH_AUDIO"),
            TtsVoiceEntity(voiceId = "legacy_1", displayName = "Legacy", providerHint = "")
        )
        val filtered = filterVoicesForProvider(voices, "MINIMAX_CN")
        assertEquals(listOf("mm_1", "legacy_1"), filtered.map { it.voiceId })
        assertEquals(3, filterVoicesForProvider(voices, null).size)
    }

    @Test
    fun formatVoiceDisplayTagsLocalizesArchetypesAndHidesRawPoolPrefix() {
        val labels = formatVoiceDisplayTags("pool:male_youth,温暖,pool:unknown_future,叙事") { arch ->
            when (arch) {
                VoiceArchetype.MALE_YOUTH -> "男 · 青年"
                else -> arch.name
            }
        }
        assertEquals(listOf("男 · 青年", "温暖", "叙事"), labels)
        assertTrue(labels.none { it.startsWith("pool:") })
    }

    @Test
    fun coldStartTapSpeakReadsPersistedTheaterStyleAndEncodesDirection() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            ActiveNarrationStyle.current = NarrationStyle.NATURAL
            val ttsStore = mockk<TtsSettingsStore>(relaxed = true)
            coEvery { ttsStore.current() } returns TtsSettings(
                engineMode = TtsEngineMode.AI,
                aiProvider = TtsApiProvider.MINIMAX_CN,
                aiVoiceId = "v1"
            )
            val theaterStore = mockk<TheaterSettingsStore>(relaxed = true)
            coEvery { theaterStore.current() } returns TheaterSettings(narrationStyle = NarrationStyle.THEATER)
            val media = mockk<com.mozhi.reader.ai.media.AiMediaGenerationService>(relaxed = true)
            var capturedInstruction: String? = null
            coEvery {
                media.synthesizeSpeech(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            } answers {
                capturedInstruction = arg(6)
                throw IllegalStateException("stop-after-capture")
            }
            val speaker = mockk<SystemTtsSpeaker>(relaxed = true)
            every { speaker.isSpeaking } returns MutableStateFlow(false)
            val model = ReaderSelectionMediaViewModel(
                mediaService = media,
                ttsSettingsStore = ttsStore,
                systemTtsSpeaker = speaker,
                listenEngine = mockk(relaxed = true),
                audiobookRepository = mockk(relaxed = true),
                ttsVoiceRepository = mockk(relaxed = true),
                library = mockk(relaxed = true),
                theaterSettingsStore = theaterStore,
                takeStore = SegmentVoiceTakeStore.inMemory()
            )
            model.speakSentence(bookId = 1L, chapterIndex = 0, text = "你好", speaker = "林晚")
            testScheduler.advanceUntilIdle()
            assertEquals(NarrationStyle.THEATER, ActiveNarrationStyle.current)
            assertEquals(PerformanceDirector.encodeWithStyle(null, NarrationStyle.THEATER), capturedInstruction)
        } finally {
            ActiveNarrationStyle.current = NarrationStyle.NATURAL
            Dispatchers.resetMain()
        }
    }

    @Test
    fun prepareTapLineRestoresLastTunedInstructionAndTakes() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val store = SegmentVoiceTakeStore.inMemory()
            val key = SegmentVoiceTakeStore.tapKey(1L, 0, "雨停了。")
            store.recordTake(key, SegmentVoiceTake("t1", "/t1.mp3", "林晚", 2L, "轻声慢说"))
            store.recordTake(key, SegmentVoiceTake("t2", "/t2.mp3", "林晚", 2L, "略带哽咽"))
            val speaker = mockk<SystemTtsSpeaker>(relaxed = true)
            every { speaker.isSpeaking } returns MutableStateFlow(false)
            val ttsStore = mockk<TtsSettingsStore>(relaxed = true)
            coEvery { ttsStore.current() } returns TtsSettings()
            val model = ReaderSelectionMediaViewModel(
                mediaService = mockk(relaxed = true),
                ttsSettingsStore = ttsStore,
                systemTtsSpeaker = speaker,
                listenEngine = mockk(relaxed = true),
                audiobookRepository = mockk(relaxed = true),
                ttsVoiceRepository = mockk(relaxed = true),
                library = mockk(relaxed = true),
                theaterSettingsStore = mockk(relaxed = true),
                takeStore = store
            )
            val prepared = model.prepareTapLine(1L, 0, "雨停了。", "林晚")
            assertEquals("略带哽咽", prepared.instruction)
            assertEquals(2, prepared.takes.size)
            assertEquals(1, prepared.adoptedTakeIndex)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun seedAndRecordProtectsPreviousPaidAudioWhenRevoiceNotCalledOrFails() = runTest {
        val store = SegmentVoiceTakeStore.inMemory()
        val key = SegmentVoiceTakeStore.scriptKey(7L, 2, 99L)
        val legacy = SegmentVoiceTake("old", "/old.mp3", "林晚", 1L, "平静")
        val updated = store.seedAndRecord(key, legacy, SegmentVoiceTake("new", "/new.mp3", "林晚", 1L, "低声"))
        assertEquals(listOf("/old.mp3", "/new.mp3"), updated.map { it.audioPath })
        assertEquals(1, store.getSelectedIndex(key))
        // User can switch right back to legacy audio at zero cost.
        val reverted = store.selectTake(key, 0)
        assertEquals("/old.mp3", reverted?.audioPath)
        assertEquals(0, store.getSelectedIndex(key))
        assertNull(store.selectTake(key, 99))
    }
}
