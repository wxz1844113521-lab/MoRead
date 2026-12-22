package com.mozhi.reader.core.media

import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.director.StDirectorPresetStore
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageApiLinkedPresetsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun oldPresetJsonWithoutLinkFieldsDeserializesSafely() {
        val legacyJson = """{"id":"p1","name":"旧方案","provider":"NOVELAI","profile":{"model":"nai-diffusion-4-5-full"}}"""
        val parsed = Json { ignoreUnknownKeys = true }.decodeFromString(ImageApiPreset.serializer(), legacyJson)
        assertNull(parsed.profile.linkedStylePresetId)
        assertNull(parsed.profile.linkedDirectorMode)
        assertNull(parsed.profile.linkedStPresetId)
        assertNull(parsed.profile.linkedDirectorPresetId)
    }

    @Test fun applyLinkedPresetsSwitchesStyleAndBuiltinOrStAndSkipsMissing() {
        val dir = temp.newFolder("vision")
        val styleStore = StylePresetStore(File(dir, "styles.json"))
        val stStore = StDirectorPresetStore(dir)
        val directorStore = DirectorPresetStore(dir)

        styleStore.savePreset(StylePreset(id = "style-ink", name = "水墨", artistTags = "ink"))
        stStore.savePreset(
            StPresetDocument(
                id = "st-1",
                name = "仙侠多镜",
                entries = listOf(com.mozhi.reader.ai.stpreset.StPresetEntry(identifier = "e1", name = "Main", content = "director"))
            )
        )
        stStore.setActivePreset(null)

        val stLinkedPreset = ImageApiPreset(
            id = "p-st",
            name = "NAI",
            provider = ImageApiProvider.NOVELAI,
            profile = ImageProviderProfile(
                linkedStylePresetId = "style-ink",
                linkedDirectorMode = LinkedDirectorModes.ST,
                linkedStPresetId = "st-1"
            )
        )
        val res1 = applyLinkedPresetsForScheme(stLinkedPreset, styleStore, stStore, directorStore, bookId = 9L)
        assertTrue(res1.appliedAny)
        assertEquals("水墨", res1.appliedStyleName)
        assertEquals("仙侠多镜", res1.appliedDirectorName)
        assertEquals("style-ink", styleStore.activeStyleForBook(9L)?.id)
        assertEquals("st-1", stStore.activePreset()?.id)

        // Switching to a builtin-linked scheme clears active ST preset.
        val builtinPreset = ImageApiPreset(
            id = "p-bi",
            name = "GPT",
            provider = ImageApiProvider.OPENAI_IMAGES,
            profile = ImageProviderProfile(linkedDirectorMode = LinkedDirectorModes.BUILTIN)
        )
        val res2 = applyLinkedPresetsForScheme(builtinPreset, styleStore, stStore, directorStore, bookId = 9L)
        assertEquals(LinkedDirectorModes.BUILTIN, res2.appliedDirectorName)
        assertNull(stStore.activePreset())

        // Missing target IDs never throw and skip silently.
        val unlinked = ImageApiPreset(
            id = "p-miss",
            name = "Missing",
            provider = ImageApiProvider.OPENAI_IMAGES,
            profile = ImageProviderProfile(
                linkedStylePresetId = "no-such-style",
                linkedDirectorMode = LinkedDirectorModes.ST,
                linkedStPresetId = "no-such-st"
            )
        )
        val res3 = applyLinkedPresetsForScheme(unlinked, styleStore, stStore, directorStore, bookId = 9L)
        assertFalse(res3.appliedAny)
    }
}
