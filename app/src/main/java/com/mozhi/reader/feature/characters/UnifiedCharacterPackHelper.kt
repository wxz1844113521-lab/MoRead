package com.mozhi.reader.feature.characters

import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.vision.CharacterAppearanceSplitter
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.CharacterCardPack
import com.mozhi.reader.core.illustration.vision.splitAliasTokens
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.AudiobookRoleKind
import java.util.UUID

internal data class CharacterPackImportCounts(val added: Int, val updated: Int)

internal fun encodeCharacterCardPack(cards: List<UnifiedCharacterCard>): Pair<Int, String> {
    val entries = cards.filterNot { it.isNarrator }.map { it.toPackEntry() }
    return entries.size to CharacterCardPack.encode(CharacterCardPack(exportedAt = System.currentTimeMillis(), cards = entries))
}

internal fun UnifiedCharacterCard.toVoiceBindingDraft(engine: String, voiceId: String) = UnifiedCharacterDraft(
    characterKey = characterKey,
    name = name,
    aliases = aliases,
    gender = gender,
    permanentAppearance = permanentAppearance,
    defaultOutfit = defaultOutfit,
    outfitCleared = outfitCleared,
    appearanceLocked = appearanceLocked,
    referenceIds = referenceIds,
    voiceEngine = engine,
    voiceId = voiceId,
    audiobookRoleId = audiobookRoleId
)

internal suspend fun syncCharacterVoiceBinding(
    bookId: Long,
    characterKey: String,
    draft: UnifiedCharacterDraft,
    isNarrator: Boolean,
    audiobookRepository: AudiobookRepository
) {
    val roles = audiobookRepository.getRoles(bookId)
    val matched = draft.audiobookRoleId?.let { id -> roles.firstOrNull { it.id == id } }
        ?: matchAudiobookRole(characterKey, draft.name, draft.aliases, roles)
    val engine = draft.voiceEngine.ifBlank { AudiobookEngine.AI.name }
    if (matched != null) {
        val updated = matched.copy(
            name = draft.name.trim(),
            aliases = draft.aliases.trim(),
            gender = draft.gender,
            engine = engine,
            voiceId = draft.voiceId,
            characterKey = if (isNarrator) matched.characterKey else characterKey
        )
        if (updated.engine != matched.engine || updated.voiceId != matched.voiceId) {
            audiobookRepository.updateCasting(listOf(updated))
        }
        audiobookRepository.updateRole(updated)
        if (!isNarrator && matched.characterKey != characterKey) {
            audiobookRepository.bindRoleToCharacter(bookId, updated.id, characterKey)
        }
    } else if (!isNarrator) {
        val created = audiobookRepository.addRole(
            AudiobookRoleEntity(
                bookId = bookId,
                name = draft.name.trim(),
                aliases = draft.aliases.trim(),
                kind = AudiobookRoleKind.CHARACTER.name,
                gender = draft.gender,
                engine = engine,
                voiceId = draft.voiceId,
                color = "#5C6BC0",
                sortOrder = roles.size,
                source = "USER",
                characterKey = characterKey
            )
        )
        audiobookRepository.bindRoleToCharacter(bookId, created.id, characterKey)
    }
}

internal suspend fun importCharacterCardPack(
    bookId: Long,
    rawJson: String,
    workbench: NovelWorkbenchRepository,
    runtime: NovelAiIllustrationRuntime,
    syncVoice: suspend (key: String, draft: UnifiedCharacterDraft) -> Unit
): CharacterPackImportCounts {
    val pack = CharacterCardPack.decode(rawJson.trim())
    var added = 0
    var updated = 0
    val existingChars = workbench.dao.characters(bookId)
    val now = System.currentTimeMillis()
    pack.cards.filter { it.name.isNotBlank() }.forEach { entry ->
        val cleanName = entry.name.trim()
        val existing = existingChars.firstOrNull {
            it.characterKey == entry.characterKey || it.name.trim() == cleanName ||
                splitAliasTokens(it.aliases).contains(cleanName)
        }
        val key = existing?.characterKey ?: entry.characterKey.ifBlank { "import-${UUID.randomUUID()}" }
        if (existing == null) added++ else updated++
        val combined = CharacterAppearanceSplitter.combine(
            entry.permanentAppearance, entry.defaultOutfit, !entry.outfitCleared
        )
        workbench.dao.saveCharacter(
            (existing ?: NovelWorkbenchCharacterEntity(
                bookId = bookId, characterKey = key, name = cleanName, sinceChapter = 0, updatedAt = now
            )).copy(
                name = cleanName, aliases = entry.aliases.ifBlank { existing?.aliases.orEmpty() },
                appearance = combined.ifBlank { existing?.appearance.orEmpty() },
                confirmed = true, appearanceLocked = entry.appearanceLocked, updatedAt = now
            )
        )
        runtime.characterCards.saveCard(
            bookId,
            CharacterCardMeta(
                key, entry.permanentAppearance, entry.defaultOutfit,
                entry.outfitCleared, entry.referenceIds, entry.gender, now
            )
        )
        if (entry.voiceId.isNotBlank()) {
            syncVoice(key, entry.toDraft(key, cleanName))
        }
    }
    return CharacterPackImportCounts(added, updated)
}
