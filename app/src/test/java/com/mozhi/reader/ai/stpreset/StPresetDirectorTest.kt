package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ModelFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic fixtures only: no real user preset text is stored in the repository. */
class StPresetDirectorTest {

    private val body = "第1章\n她推开门，月光洒进来。\n窗边的少年回头，轻声笑了。"

    private val reply = """
        <thinking>some private reasoning</thinking>
        <images>
        <image>
        <regex>她推开门</regex>
        <title_styled>推门</title_styled>
        <Tag_think>moonlight at the door</Tag_think>
        <size>832x1216</size>
        <prompts>
        <scene_composition>1girl, standing, doorway, moonlight, indoors</scene_composition>
        <character_1>
        <prompt>1.3::silver hair, blue eyes::, white dress, smiling</prompt>
        <centers>0.4,0.5</centers>
        <uc>第1个角色:extra arms, lowres</uc>
        </character_1>
        </prompts>
        </image>
        <image>
        <regex>窗边的少年回头</regex>
        <title_styled>少年回头</title_styled>
        <Tag_think>boy by the window</Tag_think>
        <size>1216x832</size>
        <prompts>
        <scene_composition>2girls, outdoors, evening</scene_composition>
        <character_1>
        <prompt>short black hair, brown eyes, school uniform</prompt>
        <centers>0.3,0.5</centers>
        <uc>第1个角色:bad hands</uc>
        </character_1>
        <character_2>
        <prompt>1.2::long red hair::, red eyes, cloak</prompt>
        <centers>0.7,0.5</centers>
        <uc>第2个角色:blurry</uc>
        </character_2>
        </prompts>
        </image>
        </images>
    """.trimIndent()

    private val document = StPresetDocument(
        id = "st-multi-test",
        name = "合成多图预设",
        entries = listOf(
            StPresetEntry("m1", "规则", "system", true, "只输出 images XML", 0),
            StPresetEntry("m2", "正文", "user", true, "{{正文}}", 1),
            StPresetEntry("m3", "确认", "assistant", true, "收到", 2)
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
    fun messagesKeepRoleOrderAndFillHostPlaceholders() {
        val input = StDirectorInput(body = body, readableEnd = body.length, context = "前情", userRequest = "画两镜")
        val rendered = StPresetDirector.buildMessages(document, input)
        assertEquals(3, rendered.messages.size)
        assertEquals("只输出 images XML", rendered.messages[0].content)
        assertEquals(body, rendered.messages[1].content)
        assertEquals("收到", rendered.messages[2].content)
    }

    @Test
    fun outcomeMapsAnchorsToUtf16OffsetsAndShots() {
        val outcome = StPresetDirector.parseOutcome(document, reply, body, 0, body.length)
        assertEquals(2, outcome.passages.size)
        assertEquals(2, outcome.proposals.size)
        assertEquals(body.indexOf("她推开门"), outcome.passages[0].startOffset)
        // 少于 6 字的短锚点自动扩展到所在完整句子。
        assertEquals("她推开门，月光洒进来。", outcome.passages[0].text)
        assertEquals(body.substring(outcome.passages[1].startOffset, outcome.passages[1].endOffset), "窗边的少年回头")
        outcome.passages.forEach { assertEquals(it.text, body.substring(it.startOffset, it.endOffset)) }
        assertEquals(listOf("st-img-0"), outcome.proposals[0].passageIds)
        assertEquals("推门", outcome.proposals[0].summary)
    }

    @Test
    fun freezeKeepsWeightsCharacterSlotsAndUc() {
        val outcome = StPresetDirector.parseOutcome(document, reply, body, 0, body.length)
        val sessionInput = input(outcome)
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 6,
            modelFamily = ModelFamily.NOVELAI_V4)
        val first = PlannedShot(id = "shot-0", order = 0, passageIds = listOf("st-img-0"), summary = "推门")
        val frozen = StPresetFrozenPrompt.freeze(sessionInput, first, caps)
        assertEquals("masterpiece, best quality, 1girl, standing, doorway, moonlight, indoors", frozen.positive)
        assertEquals(listOf("1.3::silver hair, blue eyes::, white dress, smiling"), frozen.character)
        assertEquals(listOf("extra arms, lowres"), frozen.characterNegativePrompts)
        assertFalse(frozen.negative.contains("extra arms"))
        assertEquals(1, Regex("lowres").findAll(frozen.negative).count())
        assertEquals("st-multi-test", sessionInput.stDirector?.presetId)
        assertEquals(sessionInput.recipe.copy(promptOverride = frozen.positive, exactRequest = true).references,
            frozen.recipe.references)
        assertEquals(frozen.character, frozen.recipe.frozenCharacterPrompts)

        val second = PlannedShot(id = "shot-1", order = 1, passageIds = listOf("st-img-1"), summary = "少年回头")
        val frozenSecond = StPresetFrozenPrompt.freeze(sessionInput, second, caps)
        assertEquals(2, frozenSecond.character.size)
        assertTrue(frozenSecond.character[1].startsWith("1.2::long red hair::"))
        assertEquals(listOf("bad hands", "blurry"), frozenSecond.characterNegativePrompts)
        assertEquals(1, Regex("bad hands").findAll(frozenSecond.negative).count())
        assertEquals(1, Regex("blurry").findAll(frozenSecond.negative).count())
        assertEquals(frozenSecond.approvedInputFingerprint, sessionFingerprint(sessionInput))
    }

    @Test
    fun validationRejectsUnbalancedWeightsChineseAndXml() {
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 6)
        val ok = StPresetFrozenPrompt.freeze(
            input(StPresetDirector.parseOutcome(document, reply, body, 0, body.length)),
            PlannedShot(id = "s", order = 0, passageIds = listOf("st-img-0"), summary = "x"), caps
        )
        val failures = listOf(
            Triple("1.3::unclosed weight, smile", ok.negative, ok.character),
            Triple("白发, smile", ok.negative, ok.character),
            Triple("<images>tag</images>", ok.negative, ok.character),
            Triple(ok.positive, ok.negative, listOf(""))
        )
        failures.forEach { (positive, negative, characters) ->
            val error = runCatching { StPresetFrozenPrompt.validate(positive, negative, characters, caps) }.exceptionOrNull()
            assertTrue("应拒绝：$positive / ${error?.message}",
                error is IllegalArgumentException || error?.javaClass?.simpleName?.contains("Unsupported") == true)
        }
    }

    @Test
    fun frozenFingerprintInvalidatesWhenFrozenImagesChange() {
        val outcome = StPresetDirector.parseOutcome(document, reply, body, 0, body.length)
        val sessionInput = input(outcome)
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 6)
        val shot = PlannedShot(id = "s", order = 0, passageIds = listOf("st-img-0"), summary = "x")
        val frozen = StPresetFrozenPrompt.freeze(sessionInput, shot, caps)
        val changed = sessionInput.copy(stDirector = sessionInput.stDirector!!.copy(
            images = sessionInput.stDirector!!.images.mapIndexed { i, image ->
                if (i == 0) image.copy(sceneComposition = "1girl, running") else image
            }))
        assertNotEquals(frozen.approvedInputFingerprint, sessionFingerprint(changed))
        assertNotEquals(frozen.fingerprint, sessionFingerprint(changed))
    }

    @Test
    fun buildMessagesAppliesSavedVariableOverrides() {
        val withVars = StPresetDocument(
            id = "st-vars", name = "合成变量预设",
            entries = listOf(
                StPresetEntry("v1", "变量", "system", true, "{@setvar::生图数量::1@}{@setvar::彩蛋开关::关@}", 0),
                StPresetEntry("v2", "正文", "user", true, "数量={@getvar::生图数量@} 彩蛋={@getvar::彩蛋开关@}", 1)
            ),
            variableOverrides = mapOf("生图数量" to "4", "彩蛋开关" to "开")
        )
        val rendered = StPresetDirector.buildMessages(withVars, StDirectorInput(body = body, readableEnd = body.length))
        assertEquals(listOf("数量=4 彩蛋=开"), rendered.messages.map { it.content })
        assertEquals("4", rendered.variables["生图数量"])
        assertEquals("开", rendered.variables["彩蛋开关"])
    }

    @Test
    fun carryStSnapshotKeepsFingerprintForLiveValidation() {
        val outcome = StPresetDirector.parseOutcome(document, reply, body, 0, body.length)
        val stored = input(outcome)
        val freshWithoutSnapshot = stored.copy(stDirector = null)
        assertNotEquals(sessionFingerprint(stored), sessionFingerprint(freshWithoutSnapshot))
        val carried = StPresetDirector.carryStSnapshot(stored, freshWithoutSnapshot)
        assertEquals(sessionFingerprint(stored), sessionFingerprint(carried))
        assertEquals("st-multi-test", carried.stDirector?.presetId)
        val plain = StPresetDirector.carryStSnapshot(freshWithoutSnapshot, freshWithoutSnapshot)
        assertEquals(null, plain.stDirector)
    }

    @Test
    fun explicitWorldbookTriggerPlaceholderRemainsCompatibleWithoutFallback() {
        val doc = StPresetDocument(
            id = "st-wb-legacy", name = "世界书预设",
            entries = listOf(StPresetEntry("w1", "设定", "system", true, "视觉设定：{{世界书触发}}", 0))
        )
        val merged = "【常驻设定】蓝灯规则\n\n【本段命中】绿灯规则"
        val rendered = StPresetDirector.buildMessages(doc,
            StDirectorInput(body = body, readableEnd = body.length, loreText = merged))
        assertEquals(1, rendered.messages.size)
        assertEquals(ChatRole.SYSTEM, rendered.messages[0].role)
        assertEquals("视觉设定：$merged", rendered.messages[0].content)
        assertFalse(rendered.warnings.any { it.contains("兜底") })
    }

    @Test
    fun worldInfoBeforeAndAfterInjectConstantAndTriggeredLoreSeparately() {
        val doc = StPresetDocument(
            id = "st-wb-split", name = "双通道预设",
            entries = listOf(
                StPresetEntry("b", "蓝灯", "system", true,
                    "前={{worldInfoBefore}} 别名={{world_info_before}}", 0),
                StPresetEntry("a", "绿灯", "user", true,
                    "后={{worldInfoAfter}} 别名={{world_info_after}}", 1)
            )
        )
        val input = StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "【常驻设定】蓝灯规则",
            triggeredLoreText = "【本段命中】绿灯规则"
        )
        val rendered = StPresetDirector.buildMessages(doc, input)
        assertEquals(2, rendered.messages.size)
        assertEquals("前=【常驻设定】蓝灯规则 别名=【常驻设定】蓝灯规则", rendered.messages[0].content)
        assertEquals("后=【本段命中】绿灯规则 别名=【本段命中】绿灯规则", rendered.messages[1].content)
        assertFalse(rendered.warnings.any { it.contains("兜底") })
        val vars = StPresetDirector.buildVariables(input)
        assertEquals("【常驻设定】蓝灯规则\n\n【本段命中】绿灯规则", vars.worldbookTrigger)
        assertEquals("【常驻设定】蓝灯规则", vars.constantLoreText)
        assertEquals("【本段命中】绿灯规则", vars.triggeredLoreText)
    }

    @Test
    fun presetWithoutAnyWorldbookPlaceholderFallsBackToStandaloneSystemMessage() {
        val doc = StPresetDocument(
            id = "st-wb-fallback", name = "无占位符预设",
            entries = listOf(
                StPresetEntry("s", "系统", "system", true, "只输出 images XML", 0),
                StPresetEntry("u", "正文", "user", true, "{{正文}}", 1),
                StPresetEntry("off", "停用", "system", false, "{{worldInfoBefore}}", 2)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "【常驻设定】蓝灯规则",
            triggeredLoreText = "【本段命中】绿灯规则"
        ))
        assertEquals(3, rendered.messages.size)
        assertEquals(ChatRole.SYSTEM, rendered.messages[0].role)
        assertEquals("【常驻设定】蓝灯规则\n\n【本段命中】绿灯规则", rendered.messages[0].content)
        assertEquals("只输出 images XML", rendered.messages[1].content)
        assertEquals(body, rendered.messages[2].content)
        assertTrue(rendered.warnings.any { it.contains("兜底") && it.contains("视觉设定") })
    }

    @Test
    fun fallbackDoesNotInsertEmptySystemMessageWhenNoLoreMatched() {
        val doc = StPresetDocument(
            id = "st-wb-empty", name = "无命中预设",
            entries = listOf(
                StPresetEntry("s", "系统", "system", true, "只输出 images XML", 0),
                StPresetEntry("u", "正文", "user", true, "{{正文}}", 1)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(body = body, readableEnd = body.length))
        assertEquals(2, rendered.messages.size)
        assertEquals(listOf(ChatRole.SYSTEM, ChatRole.USER), rendered.messages.map { it.role })
        assertEquals(listOf("只输出 images XML", body), rendered.messages.map { it.content })
        assertFalse(rendered.warnings.any { it.contains("兜底") })
    }

    @Test
    fun stFrozenPromptCarriesPresetNameAndLoreHitsIntoAuditSources() {
        val hits = listOf(
            FrozenLoreHit("blue-1", "常驻画风", true, contentPreview = "silver hair, blue eyes"),
            FrozenLoreHit("green-1", "雨夜触发", false, listOf("回头"), contentPreview = "rainy night, streetlight")
        )
        val outcome = StPresetDirector.parseOutcome(document, reply, body, 0, body.length, hits)
        val sessionInput = input(outcome)
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 6,
            modelFamily = ModelFamily.NOVELAI_V4)
        val frozen = StPresetFrozenPrompt.freeze(sessionInput,
            PlannedShot(id = "shot-0", order = 0, passageIds = listOf("st-img-0"), summary = "推门"), caps)
        assertEquals("合成多图预设", frozen.directorPresetName)
        assertEquals(hits, frozen.loreHits)
        val constant = frozen.promptSources.single { it.id == "lore:blue-1" }
        assertEquals(PromptSourceKind.LORE_CONSTANT, constant.kind)
        assertEquals("常驻画风", constant.label)
        assertTrue(constant.tags.contains("silver hair"))
        val triggered = frozen.promptSources.single { it.id == "lore:green-1" }
        assertEquals(PromptSourceKind.LORE_TRIGGERED, triggered.kind)
        assertTrue(triggered.label.contains("雨夜触发") && triggered.label.contains("回头"))
        assertTrue(triggered.tags.any { it.contains("rainy night") })
        val scene = frozen.promptSources.single { it.id == "st:scene" }
        assertEquals(PromptSourceKind.DIRECTOR_PRESET, scene.kind)
        assertTrue(scene.label.contains("合成多图预设"))
    }

    @Test
    fun worldInfoBeforeOnlyFallsBackToTriggeredLore() {
        val doc = StPresetDocument(
            id = "st-wb-before-only", name = "单侧蓝灯",
            entries = listOf(
                StPresetEntry("b", "蓝灯", "system", true, "前={{worldInfoBefore}}", 0)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "【常驻设定】蓝灯规则",
            triggeredLoreText = "【本段命中】绿灯规则"
        ))
        assertEquals(2, rendered.messages.size)
        assertEquals(ChatRole.SYSTEM, rendered.messages[0].role)
        assertEquals("【本段命中】绿灯规则", rendered.messages[0].content)
        assertEquals("前=【常驻设定】蓝灯规则", rendered.messages[1].content)
        assertTrue(rendered.warnings.any { it.contains("绿灯触发设定") && it.contains("兜底") })
        assertFalse(rendered.warnings.any { it.contains("蓝灯常驻设定") })
    }

    @Test
    fun worldInfoAfterOnlyFallsBackToConstantLore() {
        val doc = StPresetDocument(
            id = "st-wb-after-only", name = "单侧绿灯",
            entries = listOf(
                StPresetEntry("a", "绿灯", "user", true, "后={{worldInfoAfter}}", 0)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "【常驻设定】蓝灯规则",
            triggeredLoreText = "【本段命中】绿灯规则"
        ))
        assertEquals(2, rendered.messages.size)
        assertEquals(ChatRole.SYSTEM, rendered.messages[0].role)
        assertEquals("【常驻设定】蓝灯规则", rendered.messages[0].content)
        assertEquals("后=【本段命中】绿灯规则", rendered.messages[1].content)
        assertTrue(rendered.warnings.any { it.contains("蓝灯常驻设定") && it.contains("兜底") })
        assertFalse(rendered.warnings.any { it.contains("绿灯触发设定") })
    }

    @Test
    fun placeholderInsideFalseIfBranchDoesNotBlockFallback() {
        val doc = StPresetDocument(
            id = "st-wb-false-if", name = "假分支预设",
            entries = listOf(
                StPresetEntry("s", "分支", "system", true,
                    "{@setvar::开关::关@}{@if {@getvar::开关@}@}假分支={{worldInfoBefore}}{@/if@}", 0),
                StPresetEntry("u", "正文", "user", true, "{{正文}}", 1)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "【常驻设定】蓝灯规则",
            triggeredLoreText = "【本段命中】绿灯规则"
        ))
        assertEquals(2, rendered.messages.size)
        assertEquals(ChatRole.SYSTEM, rendered.messages[0].role)
        assertEquals("【常驻设定】蓝灯规则\n\n【本段命中】绿灯规则", rendered.messages[0].content)
        assertEquals(body, rendered.messages[1].content)
        assertTrue(rendered.warnings.any {
            it.contains("兜底") && it.contains("蓝灯常驻设定") && it.contains("绿灯触发设定")
        })
    }

    @Test
    fun bareTextMentioningWorldInfoBeforeDoesNotBlockFallback() {
        val doc = StPresetDocument(
            id = "st-wb-bare-text", name = "裸文本预设",
            entries = listOf(
                StPresetEntry("s", "说明", "system", true,
                    "说明：worldInfoBefore 只是普通文本，不是占位符。", 0),
                StPresetEntry("u", "正文", "user", true, "{{正文}}", 1)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "【常驻设定】蓝灯规则",
            triggeredLoreText = "【本段命中】绿灯规则"
        ))
        assertEquals(3, rendered.messages.size)
        assertEquals(ChatRole.SYSTEM, rendered.messages[0].role)
        assertEquals("【常驻设定】蓝灯规则\n\n【本段命中】绿灯规则", rendered.messages[0].content)
        assertEquals("说明：worldInfoBefore 只是普通文本，不是占位符。", rendered.messages[1].content)
        assertEquals(body, rendered.messages[2].content)
        assertTrue(rendered.warnings.any {
            it.contains("兜底") && it.contains("蓝灯常驻设定") && it.contains("绿灯触发设定")
        })
    }

    @Test
    fun setvarExpandedWorldbookPlaceholderCountsAsUsedChannel() {
        val doc = StPresetDocument(
            id = "st-wb-setvar", name = "变量占位符预设",
            entries = listOf(
                StPresetEntry("s", "变量", "system", true,
                    "{@setvar::前文::{{worldInfoBefore}}@}前={@getvar::前文@} 后={{worldInfoAfter}}", 0)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "【常驻设定】蓝灯规则",
            triggeredLoreText = "【本段命中】绿灯规则"
        ))
        assertEquals(1, rendered.messages.size)
        assertEquals("前=【常驻设定】蓝灯规则 后=【本段命中】绿灯规则", rendered.messages[0].content)
        assertFalse(rendered.warnings.any { it.contains("兜底") })
    }

    @Test
    fun worldInfoPlaceholdersEvaluateLoreWithSavedVariableOverrides() {
        val doc = StPresetDocument(
            id = "st-wb-placeholder-vars", name = "占位符变量联动",
            variableOverrides = mapOf("画风" to "水彩"),
            entries = listOf(
                StPresetEntry("b", "设定", "system", true, "{{worldInfoBefore}}/{{世界书触发}}", 0)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "{@getvar::画风@}",
            loreText = "{@if 画风 == \"水彩\"@}命中{@/if@}"
        ))
        assertEquals("水彩/命中", rendered.messages.single().content)
        assertTrue(rendered.warnings.isEmpty())
    }

    @Test
    fun fallbackSystemLoreUsesFinalVariablesSnapshotReadOnly() {
        val doc = StPresetDocument(
            id = "st-wb-fallback-vars", name = "兜底变量联动",
            entries = listOf(
                StPresetEntry("s", "变量", "system", true, "{@setvar::画风::水彩@}{@setvar::色调::暖@}", 0),
                StPresetEntry("u", "正文", "user", true, "{{正文}}", 1)
            ),
            variableOverrides = mapOf("画风" to "油画")
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length,
            constantLoreText = "花={@getvar::画风@} 调={@getvar::色调@} {@if 色调 == \"暖\"@}暖色{@/if@}{@setvar::画风::被篡改@}",
            triggeredLoreText = "触={{getvar::画风}}"
        ))
        assertEquals(2, rendered.messages.size)
        assertEquals(ChatRole.SYSTEM, rendered.messages[0].role)
        assertEquals("花=油画 调=暖 暖色\n\n触=油画", rendered.messages[0].content)
        assertEquals(body, rendered.messages[1].content)
        assertEquals("油画", rendered.variables["画风"])
        assertEquals("暖", rendered.variables["色调"])
        assertTrue(rendered.warnings.any { it.contains("兜底") })
        assertTrue(rendered.warnings.any { it.contains("视觉设定中的写变量指令不会执行") })
    }

    @Test
    fun buildMessagesEnforcesConditionalTriggersFromBody() {
        val doc = StPresetDocument(
            id = "st-trigger", name = "条件触发预设",
            entries = listOf(
                StPresetEntry("rule", "规则", "system", true, "规则", 0),
                StPresetEntry("hit", "命中", "system", true, "命中月光", 1,
                    triggerMode = "keyword", triggerWords = listOf("月光")),
                StPresetEntry("miss", "跳过", "system", true, "雨夜不应发送", 2,
                    triggerMode = "keyword", triggerWords = listOf("雨夜")),
                StPresetEntry("body", "正文", "user", true, "{{正文}}", 3)
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(body = body, readableEnd = body.length))
        assertEquals(listOf("规则", "命中月光", body), rendered.messages.map { it.content })
        assertTrue(rendered.warnings.any { it.contains("已跳过 1 条条件未命中") })
    }

    @Test
    fun conditionalEntriesTriggerOnUserRequestAndWorldbookLore() {
        val doc = StPresetDocument(
            id = "st-trigger-lore", name = "条件来源预设",
            entries = listOf(
                StPresetEntry("req", "需求", "system", true, "需求命中", 0,
                    triggerMode = "keyword", triggerWords = listOf("画两镜")),
                StPresetEntry("lore", "设定", "system", true, "设定命中：{{worldInfoBefore}}", 1,
                    triggerMode = "keyword", triggerWords = listOf("蓝灯规则"))
            )
        )
        val rendered = StPresetDirector.buildMessages(doc, StDirectorInput(
            body = body, readableEnd = body.length, userRequest = "画两镜", constantLoreText = "【常驻设定】蓝灯规则"
        ))
        assertEquals(listOf("需求命中", "设定命中：【常驻设定】蓝灯规则"), rendered.messages.map { it.content })
        assertFalse(rendered.warnings.any { it.contains("兜底") })
    }
}