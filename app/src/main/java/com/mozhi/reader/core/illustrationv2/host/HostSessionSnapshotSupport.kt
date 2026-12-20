package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.illustration.vision.StoryLookStore

/**
 * Preserves snapshotted soft-character appearances and StoryLookPatch deltas during live
 * validation ([NovelAiIllustrationRuntime.currentInput]) so background character auto-analysis or
 * story-look updates never invalidate an already-reviewed or generating session (E1-2).
 */
internal fun preserveSilentCharacterDrift(
    original: GenerationSessionInput,
    fresh: GenerationSessionInput,
    rawLockedLooks: List<LookSpec>,
    storyLooks: StoryLookStore
): GenerationSessionInput {
    if (original.recipe.cast.isEmpty() || original.recipe.cast.size != fresh.recipe.cast.size) {
        return fresh
    }
    val origCastByKey = original.recipe.cast.associateBy { it.characterKey }
    val origSnapByKey = original.characterSnapshot.associateBy { it.key }
    val rawLockedById = rawLockedLooks.associateBy { it.id }

    var anyPreserved = false
    val mergedCast = fresh.recipe.cast.map { freshLook ->
        val origLook = origCastByKey[freshLook.characterKey] ?: return@map freshLook
        if (origLook == freshLook) return@map freshLook
        val isSoft = origLook.id.startsWith("soft-") && freshLook.id == origLook.id
        val hasStoryPatch = storyLooks.patch(original.bookId, freshLook.characterKey) != null
        val rawBase = rawLockedById[origLook.id]
        val isLockedStoryPatchDrift = !isSoft && hasStoryPatch && rawBase != null &&
            freshLook.id == origLook.id &&
            freshLook.tags == origLook.tags &&
            freshLook.attributes == origLook.attributes &&
            freshLook.referenceIds == origLook.referenceIds &&
            freshLook.referenceStrength == origLook.referenceStrength &&
            freshLook.fidelity == origLook.fidelity
        if (isSoft || isLockedStoryPatchDrift) {
            anyPreserved = true
            origLook
        } else {
            freshLook
        }
    }
    if (!anyPreserved) return fresh

    val preservedKeys = mergedCast.mapIndexedNotNull { idx, look ->
        if (look == origCastByKey[look.characterKey] && look != fresh.recipe.cast[idx]) look.characterKey else null
    }.toSet()
    val mergedSnapshot = fresh.characterSnapshot.map { snap ->
        if (snap.key in preservedKeys) {
            val orig = origSnapByKey[snap.key]
            if (orig != null && orig.wardrobe == snap.wardrobe && orig.sourceChapterIndex == snap.sourceChapterIndex) {
                orig
            } else {
                snap
            }
        } else {
            snap
        }
    }
    return fresh.copy(
        characterSnapshot = mergedSnapshot,
        recipe = fresh.recipe.copy(cast = mergedCast)
    )
}
