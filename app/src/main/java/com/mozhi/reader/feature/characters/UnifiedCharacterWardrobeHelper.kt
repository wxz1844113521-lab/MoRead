package com.mozhi.reader.feature.characters

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.core.speech.TapVoiceRoleNames

/** Matches a book-wide wardrobe entry to a unified character card (never matches narrators). */
internal fun matchWardrobeEntryForCard(
    card: UnifiedCharacterCard,
    wardrobeEntries: List<CharacterWardrobeEntry>
): CharacterWardrobeEntry? {
    if (card.isNarrator || wardrobeEntries.isEmpty()) return null
    wardrobeEntries.firstOrNull { it.characterKey == card.characterKey }?.let { return it }
    val trimmedName = card.name.trim()
    wardrobeEntries.firstOrNull { it.characterName.trim() == trimmedName }?.let { return it }
    return wardrobeEntries.firstOrNull { entry ->
        TapVoiceRoleNames.matches(card.name, card.aliases, entry.characterName) ||
            TapVoiceRoleNames.matches(card.name, card.aliases, entry.characterKey)
    }
}

/** Attaches matching wardrobe entries to a list of unified character cards. */
internal fun applyWardrobeToCards(
    cards: List<UnifiedCharacterCard>,
    wardrobeEntries: List<CharacterWardrobeEntry>
): List<UnifiedCharacterCard> {
    if (wardrobeEntries.isEmpty()) return cards.map { it.copy(wardrobeEntry = null) }
    return cards.map { card ->
        card.copy(wardrobeEntry = matchWardrobeEntryForCard(card, wardrobeEntries))
    }
}

/**
 * Optimistically updates the preferred outfit choice inside cached wardrobe entries so the UI
 * reflects the tap immediately before the reactive stage status stream emits back.
 */
internal fun updateWardrobePreferredLocal(
    entries: List<CharacterWardrobeEntry>,
    characterKey: String,
    signature: String?
): List<CharacterWardrobeEntry> = entries.map { entry ->
    if (entry.characterKey != characterKey) {
        entry
    } else {
        entry.copy(
            preferredChoice = signature,
            items = entry.items.map { item ->
                item.copy(isPreferred = signature != null && item.signature == signature)
            }
        )
    }
}

internal suspend fun persistWardrobeOutfitChoice(
    context: Context,
    novelStageRepository: NovelStageRepository,
    bookId: Long,
    characterKey: String,
    signature: String?
): String {
    novelStageRepository.setPreferredOutfit(bookId, characterKey, signature)
    return context.getString(
        if (signature == null) R.string.wc_outfit_reset_notice else R.string.wc_outfit_switched_notice
    )
}

internal data class WardrobeDrawOutcome(
    val notice: String? = null,
    val error: String? = null
)

internal suspend fun executeWardrobeOutfitDraw(
    context: Context,
    novelStageRepository: NovelStageRepository,
    bookId: Long,
    pending: NovelPendingOutfit
): WardrobeDrawOutcome {
    val result = novelStageRepository.confirmOutfitSprite(bookId, pending)
    val firstFailure = result.failures.firstOrNull()?.second
    return when {
        firstFailure != null -> WardrobeDrawOutcome(error = firstFailure)
        result.generatedCount > 0 -> WardrobeDrawOutcome(notice = context.getString(R.string.wc_outfit_draw_done))
        else -> WardrobeDrawOutcome(notice = context.getString(R.string.wc_outfit_draw_empty))
    }
}
