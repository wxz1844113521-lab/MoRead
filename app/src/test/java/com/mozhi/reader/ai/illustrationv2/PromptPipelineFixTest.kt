package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.director.DirectorPresetStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Regression coverage for the v1.37 prompt-pipeline fixes (#1 planner lore, #2-#6 prompt normalization/drafts). */
class PromptPipelineFixTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun tagPreset(
        prefix: String = "masterpiece, best quality",
        negative: String = "lowres"
    ) = DirectorPresetSnapshot(
        id = DirectorPresets.TAG_ID, name = "Tag 词组风格",
        targetModelType = DirectorModelType.TAG, qualityPrefix = prefix, negativePrompt = negative
    )

    private fun naturalPreset() = DirectorPresetSnapshot(
        id = DirectorPresets.NATURAL_ID, name = "自然语言长句风格",
        targetModelType = DirectorModelType.NATURAL_LANGUAGE, prefill = "A detailed illustration of "
    )

    private fun sessionInput(director: DirectorPresetSnapshot = tagPreset()) = GenerationSessionInput(
        bookId = 7, chapterIndex = 0, stableAnchor = "anchor",
        passages = listOf(SelectedPassage("one", 0, 0, 3, "雨停了", "anchor")),
        bodyHash = "body-v1", authorizedChapterIndexes = setOf(0), authorizedEndOffsets = mapOf(0 to 3),
        characterSnapshot = emptyList(), lore = LoreSnapshot.EMPTY, recipe = ImageRecipe(),
        schemeId = "scheme", configFingerprint = "cfg-v1", director = director
    )

    // #2: 跟随生图模型能力解析导演类型（自然语言方案不再误选 Tag 导演，反之亦然）。
    @Test fun directorStoreResolvesTagOrNaturalDirectorByImageModelCapabilities() {
        val store = DirectorPresetStore(temporary.newFolder("directors"))

        val tag = store.resolveCurrent(true)
        val natural = store.resolveCurrent(false)

        assertEquals(DirectorPresets.TAG_ID, tag.id)
        assertEquals(DirectorModelType.TAG, tag.targetModelType)
        assertEquals(DirectorPresets.NATURAL_ID, natural.id)
        assertEquals(DirectorModelType.NATURAL_LANGUAGE, natural.targetModelType)
    }

    // #1: 内置多镜规划请求携带 visualLore 时，系统与用户 prompt 都明确注入视觉设定段落。
    @Test fun builtinPlannerCarriesVisualLoreContextIntoMessages() {
        val lore = "- 天空: red sky\n- 雨夜: wet cobblestone street"
        val request = BuiltinPlanRequest(text = "她推开门。", imageLimit = 2, chapterTitle = "第一章", visualLore = lore)

        val messages = BuiltinMultiShotPlanner.buildMessages(request)
        val system = messages.first { it.role == ChatRole.SYSTEM }.content
        val user = messages.first { it.role == ChatRole.USER }.content

        assertTrue(system.contains("consistent with the supplied visual settings"))
        assertTrue(user.contains("【视觉设定"))
        assertTrue(user.contains("- 天空: red sky"))
        assertTrue(user.contains("wet cobblestone street"))

        val plain = BuiltinMultiShotPlanner.buildMessages(request.copy(visualLore = ""))
        assertFalse(plain.first { it.role == ChatRole.USER }.content.contains("【视觉设定"))
    }

    // #3: 闭合与未闭合的 <think>/<thinking>/<reasoning> 思考块都必须彻底剥除。
    @Test fun cleanOutputStripsClosedAndUnclosedThinkingBlocks() {
        val preset = tagPreset(prefix = "")
        assertEquals("1girl, solo", DirectorPromptBuilder.cleanOutput(preset,
            "<think>先分析画面，模型思考过程……</think>\n1girl, solo"))
        assertEquals("1girl, solo", DirectorPromptBuilder.cleanOutput(preset,
            "<thinking>reasoning text</thinking>1girl, solo"))
        assertEquals("1girl, solo", DirectorPromptBuilder.cleanOutput(preset,
            "1girl, solo\n<reasoning>no closing tag inside relay reply"))
        assertEquals("", DirectorPromptBuilder.cleanOutput(preset, "<think>整段都在未闭合思考块里"))
        assertEquals("1girl, solo", DirectorPromptBuilder.cleanOutput(preset,
            "<THINK>Case Insensitive</THINK> 1girl, solo"))
    }

    // #4: Tag 清理归一全角逗号/顿号、去掉孤立末尾句号并保权重去重。
    @Test fun tagCleanOutputNormalizesFullWidthPunctuationPeriodsAndDuplicates() {
        val preset = tagPreset(prefix = "")
        assertEquals("1girl, solo, masterpiece", DirectorPromptBuilder.cleanOutput(preset,
            "1girl，solo、masterpiece, 1girl, solo.  "))
        assertEquals("1.2::silver hair, blue eyes::, white dress", DirectorPromptBuilder.cleanOutput(preset,
            "1.2::silver hair, blue eyes::，1.2::silver hair, blue eyes::，white dress."))
        assertEquals("1girl, solo", DirectorPromptBuilder.cleanOutput(preset, "1girl, solo\n<think>思考中"))
    }

    // #4: Tag 模式下 composePositive 去重 qualityPrefix 与 LLM 输出重复的 quality tag，且通过严格校验。
    @Test fun tagComposePositiveDedupesSharedQualityTagsAndPassesStrictValidation() {
        val preset = tagPreset(prefix = "masterpiece, best quality, very aesthetic, absurdres")
        val scene = "masterpiece, best quality, 1girl, solo, 1girl"
        val positive = DirectorPromptBuilder.composePositive(preset, scene)

        assertEquals("masterpiece, best quality, very aesthetic, absurdres, 1girl, solo", positive)
        val caps = ImageCapabilities(tags = true, maxPromptChars = 2400, maxNegativePromptChars = 4000)
        validateDirectedFields(positive, "lowres", preset.targetModelType, caps)

        val natural = DirectorPromptBuilder.composePositive(naturalPreset(), "A quiet river at dusk.")
        assertEquals("A quiet river at dusk.", natural)
    }

    // #4: 残留非法字符先本地 sanitize 一次修复，不丢弃已生成的提示词；空白仍严格失败不保留空草稿。
    @Test fun freezeDirectedPromptRepairsSanitizerMismatchLocallyAndRejectsBlankStrictly() = runBlocking {
        val input = sessionInput()
        val caps = ImageCapabilities(tags = true, maxPromptChars = 2400, maxNegativePromptChars = 4000)
        val plan = DirectorPlan(recipe = input.recipe, scene = "1girl, solo……", hits = LoreHits())
        var rewrites = 0

        val frozen = freezeDirectedPrompt(input, plan, caps) {
            rewrites++
            error("清理器可本地修复时不应触发改写")
        }

        assertFalse(frozen.draft)
        assertEquals("masterpiece, best quality, 1girl, solo", frozen.positive)
        assertEquals(0, rewrites)

        val blankInput = sessionInput(tagPreset(prefix = ""))
        val blankPlan = DirectorPlan(recipe = blankInput.recipe, scene = "   ", hits = LoreHits())
        val blankError = runCatching { freezeDirectedPrompt(blankInput, blankPlan, caps) { error("不应改写") } }
            .exceptionOrNull()
        assertTrue(blankError is IllegalArgumentException)
        assertTrue(blankError?.message.orEmpty().contains("不能为空"))
    }

    private fun stInput(
        scene: String,
        characters: List<StDirectorCharacter> = emptyList(),
        preset: DirectorPresetSnapshot = tagPreset()
    ): GenerationSessionInput {
        val passage = SelectedPassage("st-img-0", 0, 0, 11, "她推开门，月光洒进来。", "anchor")
        return GenerationSessionInput(
            bookId = 7, chapterIndex = 0, stableAnchor = "anchor",
            passages = listOf(passage), bodyHash = "body", authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to 11), characterSnapshot = emptyList(),
            lore = LoreSnapshot.EMPTY, recipe = ImageRecipe(), schemeId = "scheme",
            configFingerprint = "cfg", director = preset,
            stDirector = StDirectorSnapshot(
                presetId = "st-test", presetName = "测试多图", images = listOf(
                    StDirectorImage(order = 0, regex = "推门", titleStyled = "推门", size = "832x1216",
                        sceneComposition = scene, characters = characters)
                )
            )
        )
    }

    private fun stShot() = PlannedShot(id = "shot-0", order = 0, passageIds = listOf("st-img-0"), summary = "推门")

    private val perCharacterCaps = ImageCapabilities(
        tags = true, perCharacterPrompt = true, maxCharacters = 4, modelFamily = ModelFamily.NOVELAI_V4
    )

    // #5: ST 路径归一全角逗号/智能引号/全角冒号权重与零宽字符后直接通过严格校验。
    @Test fun stFreezeNormalizesPunctuationSmartQuotesAndWeightsBeforeValidation() {
        val scene = "1girl，standing，“soft light”，zero\u200Bwidth，1.2：：silver hair, blue eyes：："
        val character = StDirectorCharacter(1, "1.3：：silver hair，blue eyes：：，“white dress”", "0.4,0.5")
        val input = stInput(scene, listOf(character))

        val frozen = StPresetFrozenPrompt.freeze(input, stShot(), perCharacterCaps)

        assertFalse(frozen.draft)
        assertEquals("masterpiece, best quality, 1girl, standing, \"soft light\", zerowidth, " +
            "1.2::silver hair, blue eyes::", frozen.positive)
        assertEquals(listOf("1.3::silver hair, blue eyes::, \"white dress\""), frozen.character)
        assertFalse(frozen.positive.contains('\u200B'))
        StPresetFrozenPrompt.validate(frozen.positive, frozen.negative, frozen.character, perCharacterCaps)
    }

    // #5: 偶发中文 / 未闭合权重落为 draft=true 可编辑草稿，但审核期 validate() 仍严格拦截。
    @Test fun stFreezeKeepsOccasionalChineseOrUnclosedWeightsAsEditableDraftWhileValidateStaysStrict() {
        val chinese = StPresetFrozenPrompt.freeze(stInput("1girl, standing, 月光下"), stShot(), perCharacterCaps)
        assertTrue(chinese.draft)
        assertTrue(chinese.positive.contains("月光下"))
        assertTrue(runCatching {
            StPresetFrozenPrompt.validate(chinese.positive, chinese.negative, chinese.character, perCharacterCaps)
        }.isFailure)

        val unbalanced = StPresetFrozenPrompt.freeze(stInput("1girl, 1.2::silver hair, white dress"), stShot(), perCharacterCaps)
        assertTrue(unbalanced.draft)
        val weightError = runCatching {
            StPresetFrozenPrompt.validate(unbalanced.positive, unbalanced.negative,
                unbalanced.character, perCharacterCaps)
        }.exceptionOrNull()
        assertTrue(weightError is IllegalArgumentException)
    }

    // #5: 空白、XML 残留与状态回复仍然快速失败，不会产生空草稿。
    @Test fun stFreezeStillFailsFastForBlankXmlResidueAndStatusReplies() {
        val blankError = runCatching {
            StPresetFrozenPrompt.freeze(stInput("   ", preset = tagPreset(prefix = "")), stShot(), perCharacterCaps)
        }.exceptionOrNull()
        assertTrue(blankError is IllegalArgumentException)
        assertTrue(blankError?.message.orEmpty().contains("不能为空"))

        val xmlError = runCatching {
            StPresetFrozenPrompt.freeze(stInput("<images>1girl, standing"), stShot(), perCharacterCaps)
        }.exceptionOrNull()
        assertTrue(xmlError is IllegalArgumentException)
        assertTrue(xmlError?.message.orEmpty().contains("XML"))

        val statusError = runCatching {
            StPresetFrozenPrompt.freeze(stInput("请求已进入后台并发处理，请稍后重新发送本条消息获取结果。"),
                stShot(), perCharacterCaps)
        }.exceptionOrNull()
        assertTrue(statusError is IllegalArgumentException)
        assertTrue(statusError?.message.orEmpty().contains("异步排队状态文案"))
    }

    // #6: 中转模式（!perCharacterPrompt）合并角色槽位后去重重复画质词/通用 tag，且权重块保持完好。
    @Test fun stRelayMergeDedupesCharacterTagsWhilePreservingWeightSyntax() {
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = false, maxCharacters = 4,
            modelFamily = ModelFamily.NOVELAI_V4)
        val character = StDirectorCharacter(1, "1.2::silver hair, blue eyes::, masterpiece, 2girls, white dress", "0.5,0.5")
        val input = stInput("masterpiece, best quality, 2girls, castle", listOf(character))

        val frozen = StPresetFrozenPrompt.freeze(input, stShot(), caps)

        assertTrue(frozen.character.isEmpty())
        assertEquals("masterpiece, best quality, 2girls, castle, 1.2::silver hair, blue eyes::, white dress",
            frozen.positive)
        assertEquals(1, Regex("(?i)\\bmasterpiece\\b").findAll(frozen.positive).count())
        assertFalse(frozen.draft)
        StPresetFrozenPrompt.validate(frozen.positive, frozen.negative, frozen.character, caps)
    }
}