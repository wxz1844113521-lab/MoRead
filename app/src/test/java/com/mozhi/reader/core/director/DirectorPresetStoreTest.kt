package com.mozhi.reader.core.director

import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.director.DirectorPresets
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DirectorPresetStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun firstLoadSeedsBuiltInsAndFollowingImageModelTypeResolvesTheRightPreset() {
        val directory = temporary.newFolder("presets")
        val store = DirectorPresetStore(directory)

        val file = store.load()

        assertEquals(
            setOf(DirectorPresets.TAG_ID, DirectorPresets.NATURAL_ID, DirectorPresets.ACTION_MULTICHAR_ID),
            file.presets.map { it.id }.toSet()
        )
        assertTrue(file.followModelType)
        assertTrue(File(directory, "director-presets-v1.json").isFile)
        assertEquals(DirectorPresets.TAG_ID, store.resolve(file, imageModelSupportsTags = true).id)
        assertEquals(DirectorPresets.NATURAL_ID, store.resolve(file, imageModelSupportsTags = false).id)
        assertEquals(file, DirectorPresetStore(directory).load())
    }

    @Test fun manualSelectionPersistsAndFollowModelTypeCanOverrideIt() {
        val store = DirectorPresetStore(temporary.newFolder())
        val custom = custom("custom", "Custom")
        store.savePreset(custom)

        val selected = store.setActivePreset(custom.id)
        assertFalse(selected.followModelType)
        assertEquals(custom.id, store.resolve(store.load(), imageModelSupportsTags = true).id)

        val followed = store.setFollowModelType(true)
        assertTrue(followed.followModelType)
        assertEquals(DirectorPresets.TAG_ID, store.resolve(followed, imageModelSupportsTags = true).id)
        assertEquals(DirectorPresets.NATURAL_ID, store.resolve(followed, imageModelSupportsTags = false).id)
        assertTrue(runCatching { store.setActivePreset("missing") }.isFailure)
    }

    @Test fun customAndBuiltInPresetsCanBeEditedButOnlyCustomOnesCanBeDeleted() {
        val store = DirectorPresetStore(temporary.newFolder())
        val custom = custom("custom", "Before")
        store.savePreset(custom)
        store.savePreset(custom.copy(name = "After", systemPrompt = "Updated"))

        assertEquals("After", store.load().presets.single { it.id == custom.id }.name)
        store.deletePreset(custom.id)
        assertFalse(store.load().presets.any { it.id == custom.id })

        val builtIn = store.load().presets.first { it.id == DirectorPresets.TAG_ID }
        store.savePreset(builtIn.copy(systemPrompt = "Edited built-in"))
        assertEquals("Edited built-in", store.load().presets.first { it.id == builtIn.id }.systemPrompt)
        assertTrue(runCatching { store.deletePreset(builtIn.id) }.isFailure)
    }

    @Test fun loadingAFileMissingBuiltInsRestoresThemWithoutDroppingCustomPresets() {
        val directory = temporary.newFolder()
        val custom = custom("custom", "Custom")
        val json = Json { encodeDefaults = true; prettyPrint = true }
        File(directory, "director-presets-v1.json").writeText(
            json.encodeToString(
                DirectorPresetFile.serializer(),
                DirectorPresetFile(
                    presets = listOf(custom),
                    activePresetId = custom.id,
                    followModelType = false
                )
            )
        )

        val store = DirectorPresetStore(directory)
        val loaded = store.load()

        assertEquals(
            setOf(DirectorPresets.TAG_ID, DirectorPresets.NATURAL_ID, DirectorPresets.ACTION_MULTICHAR_ID, custom.id),
            loaded.presets.map { it.id }.toSet()
        )
        assertEquals(custom.id, loaded.activePresetId)
        assertFalse(loaded.followModelType)
        assertEquals(loaded, DirectorPresetStore(directory).load())
    }

    @Test fun hidingBuiltInKeepsAtLeastOneAndRestoreBringsThemBack() {
        val directory = temporary.newFolder()
        val store = DirectorPresetStore(directory)

        val initial = store.load()
        assertEquals(3, initial.presets.size)

        // Manually select TAG preset, then hide TAG and ACTION_MULTICHAR -> should auto-switch activePresetId to remaining preset.
        store.setActivePreset(DirectorPresets.TAG_ID)
        store.hideBuiltInPreset(DirectorPresets.ACTION_MULTICHAR_ID)
        val afterHide = store.hideBuiltInPreset(DirectorPresets.TAG_ID)
        assertEquals(listOf(DirectorPresets.NATURAL_ID), afterHide.presets.map { it.id })
        assertEquals(DirectorPresets.NATURAL_ID, afterHide.activePresetId)
        assertTrue(DirectorPresets.TAG_ID in afterHide.hiddenBuiltInIds)

        // Reloading must NOT re-add the hidden built-in preset.
        val reloaded = DirectorPresetStore(directory).load()
        assertEquals(listOf(DirectorPresets.NATURAL_ID), reloaded.presets.map { it.id })
        assertEquals(DirectorPresets.NATURAL_ID, reloaded.activePresetId)
        // Even with followModelType=true, resolve falls back to the remaining visible preset.
        store.setFollowModelType(true)
        assertEquals(DirectorPresets.NATURAL_ID, store.resolveCurrent(imageModelSupportsTags = true).id)

        // Cannot hide the last remaining preset.
        assertTrue(runCatching { store.hideBuiltInPreset(DirectorPresets.NATURAL_ID) }.isFailure)

        // Restore brings all built-ins back and clears hiddenBuiltInIds.
        val restored = store.restoreBuiltInPresets()
        assertEquals(
            setOf(DirectorPresets.TAG_ID, DirectorPresets.NATURAL_ID, DirectorPresets.ACTION_MULTICHAR_ID),
            restored.presets.map { it.id }.toSet()
        )
        assertTrue(restored.hiddenBuiltInIds.isEmpty())
    }

    private fun custom(id: String, name: String) = DirectorPreset(
        id = id,
        name = name,
        systemPrompt = "Custom director",
        builtIn = false
    )
}
