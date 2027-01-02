package com.mozhi.reader.feature.reader

import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.LibraryRepository

/**
 * Best-effort sync from an in-place reader/stage tune back to the matching audiobook script
 * segment so speaker and performance notes stay aligned without wiping paid audio prematurely.
 */
internal suspend fun syncTapTuneToScriptSegment(
    audiobookRepository: AudiobookRepository,
    library: LibraryRepository,
    bookId: Long,
    chapterIndex: Int,
    spokenText: String,
    roleId: Long?,
    instruction: String?,
    newAudioPath: String?
) {
    runCatching {
        val segments = audiobookRepository.getSegments(bookId, chapterIndex)
        if (segments.isEmpty()) return
        val chapter = library.getChapters(bookId).firstOrNull { it.chapterIndex == chapterIndex } ?: return
        val body = library.readChapterText(bookId, chapter)
        val needle = spokenText.trim()
        if (needle.isEmpty()) return
        val matched = segments.firstOrNull { seg ->
            val raw = body.substring(
                seg.startCharOffset.coerceIn(0, body.length),
                seg.endCharOffset.coerceIn(0, body.length)
            ).trim()
            raw == needle || (needle.length >= 4 && raw.contains(needle))
        } ?: return
        val existingEvents = com.mozhi.reader.ai.audiobook.InlineVoiceEventCodec.decode(matched.instruction)
        val editedEvents = com.mozhi.reader.ai.audiobook.InlineVoiceEventCodec.decode(instruction)
        val cleanCue = com.mozhi.reader.ai.audiobook.PerformanceDirector.stripStylePrefix(instruction)
            .takeIf(String::isNotEmpty)
        val preservedInstruction = com.mozhi.reader.ai.audiobook.InlineVoiceEventCodec.encode(
            cleanCue,
            editedEvents.ifEmpty { existingEvents }
        )
        val next = matched.copy(
            roleId = roleId ?: matched.roleId,
            instruction = preservedInstruction,
            audioPath = newAudioPath ?: matched.audioPath
        )
        if (newAudioPath != null) audiobookRepository.updateProducedSegment(next)
        else audiobookRepository.updateSegment(next)
    }
}
