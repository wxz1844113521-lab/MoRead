package com.mozhi.reader.core.illustration.vision

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NovelAiStylePresetMigrationTest {
    @get:Rule val temporary = TemporaryFolder()

    private val json = Json { encodeDefaults = true }
    private val legacyProse = "Modern high-budget Japanese light-novel" +
        " illustration with delicate cinematic lighting and expressive eyes".repeat(12)

    @Test fun builtinNovelAiPresetUsesNai45ArtistTagsShortStyleTagsQualityAndPositiveNegativeList() {
        val preset = StylePresetStore.BUILT_IN_PRESETS.first { it.id == "builtin-anime-impasto" }
        assertEquals("Novel Ai", preset.name)
        assertTrue(preset.artistTags.contains("artist:"))
        assertFalse(preset.artistTags.contains("Modern high-budget") || preset.artistTags.contains(". "))
        assertTrue(preset.styleTags.isNotBlank())
        assertFalse(preset.styleTags.contains("no ", ignoreCase = true))

        // Every explicit weight in artist/style tags is <= 1.5.
        val weights = Regex("""(-?\d+(?:\.\d+)?)::""").findAll(preset.artistTags + ", " + preset.styleTags)
            .map { it.groupValues[1].toFloat() }.toList()
        assertTrue(weights.isNotEmpty())
        assertTrue(weights.all { it <= 1.5f })

        // Short style tags (no prose sentences) plus quality tags.
        val styleParts = preset.styleTags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        assertTrue(styleParts.all { it.split(Regex("\\s+")).size <= 4 })
        val composed = composeStylePrompt(preset)
        assertTrue(composed.contains("artist:") && composed.contains("best quality") && composed.contains("masterpiece"))

        // Negative is a positive list of tags to exclude, never "no ..." phrases.
        val negatives = preset.negativeTags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        assertTrue(negatives.isNotEmpty())
        assertTrue(negatives.none { it.lowercase().startsWith("no ") })
        assertTrue(negatives.contains("lowres") && negatives.contains("text") && negatives.contains("watermark"))
        assertFalse(preset.negativeTags.contains("no text"))

        assertEquals("nai-diffusion-4-5-full", preset.boundModel)
        assertEquals(28, preset.boundSteps)
        assertEquals("832x1216", preset.boundSize)
    }

    @Test fun legacyProseDefaultMigratesOnLoadPersistsToDiskAndIsIdempotent() {
        val file = File(temporary.root, "legacy-prose.json")
        val legacy = StylePreset(
            id = "builtin-anime-impasto", name = "Novel Ai", artistTags = legacyProse,
            styleTags = "", negativeTags = "no text, no watermark, no chibi, no 3d",
            builtIn = true, boundModel = "nai-diffusion-4-5-full", boundSteps = 28, boundScale = 5.0f,
            boundSize = "1024x1024", note = "用户备注保留"
        )
        writePresets(file, listOf(legacy))

        val store = StylePresetStore(file)
        val migrated = store.load().presets.single { it.id == "builtin-anime-impasto" }
        val defaults = StylePresetStore.BUILT_IN_PRESETS.first { it.id == "builtin-anime-impasto" }
        assertEquals(defaults.artistTags, migrated.artistTags)
        assertEquals(defaults.styleTags, migrated.styleTags)
        assertEquals(defaults.negativeTags, migrated.negativeTags)
        assertEquals("Novel Ai", migrated.name)
        assertEquals("1024x1024", migrated.boundSize)
        assertEquals(28, migrated.boundSteps)
        assertEquals("用户备注保留", migrated.note)
        assertFalse("首次 load 后迁移结果必须持久化到磁盘", file.readText(Charsets.UTF_8).contains("Modern high-budget"))

        // Second load and fresh store instance return identical state (idempotent, no loops/rewrites).
        val secondState = store.load()
        assertEquals(secondState.presets, StylePresetStore(file).load().presets)
        assertEquals(migrated, secondState.presets.single { it.id == "builtin-anime-impasto" })
    }

    @Test fun customArtistTagsAreNeverOverwrittenAndUserCustomFieldsSurviveMigration() {
        val file = File(temporary.root, "custom-preserved.json")
        val customTags = StylePreset(
            id = "custom-artist", name = "我的画师配方",
            artistTags = "1.2::artist:custom_drawer::, soft watercolor, ink lines",
            styleTags = "pastel palette", negativeTags = "blurry, extra fingers"
        )
        val customBuiltInTags = StylePreset(
            id = "builtin-anime-impasto", name = "自定义 Novel Ai",
            artistTags = "1.1::artist:ginhaha::, my own tags", negativeTags = "lowres, custom_bad_tag"
        )
        // Legacy prose with user-edited clean fields: only the prose parts migrate.
        val partialCustom = StylePreset(
            id = "custom-legacy-partial", name = "我的私藏画风", artistTags = "  " + legacyProse,
            styleTags = "ink wash accent", negativeTags = "lowres, my_custom_negative",
            boundSize = "1216x832", note = "勿动"
        )
        writePresets(file, listOf(customTags, customBuiltInTags, partialCustom))

        val loaded = StylePresetStore(file).presets()
        val kept1 = loaded.single { it.id == "custom-artist" }
        assertEquals(customTags.artistTags, kept1.artistTags)
        assertEquals(customTags.negativeTags, kept1.negativeTags)

        val kept2 = loaded.single { it.id == "builtin-anime-impasto" }
        assertEquals("1.1::artist:ginhaha::, my own tags", kept2.artistTags)
        assertEquals("lowres, custom_bad_tag", kept2.negativeTags)

        val partial = loaded.single { it.id == "custom-legacy-partial" }
        assertFalse(partial.artistTags.contains("Modern high-budget"))
        assertEquals("我的私藏画风", partial.name)
        assertEquals("ink wash accent", partial.styleTags)
        assertEquals("lowres, my_custom_negative", partial.negativeTags)
        assertEquals("1216x832", partial.boundSize)
        assertEquals("勿动", partial.note)
    }

    @Test fun directMigrationHelperIsIdempotentOnSinglePreset() {
        val store = StylePresetStore(File(temporary.root, "unused.json"))
        val defaults = StylePresetStore.BUILT_IN_PRESETS.first { it.id == "builtin-anime-impasto" }
        val once = store.migrateLegacyNovelAiProsePreset(defaults.copy(artistTags = legacyProse))
        val twice = store.migrateLegacyNovelAiProsePreset(once)
        assertEquals(once, twice)
        assertEquals(defaults.artistTags, twice.artistTags)
    }

    private fun writePresets(file: File, presets: List<StylePreset>) {
        file.parentFile?.mkdirs()
        val array = presets.joinToString(",") { json.encodeToString(StylePreset.serializer(), it) }
        file.writeText(
            """{"schemaVersion":2,"globalStyleId":null,"bookStyleOverrides":{},"presets":[$array],"seededBuiltIns":true}""",
            Charsets.UTF_8
        )
    }
}
