package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.listen.ListenEngine
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.TtsVoiceRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 回归：停止朗读会清空队列，暂停标志必须一起复位。
 * 否则紧接着的单句朗读在 playAndWait 里被误判为「连续朗读已暂停」，合成完永远不播。
 */
class ReaderSelectionMediaPauseStateTest {

    @Test
    fun `stopAudio 之后不会残留暂停标志`() {
        Dispatchers.setMain(StandardTestDispatcher())
        try {
            val speaker = mockk<SystemTtsSpeaker>(relaxed = true)
            every { speaker.isSpeaking } returns MutableStateFlow(false)
            val model = ReaderSelectionMediaViewModel(
                mediaService = mockk<AiMediaGenerationService>(relaxed = true),
                ttsSettingsStore = mockk<TtsSettingsStore>(relaxed = true),
                systemTtsSpeaker = speaker,
                listenEngine = mockk<ListenEngine>(relaxed = true),
                audiobookRepository = mockk<AudiobookRepository>(relaxed = true),
                ttsVoiceRepository = mockk<TtsVoiceRepository>(relaxed = true),
                library = mockk<LibraryRepository>(relaxed = true),
                theaterSettingsStore = mockk(relaxed = true),
                takeStore = mockk(relaxed = true)
            )

            model.stopAudio()

            val paused = ReaderSelectionMediaViewModel::class.java
                .getDeclaredField("queuePaused")
                .apply { isAccessible = true }
                .getBoolean(model)
            assertFalse("stopAudio 后暂停标志应为 false，否则单句朗读不会播放", paused)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
