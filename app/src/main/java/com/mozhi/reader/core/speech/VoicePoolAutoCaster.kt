package com.mozhi.reader.core.speech

import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.AudiobookRoleKind
import javax.inject.Inject
import javax.inject.Singleton

data class VoicePoolFillResult(
    val filledCount: Int,
    val poolEmpty: Boolean
)

/**
 * Shared zero-config auto-casting helper invoked both by the book role page's
 * one-tap fill button and automatically when new characters appear.
 * Always filters the voice pool by the active AI provider (preserving blank legacy hints).
 */
@Singleton
class VoicePoolAutoCaster @Inject constructor(
    private val voiceRepository: TtsVoiceRepository,
    private val audiobookRepository: AudiobookRepository,
    private val ttsSettingsStore: TtsSettingsStore
) {
    /** Assigns unused voices from the current provider's 11-class pool to unassigned roles. */
    suspend fun fillMissingForBook(bookId: Long): VoicePoolFillResult {
        val providerName = ttsSettingsStore.current().aiProvider.name.also { ActiveAiProvider.current = it }
        val pool = filterVoicesForProvider(voiceRepository.getVoices(), providerName)
        if (pool.isEmpty()) return VoicePoolFillResult(filledCount = 0, poolEmpty = true)
        val roles = audiobookRepository.getRoles(bookId)
        val updates = VoicePoolAllocator.fillMissing(roles, pool, skipNarrator = true)
            .map { role -> role.copy(engine = AudiobookEngine.AI.name) }
        if (updates.isNotEmpty()) {
            audiobookRepository.updateCasting(updates)
        }
        return VoicePoolFillResult(filledCount = updates.size, poolEmpty = false)
    }

    /** Picks a non-colliding voice for a freshly discovered character without blocking on gaps. */
    suspend fun pickForNewRole(
        bookId: Long,
        role: AudiobookRoleEntity,
        extraUsedVoiceIds: Set<String> = emptySet()
    ): String {
        if (role.kind == AudiobookRoleKind.NARRATOR.name) return role.voiceId
        if (role.voiceId.isNotBlank()) return role.voiceId
        val providerName = ttsSettingsStore.current().aiProvider.name.also { ActiveAiProvider.current = it }
        val pool = filterVoicesForProvider(voiceRepository.getVoices(), providerName)
        if (pool.isEmpty()) return ""
        val used = audiobookRepository.getRoles(bookId)
            .mapNotNull { it.voiceId.takeIf(String::isNotBlank) }
            .toSet() + extraUsedVoiceIds
        return VoicePoolAllocator.allocate(role, pool, used)?.voiceId.orEmpty()
    }
}
