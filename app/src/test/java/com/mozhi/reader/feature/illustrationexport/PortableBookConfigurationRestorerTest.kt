package com.mozhi.reader.feature.illustrationexport

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.media.LookAttribute
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableBookConfigurationRestorerTest {
    @Test
    fun `parses schema v1 v2 and v3 configurations`() {
        val v1 = """
            {
              "book": {"title": "Legacy One", "visualStyleTags": ["ink"], "negativeStyleTags": ["text"], "palette": []},
              "worldbooks": [{"id": "old"}],
              "automation": {"mode": "SMART_ASSISTED", "density": "CUSTOM:3", "dailyImageLimit": 30}
            }
        """.trimIndent()
        val parsedV1 = PortableBookConfigurationRestorer.parse(v1)
        assertEquals(1, parsedV1.schemaVersion)
        assertEquals("Legacy One", parsedV1.book.title)
        assertEquals("SMART_ASSISTED", parsedV1.automation.mode)
        assertEquals("CUSTOM", parsedV1.automation.density)
        assertEquals(3, parsedV1.automation.customImageCount)
        assertEquals(1, parsedV1.automation.preGenerateChapters)
        assertTrue(parsedV1.characters.isEmpty())

        val v2 = """
            {
              "schemaVersion": 2,
              "book": {"title": "Legacy Two", "visualStyleTags": ["watercolor"]},
              "characters": [],
              "automation": {
                "mode": "MANUAL", "density": "RICH", "customImageCount": 6,
                "dailyImageLimit": 12, "preGenerateChapters": 2
              }
            }
        """.trimIndent()
        val parsedV2 = PortableBookConfigurationRestorer.parse(v2)
        assertEquals(2, parsedV2.schemaVersion)
        assertEquals("RICH", parsedV2.automation.density)
        assertEquals(6, parsedV2.automation.customImageCount)
        assertEquals(2, parsedV2.automation.preGenerateChapters)

        val parsedV3 = PortableBookConfigurationRestorer.parse(sampleEncoded())
        assertEquals(3, parsedV3.schemaVersion)
        assertEquals("Night Voyage", parsedV3.book.title)
        assertEquals(2, parsedV3.characters.size)
        assertEquals(2, parsedV3.loreEntries.size)
        assertEquals(2, parsedV3.directorPresets.size)
    }

    @Test
    fun `rejects unknown higher or invalid schema versions clearly`() {
        val future = assertThrows(PortableConfigurationException::class.java) {
            PortableBookConfigurationRestorer.parse("""{"schemaVersion":4,"book":{"title":"Future"}}""")
        }
        assertEquals(PortableConfigurationErrorCode.UNSUPPORTED_SCHEMA_VERSION, future.code)
        assertEquals(4, future.schemaVersion)

        listOf(0, -1).forEach { version ->
            val error = assertThrows(PortableConfigurationException::class.java) {
                PortableBookConfigurationRestorer.parse("""{"schemaVersion":$version,"book":{"title":"Bad"}}""")
            }
            assertEquals(PortableConfigurationErrorCode.UNSUPPORTED_SCHEMA_VERSION, error.code)
            assertEquals(version, error.schemaVersion)
        }
    }

    @Test
    fun `rejects malformed JSON and invalid content`() {
        listOf("", "{not-json", "[]", """{"schemaVersion":"3","book":{"title":"X"}}""").forEach { source ->
            val error = assertThrows(PortableConfigurationException::class.java) {
                PortableBookConfigurationRestorer.parse(source)
            }
            assertEquals(PortableConfigurationErrorCode.MALFORMED_JSON, error.code)
        }

        val missingBook = assertThrows(PortableConfigurationException::class.java) {
            PortableBookConfigurationRestorer.parse(
                """{"schemaVersion":3,"automation":{"mode":"MANUAL","density":"ADAPTIVE","customImageCount":4,"preGenerateChapters":1}}"""
            )
        }
        assertEquals(PortableConfigurationErrorCode.INVALID_CONTENT, missingBook.code)

        val blankTitle = assertThrows(PortableConfigurationException::class.java) {
            PortableBookConfigurationRestorer.parse("""{"schemaVersion":3,"book":{"title":"  "}}""")
        }
        assertEquals(PortableConfigurationErrorCode.INVALID_CONTENT, blankTitle.code)

        val badAutomation = assertThrows(PortableConfigurationException::class.java) {
            PortableBookConfigurationRestorer.parse(
                """{"schemaVersion":3,"book":{"title":"X"},"automation":{"mode":"UNKNOWN","density":"ADAPTIVE","customImageCount":4,"preGenerateChapters":1}}"""
            )
        }
        assertEquals(PortableConfigurationErrorCode.INVALID_CONTENT, badAutomation.code)

        val duplicateCharacters = assertThrows(PortableConfigurationException::class.java) {
            PortableBookConfigurationRestorer.parse(
                """
                {"schemaVersion":3,"book":{"title":"X"},"characters":[
                  {"portableKey":"c1","displayName":"A"},
                  {"portableKey":"c1","displayName":"B"}
                ]}
                """.trimIndent()
            )
        }
        assertEquals(PortableConfigurationErrorCode.INVALID_CONTENT, duplicateCharacters.code)

        val badGenerationPreset = assertThrows(PortableConfigurationException::class.java) {
            PortableBookConfigurationRestorer.parse(
                """
                {"schemaVersion":3,"book":{"title":"X","generationPreset":{
                  "modelFamily":"novelai","width":0,"height":1216,"steps":28,"scale":5.0,
                  "sampler":"k_euler","noiseSchedule":"native"
                }}}
                """.trimIndent()
            )
        }
        assertEquals(PortableConfigurationErrorCode.INVALID_CONTENT, badGenerationPreset.code)
    }

    @Test
    fun `preview summarizes counts and merge keep existing only adds missing items`() {
        val snapshot = PortableBookConfigurationRestorer.parse(sampleEncoded())
        val plan = PortableConfigurationMergePlanner.plan(
            snapshot = snapshot,
            local = sampleLocalConfiguration(),
            strategy = PortableConfigConflictStrategy.MERGE_KEEP_EXISTING,
            targetBookId = 42L
        )
        val summary = PortableConfigurationMergePlanner.summarize(snapshot, plan)

        assertEquals(3, summary.schemaVersion)
        assertEquals("Night Voyage", summary.sourceTitle)
        assertEquals("SMART_ASSISTED", summary.automationMode)
        assertEquals("RICH", summary.automationDensity)
        assertEquals(4, summary.visualStyleTagCount)
        assertEquals(2, summary.loreEntryCount)
        assertEquals(2, summary.directorPresetCount)
        assertEquals(2, summary.characterCount)
        assertEquals(3, summary.lookCount)
        assertEquals(3, summary.additionCount)
        assertEquals(5, summary.conflictCount)
        assertEquals(0, summary.overwriteCount)
        assertEquals(1, summary.unchangedCount)
        assertTrue(summary.hasChanges)

        assertNull(plan.styleToApply)
        assertNull(plan.automationToApply)
        assertEquals(listOf("Armor"), plan.looksToApply.map { it.name })
        assertEquals(listOf("Castle"), plan.loreEntriesToApply.map { it.title })
        assertEquals(listOf("Natural Director"), plan.directorPresetsToApply.map { it.name })
        assertEquals(42L, plan.loreEntriesToApply.single().bookId)
        assertEquals(LoreScope.BOOK, plan.loreEntriesToApply.single().scope)
        assertEquals(5, plan.conflicts.size)
        assertEquals(PortableConfigCategory.STYLE, plan.conflicts[0].category)
        assertEquals(PortableConfigCategory.AUTOMATION, plan.conflicts[1].category)
        assertEquals(PortableConfigCategory.CHARACTER_LOOK, plan.conflicts[2].category)
        assertEquals(PortableConfigCategory.LORE_ENTRY, plan.conflicts[3].category)
        assertEquals(PortableConfigCategory.DIRECTOR_PRESET, plan.conflicts[4].category)
        assertEquals(3, plan.appliedItemCount)
    }

    @Test
    fun `overwrite matching replaces conflicts by id or name`() {
        val snapshot = PortableBookConfigurationRestorer.parse(sampleEncoded())
        val plan = PortableConfigurationMergePlanner.plan(
            snapshot = snapshot,
            local = sampleLocalConfiguration(),
            strategy = PortableConfigConflictStrategy.OVERWRITE_MATCHING,
            targetBookId = 42L
        )

        assertNotNull(plan.styleToApply)
        assertTrue(plan.styleToApply!!.natural.contains("ink wash"))
        assertNotNull(plan.automationToApply)
        assertEquals(IllustrationAutomationMode.SMART_ASSISTED, plan.automationToApply!!.mode)
        assertEquals(IllustrationDensity.RICH, plan.automationToApply!!.density)
        assertEquals(5, plan.automationToApply!!.customImageCount)
        assertEquals(2, plan.automationToApply!!.preGenerateChapters)

        assertEquals(2, plan.looksToApply.size)
        val armor = plan.looksToApply.first { it.name == "Armor" }
        assertEquals(5, armor.sinceChapter)
        val overwrittenCoat = plan.looksToApply.first { it.name == "Coat" }
        assertEquals("local-lin-coat", overwrittenCoat.id)
        assertEquals("winter coat", overwrittenCoat.tags)

        assertEquals(2, plan.loreEntriesToApply.size)
        val overwrittenRain = plan.loreEntriesToApply.first { it.title == "Rain" }
        assertEquals("local-rain-id", overwrittenRain.id)
        assertEquals("wet asphalt", overwrittenRain.content)
        assertEquals("lore-castle", plan.loreEntriesToApply.first { it.title == "Castle" }.id)

        assertEquals(2, plan.directorPresetsToApply.size)
        val overwrittenDirector = plan.directorPresetsToApply.first { it.name == "Tag Director" }
        assertEquals("local-tag-dp", overwrittenDirector.id)
        assertEquals("tag system", overwrittenDirector.systemPrompt)
        assertEquals("dp-natural", plan.directorPresetsToApply.first { it.name == "Natural Director" }.id)

        assertEquals(3, plan.counts.added)
        assertEquals(5, plan.counts.conflicts)
        assertEquals(5, plan.counts.overwritten)
        assertEquals(1, plan.counts.unchanged)
        assertEquals(8, plan.appliedItemCount)
        assertTrue(plan.hasWrites)
    }

    @Test
    fun `overwrite matching never overwrites built-in director presets`() {
        val snapshot = PortableBookConfigurationSnapshot(
            book = com.mozhi.reader.feature.illustrationexport.portable.PortableBookConfiguration(
                title = "Book",
                visualStyleTags = listOf("ink")
            ),
            directorPresets = listOf(
                PortableDirectorPreset(id = "builtin-tag", name = "Builtin Copy", systemPrompt = "new"),
                PortableDirectorPreset(id = "custom-copy", name = "Built In", systemPrompt = "new")
            )
        )
        val local = PortableLocalConfiguration(
            directorPresets = listOf(
                DirectorPreset(id = "builtin-tag", name = "Built In", builtIn = true)
            )
        )
        val plan = PortableConfigurationMergePlanner.plan(
            snapshot = snapshot,
            local = local,
            strategy = PortableConfigConflictStrategy.OVERWRITE_MATCHING,
            targetBookId = 1L
        )

        assertTrue(plan.directorPresetsToApply.isEmpty())
        assertEquals(2, plan.counts.conflicts)
        assertEquals(0, plan.counts.overwritten)
        assertEquals(2, plan.conflicts.count { it.protectedExisting })
    }

    @Test
    fun `export then restore round trips configuration snapshot consistently`() {
        val originalJson = sampleEncoded()
        val parsed = PortableBookConfigurationRestorer.parse(originalJson)
        val plan = PortableConfigurationMergePlanner.plan(
            snapshot = parsed,
            local = PortableLocalConfiguration(),
            strategy = PortableConfigConflictStrategy.MERGE_KEEP_EXISTING,
            targetBookId = 7L
        )
        assertEquals(9, plan.counts.added)
        assertEquals(9, plan.appliedItemCount)
        val restoredStyle = plan.styleToApply ?: error("style was not planned")
        val restoredPolicy = plan.automationToApply ?: error("automation was not planned")

        val reencoded = PortableBookConfigurationMapper.encode(
            title = parsed.book.title,
            style = restoredStyle,
            looks = plan.looksToApply,
            policy = restoredPolicy,
            loreEntries = plan.loreEntriesToApply,
            directorPresets = plan.directorPresetsToApply
        )
        assertEquals(originalJson, reencoded)
        assertEquals(parsed, PortableBookConfigurationRestorer.parse(reencoded))

        val restoredLocal = PortableLocalConfiguration(
            style = restoredStyle,
            looks = plan.looksToApply,
            automation = restoredPolicy,
            loreEntries = plan.loreEntriesToApply,
            directorPresets = plan.directorPresetsToApply
        )
        val idempotent = PortableConfigurationMergePlanner.plan(
            snapshot = parsed,
            local = restoredLocal,
            strategy = PortableConfigConflictStrategy.MERGE_KEEP_EXISTING,
            targetBookId = 7L
        )
        assertFalse(idempotent.hasWrites)
        assertEquals(0, idempotent.counts.added)
        assertEquals(0, idempotent.counts.conflicts)
        assertEquals(0, idempotent.counts.overwritten)
        assertEquals(9, idempotent.counts.unchanged)
    }

    private fun sampleEncoded(): String = PortableBookConfigurationMapper.encode(
        title = "Night Voyage",
        style = StyleSpec(
            natural = "ink wash, mist",
            tags = "ink, blue",
            negative = "text, watermark",
            size = "832x1216",
            generation = RecipeGenerationParameters(steps = 28, sampler = "k_euler", scale = 5f)
        ),
        looks = listOf(
            LookSpec(
                id = "look-aria-1", characterKey = "Aria", name = "Dress", sinceChapter = 0,
                natural = "silver hair", tags = "dress", attributes = listOf(LookAttribute("eyes", "green"))
            ),
            LookSpec(
                id = "look-aria-2", characterKey = "Aria", name = "Armor", sinceChapter = 5,
                natural = "silver armor", tags = "armor"
            ),
            LookSpec(
                id = "look-lin-1", characterKey = "Lin Wan", name = "Coat", sinceChapter = 12,
                natural = "black hair", tags = "winter coat"
            )
        ),
        policy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.SMART_ASSISTED,
            density = IllustrationDensity.RICH,
            customImageCount = 5,
            preGenerateChapters = 2
        ),
        loreEntries = listOf(
            LoreEntry(id = "lore-rain", title = "Rain", content = "wet asphalt", keys = listOf("rain"), order = 10),
            LoreEntry(id = "lore-castle", title = "Castle", content = "old castle", keys = listOf("castle"), order = 20)
        ),
        directorPresets = listOf(
            DirectorPreset(id = "dp-tag", name = "Tag Director", targetModelType = DirectorModelType.TAG, systemPrompt = "tag system"),
            DirectorPreset(
                id = "dp-natural", name = "Natural Director",
                targetModelType = DirectorModelType.NATURAL_LANGUAGE, systemPrompt = "natural system"
            )
        )
    )

    private fun sampleLocalConfiguration(): PortableLocalConfiguration = PortableLocalConfiguration(
        style = StyleSpec(natural = "local ink", tags = "local", negative = "text"),
        looks = listOf(
            LookSpec(
                id = "local-aria-dress", characterKey = "Aria", name = "Dress", sinceChapter = 0,
                natural = "silver hair", tags = "dress", attributes = listOf(LookAttribute("eyes", "green"))
            ),
            LookSpec(
                id = "local-lin-coat", characterKey = "Lin Wan", name = "Coat", sinceChapter = 12,
                natural = "black hair", tags = "old tags"
            )
        ),
        automation = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.MANUAL),
        loreEntries = listOf(
            LoreEntry(id = "local-rain-id", title = "Rain", content = "local rain text", order = 10)
        ),
        directorPresets = listOf(
            DirectorPreset(id = "local-tag-dp", name = "Tag Director", systemPrompt = "old tag system")
        )
    )
}