package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.audiobook.PerformanceDirector
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.SegmentVoiceTakeStore
import com.mozhi.reader.core.speech.TapSentenceVoiceResolver
import com.mozhi.reader.core.speech.TheaterSettingsStore
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettingsStore

/** Silently pre-synthesizes one upcoming line into the shared speech cache (AI mode only). */
internal suspend fun prefetchTapLineToCache(
    bookId: Long,
    chapterIndex: Int,
    text: String,
    speaker: String?,
    characterKey: String?,
    ttsSettingsStore: TtsSettingsStore,
    audiobookRepository: AudiobookRepository,
    takeStore: SegmentVoiceTakeStore,
    theaterSettingsStore: TheaterSettingsStore,
    mediaService: AiMediaGenerationService
) {
    runCatching {
        val settings = ttsSettingsStore.current()
        if (settings.engineMode != TtsEngineMode.AI) return@runCatching
        val roles = runCatching { audiobookRepository.getRoles(bookId) }.getOrDefault(emptyList())
        val picked = TapSentenceVoiceResolver.resolve(speaker, roles, settings, characterKey)
        if (picked.engine == AudiobookEngine.SYSTEM) return@runCatching
        val takeKey = SegmentVoiceTakeStore.tapKey(bookId, chapterIndex, text)
        val savedTakes = runCatching { takeStore.getTakes(takeKey) }.getOrDefault(emptyList())
        val savedIdx = if (savedTakes.isEmpty()) -1 else runCatching { takeStore.getSelectedIndex(takeKey) }.getOrDefault(savedTakes.lastIndex)
        val savedInstruction = savedTakes.getOrNull(savedIdx)?.instruction.orEmpty()
        val theater = theaterSettingsStore.current().also {
            ActiveNarrationStyle.current = it.narrationStyle
            com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs.syncFrom(it)
        }
        val narrationStyle = theater.narrationStyle
        mediaService.synthesizeSpeech(
            bookId = bookId,
            text = text,
            voiceId = picked.voiceId.takeIf(String::isNotBlank) ?: settings.aiVoiceId.takeIf(String::isNotBlank),
            speed = settings.aiSpeed.takeIf { it != 1f },
            volume = settings.aiVolume.takeIf { it != 1f },
            pitch = settings.aiPitch.takeIf { it != 0 },
            instruction = PerformanceDirector.encodeWithStyle(savedInstruction.takeIf(String::isNotBlank), narrationStyle)
        )
    }
}

/** Resolves the chapter char offset for starting continuous reading at the tapped sentence. */
internal suspend fun resolveTapLineOffset(
    library: LibraryRepository,
    bookId: Long,
    chapterIndex: Int,
    lineText: String
): Int? {
    val chapter = runCatching { library.getChapters(bookId) }.getOrDefault(emptyList()).getOrNull(chapterIndex) ?: return null
    val body = runCatching { library.readChapterText(bookId, chapter) }.getOrNull() ?: return null
    return body.indexOf(lineText.take(24)).coerceAtLeast(0)
}
