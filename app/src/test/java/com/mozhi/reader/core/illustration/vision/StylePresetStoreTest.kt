package com.mozhi.reader.core.illustration.vision

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StylePresetStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun storeFile() = File(temporary.root, "nai-vision/style-presets-v1.json")

    @Test fun freshStoreSeedsPixelSizedDefaultsAndAllowsEditingAnyPreset() {
        val file = storeFile()
        val store = StylePresetStore(file)
        val state = store.load()

        assertEquals(4, state.presets.size)
        assertTrue(state.presets.all { it.builtIn })
        assertEquals(
            listOf("builtin-ink-xianxia", "builtin-anime-impasto", "builtin-cinematic-realism", "builtin-cyber-neon"),
            state.presets.map { it.id }
        )
        assertTrue(state.presets.all { it.name.isNotBlank() && it.artistTags.isNotBlank() && it.styleTags.isNotBlank() })
        assertEquals(
            listOf("832x1216", "832x1216", "1216x832", "1024x1024"),
            state.presets.map { it.effectivePixelSize() }
        )
        assertTrue(state.presets.all { it.recommendedAspect == null })
        assertNull(state.globalStyleId)
        assertTrue(state.bookStyleOverrides.isEmpty())
        assertNull(store.activeStyleForBook(7L))

        val builtIn = state.presets.first()
        val edited = store.savePreset(builtIn.copy(name = "我的水墨", note = " 适合雨夜 "))
        assertEquals("我的水墨", edited.name)
        assertEquals("适合雨夜", edited.note)
        assertEquals("832x1216", edited.boundSize)
        assertTrue(edited.updatedAt > builtIn.updatedAt)

        val reopened = StylePresetStore(file).presets().first { it.id == builtIn.id }
        assertEquals("我的水墨", reopened.name)
        assertEquals("适合雨夜", reopened.note)
        assertEquals("832x1216", reopened.boundSize)
    }

    @Test fun deletedBuiltInsNeverResurrectAndRestoreOnlyFillsMissingTemplates() {
        val file = storeFile()
        val store = StylePresetStore(file)

        assertTrue(store.deletePreset("builtin-cyber-neon"))
        assertEquals(3, store.presets().size)
        val reopenedAfterDelete = StylePresetStore(file)
        assertFalse(reopenedAfterDelete.presets().any { it.id == "builtin-cyber-neon" })
        assertEquals(3, reopenedAfterDelete.presets().size)

        val editedInk = reopenedAfterDelete.savePreset(
            reopenedAfterDelete.presets().first { it.id == "builtin-ink-xianxia" }.copy(name = "改名水墨")
        )
        val custom = reopenedAfterDelete.savePreset(StylePreset(id = "custom-1", name = "Custom", artistTags = "a"))

        assertEquals(1, reopenedAfterDelete.restoreDefaultPresets())
        val restored = reopenedAfterDelete.presets()
        assertEquals(5, restored.size)
        assertEquals("赛博霓虹插画", restored.first { it.id == "builtin-cyber-neon" }.name)
        assertEquals("1024x1024", restored.first { it.id == "builtin-cyber-neon" }.effectivePixelSize())
        assertEquals("改名水墨", restored.first { it.id == "builtin-ink-xianxia" }.name)
        assertEquals(editedInk.id, restored.first { it.id == "builtin-ink-xianxia" }.id)
        assertEquals(custom.id, restored.first { it.id == custom.id }.id)
        assertEquals(0, reopenedAfterDelete.restoreDefaultPresets())

        // Deleting every preset persists an empty list instead of silently re-seeding on restart.
        restored.forEach { reopenedAfterDelete.deletePreset(it.id) }
        assertTrue(reopenedAfterDelete.presets().isEmpty())
        assertTrue(StylePresetStore(file).presets().isEmpty())
        assertEquals(4, reopenedAfterDelete.restoreDefaultPresets())
        assertEquals(4, StylePresetStore(file).presets().size)
    }

    @Test fun globalDefaultAndPerBookOverridesResolveIndependently() {
        val store = StylePresetStore(storeFile())

        assertTrue(store.setGlobalStyle("builtin-ink-xianxia"))
        assertEquals("builtin-ink-xianxia", store.activeStyleForBook(7L)?.id)
        assertEquals("builtin-ink-xianxia", store.activeStyleForBook(8L)?.id)

        assertTrue(store.setBookStyle(7L, "builtin-cyber-neon"))
        assertEquals("builtin-cyber-neon", store.activeStyleForBook(7L)?.id)
        assertEquals("builtin-ink-xianxia", store.activeStyleForBook(8L)?.id)
        assertEquals(mapOf(7L to "builtin-cyber-neon"), store.bookStyleOverrides())
        assertEquals("builtin-cyber-neon", store.bookStyleId(7L))

        assertFalse(store.setBookStyle(7L, "missing-style"))
        assertTrue(store.setBookStyle(7L, "builtin-ink-xianxia"))
        assertEquals("builtin-ink-xianxia", store.activeStyleForBook(7L)?.id)
        assertTrue(store.clearBookStyle(7L))
        assertTrue(store.bookStyleOverrides().isEmpty())

        assertFalse(store.setGlobalStyle("missing-style"))
        assertEquals("builtin-ink-xianxia", store.globalStyleId())
        assertTrue(store.setGlobalStyle(null))
        assertNull(store.activeStyleForBook(7L))

        // Deleting a referenced built-in clears both global and book references.
        assertTrue(store.setGlobalStyle("builtin-anime-impasto"))
        assertTrue(store.setBookStyle(9L, "builtin-anime-impasto"))
        assertTrue(store.deletePreset("builtin-anime-impasto"))
        assertNull(store.globalStyleId())
        assertTrue(store.bookStyleOverrides().isEmpty())
    }

    @Test fun customPresetCrudRoundTripsThroughAtomicFile() {
        val file = storeFile()
        val store = StylePresetStore(file)
        val created = store.savePreset(
            StylePreset(
                id = " custom-1 ",
                name = " My Style ",
                artistTags = "artist a, artist b",
                styleTags = "soft light",
                negativeTags = "text, watermark",
                recommendedAspect = " 2:3 "
            )
        )

        assertEquals("custom-1", created.id)
        assertEquals("My Style", created.name)
        assertEquals("832x1216", created.boundSize)
        assertNull(created.recommendedAspect)
        assertFalse(created.builtIn)
        assertTrue(created.updatedAt > 0L)
        assertEquals(5, store.presets().size)

        val copy = store.duplicatePreset(created.id, "My Style copy")
        assertNotNull(copy)
        assertTrue(copy!!.id.startsWith("custom-"))
        assertNotEquals(created.id, copy.id)
        assertEquals("My Style copy", copy.name)
        assertFalse(copy.builtIn)
        assertEquals(created.artistTags, copy.artistTags)
        assertEquals("832x1216", copy.boundSize)
        val copy2 = store.duplicatePreset(created.id, "My Style copy")
        assertNotNull(copy2)
        assertEquals("My Style copy 2", copy2!!.name)

        val updated = store.savePreset(created.copy(styleTags = "neon glow", recommendedAspect = " "))
        assertTrue(updated.updatedAt > created.updatedAt)
        assertNull(updated.recommendedAspect)
        assertEquals("832x1216", updated.boundSize)
        assertEquals(7, store.presets().size)

        assertTrue(store.setGlobalStyle(copy.id))
        assertTrue(store.setBookStyle(9L, updated.id))

        val reopened = StylePresetStore(file)
        assertEquals(7, reopened.presets().size)
        assertEquals("neon glow", reopened.presets().first { it.id == created.id }.styleTags)
        assertEquals(copy.id, reopened.globalStyleId())
        assertEquals(mapOf(9L to updated.id), reopened.bookStyleOverrides())
        assertEquals(updated.id, reopened.activeStyleForBook(9L)?.id)
        assertTrue(file.isFile)
        assertEquals("style-presets-v1.json", file.name)
        assertFalse(File(file.parentFile, file.name + ".tmp").exists())

        assertTrue(reopened.deletePreset(copy.id))
        assertNull(reopened.globalStyleId())
        assertEquals(updated.id, reopened.activeStyleForBook(9L)?.id)
        assertTrue(reopened.deletePreset(updated.id))
        assertTrue(reopened.bookStyleOverrides().isEmpty())
        assertEquals(5, reopened.presets().size)
        assertFalse(reopened.deletePreset(updated.id))
        assertTrue(reopened.deletePreset(copy2.id))
        assertEquals(4, reopened.presets().size)
    }

    @Test fun corruptPrimaryRecoversFromAtomicBackup() {
        val file = storeFile()
        val store = StylePresetStore(file)
        store.savePreset(StylePreset(id = "custom-a", name = "Alpha", styleTags = "paper texture"))
        store.savePreset(StylePreset(id = "custom-b", name = "Beta", styleTags = "neon glow"))

        file.writeText("{not-json", Charsets.UTF_8)

        val recovered = StylePresetStore(file).load()
        assertTrue(recovered.presets.any { it.id == "custom-a" })
        assertFalse(recovered.presets.any { it.id == "custom-b" })
        assertEquals(5, recovered.presets.size)
    }

    @Test fun boundModelNoteAndPixelSizeRoundTripAndLegacyJsonStillLoads() {
        val file = storeFile()
        val store = StylePresetStore(file)
        val created = store.savePreset(
            StylePreset(
                id = "custom-bound",
                name = "Bound",
                styleTags = "soft light",
                note = " 雨夜权重心得 ",
                boundSize = " 1024×1536 ",
                boundModel = " nai-diffusion-4-5-full ",
                boundSteps = 30,
                boundScale = 6.5f,
                boundSampler = " k_euler_ancestral "
            )
        )
        assertEquals("nai-diffusion-4-5-full", created.boundModel)
        assertEquals(30, created.boundSteps)
        assertEquals(6.5f, created.boundScale!!, 0.001f)
        assertEquals("k_euler_ancestral", created.boundSampler)
        assertEquals("1024x1536", created.boundSize)
        assertEquals("雨夜权重心得", created.note)
        assertNull(StylePreset(id = "plain", name = "Plain").boundSteps)

        val reopened = StylePresetStore(file).presets().first { it.id == created.id }
        assertEquals("nai-diffusion-4-5-full", reopened.boundModel)
        assertEquals(30, reopened.boundSteps)
        assertEquals(6.5f, reopened.boundScale!!, 0.001f)
        assertEquals("k_euler_ancestral", reopened.boundSampler)
        assertEquals("1024x1536", reopened.boundSize)
        assertEquals("雨夜权重心得", reopened.note)

        val legacyFile = File(temporary.root, "legacy/style-presets-v1.json")
        legacyFile.parentFile?.mkdirs()
        legacyFile.writeText(
            """{"schemaVersion":1,"globalStyleId":null,"bookStyleOverrides":{},"presets":[""" +
                """{"id":"legacy-1","name":"Legacy","artistTags":"a","styleTags":"b","negativeTags":"c",""" +
                """"recommendedAspect":"2:3","builtIn":false,"updatedAt":123}]}""",
            Charsets.UTF_8
        )
        val legacyStore = StylePresetStore(legacyFile)
        val legacy = legacyStore.presets().first { it.id == "legacy-1" }
        assertEquals("Legacy", legacy.name)
        assertEquals("b", legacy.styleTags)
        assertNull(legacy.boundModel)
        assertNull(legacy.boundSteps)
        assertNull(legacy.boundScale)
        assertNull(legacy.boundSampler)
        assertNull(legacy.recommendedAspect)
        assertEquals("832x1216", legacy.boundSize)
        assertEquals(5, legacyStore.presets().size)
        assertTrue(legacyFile.readText(Charsets.UTF_8).contains("\"schemaVersion\": 2"))
        assertTrue(legacyFile.readText(Charsets.UTF_8).contains("\"seededBuiltIns\": true"))
    }

    @Test fun normalizeStylePixelSizeMapsAspectsAndNormalizesPixels() {
        assertEquals("832x1216", normalizeStylePixelSize("2:3"))
        assertEquals("1216x832", normalizeStylePixelSize("3:2"))
        assertEquals("1216x832", normalizeStylePixelSize("16:9"))
        assertEquals("1024x1024", normalizeStylePixelSize("1:1"))
        assertEquals("832x1216", normalizeStylePixelSize(" 832×1216 "))
        assertEquals("1024x1536", normalizeStylePixelSize("1024×1536"))
        assertEquals("1536x1024", normalizeStylePixelSize("1536X1024"))
        assertNull(normalizeStylePixelSize(null))
        assertNull(normalizeStylePixelSize("   "))
        assertNull(normalizeStylePixelSize("wide"))
        assertNull(normalizeStylePixelSize("0x0"))
        assertNull(normalizeStylePixelSize("99999x99999"))

        val legacyAspect = StylePreset(id = "legacy", name = "Legacy", recommendedAspect = "3:2")
        assertEquals("1216x832", legacyAspect.effectivePixelSize())
        val boundWins = StylePreset(id = "bound", name = "Bound", recommendedAspect = "1:1", boundSize = "832x1216")
        assertEquals("832x1216", boundWins.effectivePixelSize())
    }

    @Test fun inferStylePresetNameExtractsFirstArtistWithoutWeightsOrPrefix() {
        assertEquals("foo", inferStylePresetName("0.8::artist:foo, bar", fallback = "fallback"))
        assertEquals("ink master", inferStylePresetName("0.8::artist:ink master::, second", fallback = "fallback"))
        assertEquals("bar", inferStylePresetName("artist:bar::\nsecond", fallback = "fallback"))
        assertEquals("plain tag", inferStylePresetName("  plain tag , another", fallback = "fallback"))
        assertEquals("fallback", inferStylePresetName("   ,  ", fallback = " fallback "))
        assertEquals("fallback", inferStylePresetName("", fallback = "fallback"))

        val store = StylePresetStore(storeFile())
        val saved = store.savePreset(
            StylePreset(
                id = "custom-auto-name",
                name = "   ",
                artistTags = "0.8::artist:mist painter::, ink wash",
                styleTags = "soft light"
            )
        )
        assertEquals("mist painter", saved.name)
        assertEquals("mist painter", StylePresetStore(storeFile()).presets().first { it.id == saved.id }.name)
    }

    @Test fun savePresetRequiresEitherNameOrArtistText() {
        val store = StylePresetStore(storeFile())
        assertTrue(runCatching { store.savePreset(StylePreset(id = "empty", name = " ", artistTags = " ")) }.isFailure)
    }

    @Test fun composeStylePromptJoinsArtistAndStyleTagsWithDeduplication() {
        val style = StylePreset(
            id = "custom-x",
            name = "X",
            artistTags = " ink wash ,  Guo Hua, ink wash ",
            styleTags = "paper texture\nsoft light, GUO HUA",
            negativeTags = "text, watermark, TEXT",
            recommendedAspect = "3:4"
        )

        assertEquals("ink wash, Guo Hua, paper texture, soft light", composeStylePrompt(style))
        assertEquals("text, watermark", composeStyleNegative(style))
        assertEquals("", composeStylePrompt(StylePreset(id = "empty", name = "Empty")))
    }
}