package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import org.junit.Assert.assertTrue
import org.junit.Test

/** Over-budget ST prompts stay as editable drafts; XML residue and other defects still fail fast. */
class StPresetBudgetDraftTest {

    private val body = "第1章\n她推开门，月光洒进来。\n窗边的少年回头，轻声笑了。"

    private val reply = """
        <images>
        <image>
        <regex>她推开门</regex>
        <title_styled>推门</title_styled>
        <size>832x1216</size>
        <prompts>
        <scene_composition>1girl, standing, doorway, moonlight, indoors</scene_composition>
        <character_1>
        <prompt>1.3::silver hair, blue eyes::, white dress, smiling</prompt>
        <uc>第1个角色:extra arms, lowres</uc>
        </character_1>
        </prompts>
        </image>
        </images>
    """.trimIndent()

    private val document = StPresetDocument(
        id = "st-budget-test",
        name = "合成预算预设",
        entries = listOf(
            StPresetEntry("m1", "规则", "system", true, "只输出 images XML", 0),
            StPresetEntry("m2", "正文", "user", true, "{{正文}}", 1)
        )
    )

    private fun input(outcome: StDirectorOutcome): GenerationSessionInput {
        val director = DirectorPresetSnapshot(id = "builtin-tag", name = "Tag 词组风格",
            qualityPrefix = "masterpiece, best quality", negativePrompt = "lowres")
        return GenerationSessionInput(
            bookId = 1L, chapterIndex = 0, stableAnchor = "anchor",
            passages = outcome.passages, bodyHash = "hash", authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to body.length),
            characterSnapshot = listOf(CharacterSnapshot("c1", "她", "silver hair", "white dress", 0, 10)),
            lore = LoreSnapshot.EMPTY, recipe = ImageRecipe(), schemeId = "scheme", configFingerprint = "cfg",
            director = director, stDirector = outcome.snapshot
        )
    }

    @Test
    fun overBudgetStPromptBecomesEditableDraftInsteadOfThrowing() {
        val outcome = StPresetDirector.parseOutcome(document, reply, body, 0, body.length)
        val sessionInput = input(outcome)
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 6,
            maxPromptChars = 20, maxNegativePromptChars = 20)
        val shot = PlannedShot(id = "shot-0", order = 0, passageIds = listOf("st-img-0"), summary = "推门")

        val frozen = StPresetFrozenPrompt.freeze(sessionInput, shot, caps)

        assertTrue(frozen.draft)
        assertTrue(frozen.positive.length > 20)
        assertTrue(frozen.positive.contains("1girl, standing, doorway"))
        val budget = StPresetFrozenPrompt.stPromptBudgetError(
            frozen.positive, frozen.negative, frozen.character, caps)
        assertTrue(budget.orEmpty().contains("提示词超出模型预算"))
        assertTrue(budget.orEmpty().contains("上限 20 字符"))
        assertTrue(budget.orEmpty().contains("请点击编辑缩短后重新审核"))
        val strict = runCatching { StPresetFrozenPrompt.validate(
            frozen.positive, frozen.negative, frozen.character, caps) }.exceptionOrNull()
        assertTrue(strict is IllegalArgumentException)
        assertTrue(strict!!.message.orEmpty().contains("当前 ${frozen.positive.length} / 上限 20 字符"))
    }

    @Test
    fun xmlResidueStillFailsFastEvenWithSmallBudget() {
        val outcome = StPresetDirector.parseOutcome(document, reply, body, 0, body.length)
        val broken = input(outcome.copy(snapshot = outcome.snapshot.copy(
            images = outcome.snapshot.images.mapIndexed { index, image ->
                if (index == 0) image.copy(sceneComposition = "<images>1girl, standing") else image
            })))
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 6, maxPromptChars = 20)
        val shot = PlannedShot(id = "shot-0", order = 0, passageIds = listOf("st-img-0"), summary = "推门")
        val error = runCatching { StPresetFrozenPrompt.freeze(broken, shot, caps) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message.orEmpty().contains("XML"))
    }
}