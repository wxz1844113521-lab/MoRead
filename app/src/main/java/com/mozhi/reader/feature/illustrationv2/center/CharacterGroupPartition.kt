package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.characteranalysis.isGenericMinorCharacterName
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity

internal data class CharacterListPartition(
    val primary: List<NovelWorkbenchCharacterEntity>,
    val minor: List<NovelWorkbenchCharacterEntity>
)

/**
 * Prioritizes named characters with valid appearance descriptions (protagonists first, then
 * locked), folding empty/incomplete shells and unlocked non-protagonist generic passerby labels
 * into the bottom minor section.
 */
internal fun partitionCharacterGroups(
    characters: List<NovelWorkbenchCharacterEntity>,
    roles: Map<String, CharacterRole>
): CharacterListPartition {
    val primary = ArrayList<NovelWorkbenchCharacterEntity>()
    val minor = ArrayList<NovelWorkbenchCharacterEntity>()
    characters.forEach { ch ->
        val role = roles[ch.name.trim()]
        val isProtagonist = role == CharacterRole.PROTAGONIST
        val isLocked = ch.appearanceLocked && ch.confirmed
        val isMinorPasserby = !isProtagonist && !ch.appearanceLocked && isGenericMinorCharacterName(ch.name)
        if (ch.appearance.isBlank() || (isMinorPasserby && !isLocked)) {
            minor += ch
        } else {
            primary += ch
        }
    }
    val sortedPrimary = primary.sortedWith(
        compareByDescending<NovelWorkbenchCharacterEntity> { roles[it.name.trim()] == CharacterRole.PROTAGONIST }
            .thenByDescending { it.appearanceLocked && it.confirmed }
            .thenByDescending { it.updatedAt }
    )
    return CharacterListPartition(primary = sortedPrimary, minor = minor)
}
