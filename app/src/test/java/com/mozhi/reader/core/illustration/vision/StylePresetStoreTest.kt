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

    @Test fun builtInTemplatesArePresentAndProtected() {
        val store = StylePresetStore(storeFile())
        val state = store.load()

        assertEquals(4, state.presets.size)
        assertTrue(state.presets.all { it.builtIn })
        assertEquals(
            listOf("builtin-ink-xianxia", "builtin-anime-impasto", "builtin-cinematic-realism", "builtin-cyber-neon"),
            state.presets.map { it.id }
        )
        assertTrue(state.presets.all { it.name.isNotBlank() && it.artistTags.isNotBlank() && it.styleTags.isNotBlank() })
        assertTrue(state.presets.all { !it.recommendedAspect.isNullOrBlank() })
        assertNull(state.globalStyleId)
        assertTrue(state.bookStyleOverrides.isEmpty())
        assertNull(store.activeStyleForBook(7L))

        val builtIn = state.presets.first()
        assertTrue(runCatching { store.savePreset(builtIn.copy(name = "changed")) }.isFailure)
        assertTrue(runCatching { store.deletePreset(builtIn.id) }.isFailure)
        assertEquals(builtIn, store.presets().first())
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
        assertEquals("2:3", created.recommendedAspect)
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
        val copy2 = store.duplicatePreset(created.id, "My Style copy")
        assertNotNull(copy2)
        assertEquals("My Style copy 2", copy2!!.name)

        val updated = store.savePreset(created.copy(styleTags = "neon glow", recommendedAspect = " "))
        assertTrue(updated.updatedAt > created.updatedAt)
        assertNull(updated.recommendedAspect)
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

    @Test fun boundModelAndSamplingParametersRoundTripAndLegacyJsonStillLoads() {
        val file = storeFile()
        val store = StylePresetStore(file)
        val created = store.savePreset(
            StylePreset(
                id = "custom-bound",
                name = "Bound",
                styleTags = "soft light",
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
        assertNull(StylePreset(id = "plain", name = "Plain").boundSteps)

        val reopened = StylePresetStore(file).presets().first { it.id == created.id }
        assertEquals("nai-diffusion-4-5-full", reopened.boundModel)
        assertEquals(30, reopened.boundSteps)
        assertEquals(6.5f, reopened.boundScale!!, 0.001f)
        assertEquals("k_euler_ancestral", reopened.boundSampler)

        val legacyFile = File(temporary.root, "legacy/style-presets-v1.json")
        legacyFile.parentFile?.mkdirs()
        legacyFile.writeText(
            """{"schemaVersion":1,"globalStyleId":null,"bookStyleOverrides":{},"presets":[""" +
                """{"id":"legacy-1","name":"Legacy","artistTags":"a","styleTags":"b","negativeTags":"c",""" +
                """"recommendedAspect":"2:3","builtIn":false,"updatedAt":123}]}""",
            Charsets.UTF_8
        )
        val legacy = StylePresetStore(legacyFile).presets().first { it.id == "legacy-1" }
        assertEquals("Legacy", legacy.name)
        assertEquals("b", legacy.styleTags)
        assertNull(legacy.boundModel)
        assertNull(legacy.boundSteps)
        assertNull(legacy.boundScale)
        assertNull(legacy.boundSampler)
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