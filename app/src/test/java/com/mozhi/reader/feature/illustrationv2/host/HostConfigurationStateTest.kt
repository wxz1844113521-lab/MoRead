package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.core.illustrationv2.host.HostCharacterSelection
import com.mozhi.reader.core.illustrationv2.host.withHostSelections
import org.junit.Assert.*
import org.junit.Test

class HostConfigurationStateTest {
    private val selection = HostCharacterSelection("alice", "look-one", "red-dress")
    private val input = GenerationSessionInput(7, 0, "anchor", listOf(SelectedPassage("one", 0, 0, 3, "雨停了")),
        "body", setOf(0), mapOf(0 to 3), emptyList(), LoreSnapshot(7, 1, "lore-hash"),
        ImageRecipe(taskInstruction = "只画此刻").withHostSelections(listOf(selection)), "scheme", "config",
        director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset()))
    private val state = IllustrationHostState(session = GenerationSession("session", input, emptyList(), updatedAt = 1),
        liveInput = input, selections = listOf(selection), schemeId = "scheme", instruction = "只画此刻")

    @Test fun identicalConfigurationIsCurrentAndNewDraftHasNoOldSnapshot() {
        assertFalse(state.needsSnapshotUpdate())
        assertFalse(IllustrationHostState().needsSnapshotUpdate())
    }

    @Test fun selectedAppearanceOutfitSchemeAndInstructionRequireSnapshotUpdate() {
        assertTrue(state.copy(selections = listOf(selection.copy(appearanceId = "look-two"))).needsSnapshotUpdate())
        assertTrue(state.copy(selections = listOf(selection.copy(outfitId = null))).needsSnapshotUpdate())
        assertTrue(state.copy(selections = emptyList()).needsSnapshotUpdate())
        assertTrue(state.copy(schemeId = "other-scheme").needsSnapshotUpdate())
        assertTrue(state.copy(instruction = "画远景").needsSnapshotUpdate())
    }

    @Test fun MissingOrChangedLiveSourceAndMissingSelectionMetadataAreStale() {
        assertTrue(state.copy(liveInput = null).needsSnapshotUpdate())
        assertTrue(state.copy(liveInput = input.copy(bodyHash = "changed")).needsSnapshotUpdate())
        assertTrue(state.copy(liveInput = input.copy(configFingerprint = "changed")).needsSnapshotUpdate())
        assertTrue(state.copy(liveInput = input.copy(lore = input.lore.copy(fingerprint = "changed")))
            .needsSnapshotUpdate())
        assertTrue(state.copy(session = state.session!!.copy(input = input.copy(recipe = ImageRecipe()))).needsSnapshotUpdate())
    }
}
