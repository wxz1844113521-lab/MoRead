package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.vision.StoryLookStore
import com.mozhi.reader.core.illustration.vision.applyStoryLookPatch
import com.mozhi.reader.core.library.effectiveLookForChapter
import com.mozhi.reader.core.retrieval.ReadingScope

/**
 * Builds the host character candidates for a chapter:
 * - locked, confirmed characters keep today's hard-reference behaviour;
 * - when [includeSoftCharacters] is true, automatically extracted characters with a non-empty
 *   appearance are appended as soft references (not locked), with their latest [StoryLookPatch]
 *   delta applied on top of the base appearance.
 */
internal fun buildHostCharacters(
    bookId: Long,
    chapterIndex: Int,
    entities: List<NovelWorkbenchCharacterEntity>,
    looks: List<LookSpec>,
    scope: ReadingScope,
    includeSoftCharacters: Boolean,
    storyLooks: StoryLookStore
): List<HostCharacter> {
    fun patchFor(key: String) = if (includeSoftCharacters) storyLooks.patch(bookId, key) else null
    val locked = entities.filter {
        it.confirmed && it.appearanceLocked && it.appearance.isNotBlank() && scope.allowsPosition(it.sinceChapter, 0)
    }.map { character ->
        val patch = patchFor(character.characterKey)
        val appearances = looks.filter {
            it.characterKey == character.characterKey && it.natural.ifBlank { it.tags }.isNotBlank() &&
                scope.allowsPosition(it.sinceChapter, 0)
        }.effectiveLookForChapter(chapterIndex)?.let { look ->
            val patched = if (patch == null) look else look.copy(
                natural = applyStoryLookPatch(look.natural.ifBlank { look.tags }, patch, false, false)
            )
            listOf(patched)
        }.orEmpty()
        HostCharacter(character.characterKey, character.name, appearances, true)
    }.filter { it.appearances.isNotEmpty() }
    if (!includeSoftCharacters) return locked
    val lockedKeys = locked.mapTo(mutableSetOf()) { it.key }
    val soft = entities.asSequence()
        .filter {
            it.confirmed && !it.appearanceLocked && it.appearance.isNotBlank() &&
                it.characterKey !in lockedKeys && scope.allowsPosition(it.sinceChapter, 0)
        }
        .mapNotNull { character ->
            val appearance = applyStoryLookPatch(character.appearance, patchFor(character.characterKey), false, false)
            if (appearance.isBlank()) return@mapNotNull null
            val look = LookSpec(
                id = "soft-${character.characterKey}",
                characterKey = character.characterKey,
                name = character.name,
                sinceChapter = character.sinceChapter,
                natural = appearance,
                source = "manual"
            )
            HostCharacter(character.characterKey, character.name, listOf(look), false)
        }.toList()
    return locked + soft
}