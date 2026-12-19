package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** NAI 4.5 budget overruns keep an editable draft instead of discarding the freshly planned prompt. */
class NovelAiSessionBudgetDraftTest {

    private fun input() = GenerationSessionInput(
        bookId = 7,
        chapterIndex = 2,
        stableAnchor = "anchor-one",
        passages = listOf(SelectedPassage("one", 2, 10, 13, "雨停了", "anchor-one")),
        bodyHash = "body-v1",
        authorizedChapterIndexes = setOf(2),
        authorizedEndOffsets = mapOf(2 to 40),
        characterSnapshot = emptyList(),
        lore = LoreSnapshot.EMPTY,
        recipe = ImageRecipe(),
        schemeId = "scheme",
        configFingerprint = "config-v1",
        director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
    )

    @Test
    fun overBudgetDirectedPromptIsKeptAsEditableDraftWithBudgetNotice() = runBlocking {
        val sessionInput = input()
        val caps = ImageCapabilities(tags = true, maxPromptChars = 40, maxNegativePromptChars = 4000)
        val scene = (1..20).joinToString(", ") { "very_long_english_tag_$it" }
        val plan = DirectorPlan(recipe = sessionInput.recipe, scene = scene, hits = LoreHits())
        var rewrites = 0

        val frozen = freezeDirectedPrompt(sessionInput, plan, caps) {
            rewrites++
            error("不应重写英文提示词")
        }

        assertTrue(frozen.draft)
        assertTrue(frozen.positive.length > 40)
        assertEquals(0, rewrites)
        val strict = runCatching {
            validateDirectedFields(frozen.positive, frozen.negative, frozen.targetModelType, caps)
        }.exceptionOrNull()
        assertTrue(strict is IllegalArgumentException)
        assertTrue(strict!!.message.orEmpty().contains("当前 ${frozen.positive.length} / 上限 40 字符"))
        assertTrue(strict.message.orEmpty().contains("请点击编辑缩短后重新审核"))
    }

    @Test
    fun withinBudgetDirectedPromptStillFreezesAsApprovedCandidate() = runBlocking {
        val sessionInput = input()
        val caps = ImageCapabilities(tags = true, maxPromptChars = 2_400, maxNegativePromptChars = 4000)
        val plan = DirectorPlan(recipe = sessionInput.recipe, scene = "white dress girl, rainy night",
            hits = LoreHits())
        val frozen = freezeDirectedPrompt(sessionInput, plan, caps) { error("不应重写") }
        assertFalse(frozen.draft)
        validateDirectedFields(frozen.positive, frozen.negative, frozen.targetModelType, caps)
    }
}