package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ToolSpec
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.PromptSourceField
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.ai.imports.StMacroHandling
import com.mozhi.reader.ai.imports.StPresetImportKind
import com.mozhi.reader.ai.imports.StPresetImportResult
import com.mozhi.reader.ai.imports.StPresetImportRouter
import com.mozhi.reader.ai.imports.StWorldbookImporter
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmContext
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmCoordinator
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPolishRequest
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPolishResult
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPolisher
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPromptSaver
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offline end-to-end regression for the ST-preset fusion chain:
 * import router → worldbook/TavernHelper read-only import → template rendering with conditional
 * triggers, read-only lore variables and single-sided placeholder fallback → ST director frozen
 * prompt → generate-confirm coordinator loop. Every fixture is minimal synthetic JSON and the chat
 * client is a local fake: no network and no user files are involved.
 */
class StFusionEndToEndRegressionTest {

    private val body = "第1章\n她推开门，月光洒进来，Moonlight 落在窗台，catch the bus 的声音远去。\n窗边的少年回头，轻声笑了。"

    private val multiImagePresetJson = """
        {"合成ST多图模板":{"entries":[
          {"id":"rules","name":"导演规则","role":"system","enabled":true,
           "content":"只输出 <images> XML。画风={@setvar::画风::水彩@}{@setvar::色调::暖@}当前={@getvar::画风@}"},
          {"id":"blue","name":"蓝灯世界书","role":"system","enabled":true,"content":"视觉设定：{{worldInfoBefore}}"},
          {"id":"hit-zh","name":"月光触发","role":"system","enabled":true,
           "triggerMode":"keyword","triggerWords":["月光"],"content":"命中：月光下的银发少女回头。"},
          {"id":"miss-zh","name":"雪夜触发","role":"system","enabled":true,
           "triggerMode":"keyword","triggerWords":["雪夜"],"content":"不应发送 {@setvar::雪夜标记::1@} 雪夜"},
          {"id":"miss-en","name":"英文边界","role":"system","enabled":true,
           "triggerMode":"keyword","triggerWords":["cat"],"content":"不应因 catch 误触发"},
          {"id":"hit-en","name":"英文命中","role":"system","enabled":true,
           "triggerMode":"keyword","triggerWords":["moonlight"],"content":"MOONLIGHT 命中条目"},
          {"id":"body","name":"正文","role":"user","enabled":true,"content":"正文：{{正文}}"}
        ]}}
    """.trimIndent()

    private val lightweightPresetJson = """
        {"name":"合成轻量导演预设","prompts":[
          {"identifier":"plot","name":"Plot","role":"system","content":"根据画面需求写英文提示词","enabled":true},
          {"identifier":"style","name":"Style","role":"user","content":"只输出一行英文标签","enabled":true},
          {"identifier":"off","name":"Off","role":"system","content":"不应导入","enabled":false}],
         "prompt_order":[{"character_id":1,"order":[
           {"identifier":"plot","enabled":true},{"identifier":"style","enabled":true},{"identifier":"off","enabled":true}]}],
         "temperature":0.7,"top_p":0.9,"max_tokens":512}
    """.trimIndent()

    private val v2WorldbookJson = """
        {"name":"合成V2世界书","entries":{
          "0":{"uid":0,"comment":"常驻画风","constant":true,"disable":false,"key":"雨夜","order":10,
               "content":"常驻：银发、蓝眼，保持冷色调。画风={@getvar::画风@}{@setvar::画风::被篡改@}"},
          "1":{"uid":1,"comment":"雨夜触发","constant":false,"disable":false,"key":["回头","雨"],
               "keysecondary":["月光"],"selectiveLogic":1,"order":20,"position":1,"content":"触发：雨夜街灯，角色回头。"},
          "2":{"uid":2,"comment":"已停用","disable":true,"key":"雪夜","content":"停用正文不应注入"},
          "3":{"uid":3,"comment":"含宏与脚本","constant":true,"key":"","order":30,
               "content":"说明<!-- 隐藏注释 --><script>bad()</script><b>保留</b> {{char}} {@getvar::画风@}"}}}
    """.trimIndent()

    private val v3WorldbookJson = """
        {"name":"合成V3世界书","spec":"lorebook_v3","entries":[
          {"uid":10,"comment":"V3常驻","constant":true,"key":[],"order":5,"content":"V3：柔和灯光与暖色调。"},
          {"uid":11,"comment":"V3触发","constant":false,"key":["窗台"],"keysecondary":["灯火"],
           "selectiveLogic":3,"use_regex":true,"order":6,"content":"V3触发：窗台灯火。"}]}
    """.trimIndent()

    private val tavernHelperJson = """
        {"name":"合成TavernHelper包","type":"tavern_helper","scripts":[
          {"name":"脚本甲","type":"script","content":"throw new Error('never run');","info":"脚本说明",
           "data":{
             "worldbook":{"entries":[
               {"uid":21,"comment":"内嵌规则","key":["夜"],"content":"内嵌：<script>x()</script>灯火通明 {{char}}"}]},
             "rules":"规则：<b>柔光</b> {@if 色调 == \"暖\"@}暖调{@/if@}，画风={@getvar::画风@}{@setvar::画风::被篡改@}"}}]}
    """.trimIndent()

    private val pureScriptHelperJson =
        """{"name":"纯脚本包","type":"script","content":"function run() { return 'x'; }","info":"","data":{},"button":{"enabled":true,"text":""}}"""

    private val stReply = """
        <thinking>离线合成推理</thinking>
        <images><image>
        <regex>她推开门</regex><title_styled>推门</title_styled><Tag_think>door opening</Tag_think><size>832x1216</size>
        <prompts>
        <scene_composition>1girl, standing, doorway, moonlight, indoors</scene_composition>
        <character_1>
        <prompt>1.3::silver hair, blue eyes::, white dress, smiling</prompt>
        <centers>0.4,0.5</centers>
        <uc>第1个角色:extra arms, lowres</uc>
        </character_1>
        </prompts>
        </image></images>
    """.trimIndent()

    @Test
    fun importRouterSeparatesMultiImageTemplateFromLightweightPreset() {
        assertEquals(StPresetImportKind.MULTI_IMAGE_TEMPLATE, StPresetImportRouter.classify(multiImagePresetJson))
        val multi = StPresetImportRouter.parse(multiImagePresetJson)
        assertTrue(multi is StPresetImportResult.MultiImageTemplate)
        val document = (multi as StPresetImportResult.MultiImageTemplate).document
        assertEquals("合成ST多图模板", document.name)
        assertEquals(
            listOf("rules", "blue", "hit-zh", "miss-zh", "miss-en", "hit-en", "body"),
            document.entries.map { it.identifier }
        )
        assertTrue(document.entries.first().content.contains("<images>"))

        assertEquals(StPresetImportKind.LIGHTWEIGHT_DIRECTOR, StPresetImportRouter.classify(lightweightPresetJson))
        val light = StPresetImportRouter.parse(lightweightPresetJson)
        assertTrue(light is StPresetImportResult.LightweightDirector)
        val preview = (light as StPresetImportResult.LightweightDirector).preview
        assertEquals("合成轻量导演预设", preview.preset.name)
        assertTrue(preview.preset.systemPrompt.contains("根据画面需求写英文提示词"))
        assertTrue(preview.preset.systemPrompt.contains("只输出一行英文标签"))
        assertFalse(preview.preset.systemPrompt.contains("不应导入"))
        assertTrue(preview.warnings.any { it.contains("关闭的预设条目") })
    }

    @Test
    fun worldbookAndTavernHelperImportsAreReadOnlyWithWarnings() {
        val v2 = StWorldbookImporter.parse(v2WorldbookJson, scope = LoreScope.BOOK, bookId = 42L)
        assertEquals(listOf("st-0", "st-1", "st-2", "st-3"), v2.entries.map { it.id })
        val constant = v2.entries.single { it.title == "常驻画风" }
        assertTrue(constant.isConstant)
        assertEquals(listOf("雨夜"), constant.keys)
        assertTrue(constant.macroWarnings.isNotEmpty())
        val triggered = v2.entries.single { it.title == "雨夜触发" }
        assertEquals(listOf("回头", "雨"), triggered.keys)
        assertEquals(listOf("月光"), triggered.secondaryKeys)
        assertEquals(SelectiveLogic.AND_ALL, triggered.selectiveLogic)
        assertEquals("1", triggered.sourceMetadata["position"]?.toString())
        assertFalse(v2.entries.single { it.title == "已停用" }.enabled)
        val noisy = v2.entries.single { it.title == "含宏与脚本" }
        assertEquals("说明 保留 {{char}} {@getvar::画风@}", noisy.content)
        assertFalse(noisy.content.contains("script"))
        assertFalse(noisy.content.contains("隐藏注释"))
        assertTrue(v2.warnings.any { it.contains("酒馆宏") })
        assertTrue(v2.warnings.any { it.contains("源数据") })

        val stripped = StWorldbookImporter.parse(
            v2WorldbookJson, scope = LoreScope.BOOK, bookId = 42L, macroHandling = StMacroHandling.REMOVE
        )
        val strippedConstant = stripped.entries.single { it.title == "常驻画风" }
        assertFalse(strippedConstant.content.contains("{@"))
        assertTrue(strippedConstant.macroWarnings.isNotEmpty())

        val v3 = StWorldbookImporter.parse(v3WorldbookJson, scope = LoreScope.BOOK, bookId = 42L)
        assertEquals(listOf("st-10", "st-11"), v3.entries.map { it.id })
        val v3Triggered = v3.entries.single { it.title == "V3触发" }
        assertEquals(SelectiveLogic.NOT_ALL, v3Triggered.selectiveLogic)
        assertTrue(v3Triggered.useRegex)
        assertTrue(v3.warnings.any { it.contains("正则触发条目") })

        val helper = StWorldbookImporter.parse(tavernHelperJson, scope = LoreScope.BOOK, bookId = 42L)
        assertEquals(3, helper.entries.size)
        val embedded = helper.entries.single { it.title == "内嵌规则" }
        assertEquals("th-21", embedded.id)
        assertTrue(embedded.isConstant)
        assertTrue(embedded.content.contains("灯火通明"))
        assertFalse(embedded.content.contains("script"))
        assertFalse(embedded.content.contains("x()"))
        assertEquals("embeddedEntries", embedded.sourceMetadata["tavernHelperSource"]?.toString()?.trim('"'))
        assertEquals("脚本甲", embedded.sourceMetadata["tavernHelperScript"]?.toString()?.trim('"'))
        val rules = helper.entries.single { it.title == "脚本甲 · 静态规则" }
        assertTrue(rules.isConstant)
        assertTrue(rules.content.contains("柔光"))
        assertTrue(rules.content.contains("{@getvar::画风@}"))
        assertFalse(rules.content.contains("<b>"))
        assertEquals("staticText", rules.sourceMetadata["tavernHelperSource"]?.toString()?.trim('"'))
        assertEquals("rules", rules.sourceMetadata["tavernHelperField"]?.toString()?.trim('"'))
        assertTrue(helper.entries.any { it.title == "脚本甲 · 静态说明" && it.content == "脚本说明" })
        assertFalse(helper.entries.any { it.content.contains("throw new Error") })
        assertTrue(helper.warnings.any {
            it.contains("检测到 TavernHelper 脚本包：仅安全提取了静态规则文本，所有脚本与变量自动更新逻辑不会执行")
        })
        assertTrue(helper.warnings.any { it.contains("酒馆宏") })

        val error = runCatching {
            StWorldbookImporter.parse(pureScriptHelperJson, scope = LoreScope.GLOBAL)
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("不会执行任何脚本"))
    }

    @Test
    fun fullChainRoutesTemplateEvaluatesLoreFreezesSnapshotAndConfirmsGeneration() = runBlocking {
        // ① 统一导入路由
        val document = (StPresetImportRouter.parse(multiImagePresetJson) as StPresetImportResult.MultiImageTemplate).document

        // ② 世界书与 TavernHelper 只读导入
        val v2 = StWorldbookImporter.parse(v2WorldbookJson, scope = LoreScope.BOOK, bookId = 42L)
        val v3 = StWorldbookImporter.parse(v3WorldbookJson, scope = LoreScope.BOOK, bookId = 42L)
        val helper = StWorldbookImporter.parse(tavernHelperJson, scope = LoreScope.BOOK, bookId = 42L)
        val v2Constant = v2.entries.single { it.title == "常驻画风" }
        val v2Triggered = v2.entries.single { it.title == "雨夜触发" }
        val v3Triggered = v3.entries.single { it.title == "V3触发" }
        val helperRules = helper.entries.single { it.title == "脚本甲 · 静态规则" }
        val allLore = v2.entries + v3.entries + helper.entries
        val constantLoreText = listOf(v2Constant, helperRules).joinToString("\n\n") { it.content }
        val triggeredLoreText = listOf(v2Triggered, v3Triggered).joinToString("\n\n") { it.content }

        // ③ 条件触发过滤 + 只读世界书变量联动 + 单侧占位符兜底
        val directorInput = StDirectorInput(
            body = body, readableEnd = body.length, context = "前情：雨夜街道",
            characters = listOf("她"), userRequest = "画一镜",
            constantLoreText = constantLoreText, triggeredLoreText = triggeredLoreText
        )
        val vars = StPresetDirector.buildVariables(directorInput)
        val entriesResult = StPresetTemplateEngine.renderEntries(document, vars)
        assertEquals(
            listOf(
                StEntryRenderStatus.SENT, StEntryRenderStatus.SENT, StEntryRenderStatus.SENT,
                StEntryRenderStatus.SKIPPED_CONDITION, StEntryRenderStatus.SKIPPED_CONDITION,
                StEntryRenderStatus.SENT, StEntryRenderStatus.SENT
            ),
            entriesResult.entries.map { it.status }
        )
        assertEquals(listOf("月光"), entriesResult.entries[2].matchedTriggerWords)
        assertEquals(listOf("雪夜"), entriesResult.entries[3].skippedTriggerWords)
        assertEquals(listOf("cat"), entriesResult.entries[4].skippedTriggerWords)
        assertEquals(listOf("moonlight"), entriesResult.entries[5].matchedTriggerWords)
        assertFalse(StPresetTriggerMatcher.matchesWord("catch the bus", "cat"))
        assertTrue(StPresetTriggerMatcher.matchesWord("Moonlight on the sill", "moonlight"))
        assertEquals("水彩", entriesResult.variables["画风"])
        assertEquals("暖", entriesResult.variables["色调"])
        assertFalse(entriesResult.variables.containsKey("雪夜标记"))
        assertTrue(entriesResult.warnings.any { it.contains("已跳过 2 条条件未命中") })
        assertTrue(entriesResult.warnings.any { it.contains("雪夜触发") && it.contains("setvar") && it.contains("跳过") })
        assertTrue(entriesResult.warnings.any { it.contains("视觉设定中的写变量指令不会执行") })
        assertTrue(entriesResult.warnings.any { it.contains("兜底") && it.contains("绿灯触发设定") })
        assertFalse(entriesResult.warnings.any { it.contains("蓝灯常驻设定") })

        val messages = entriesResult.messages
        assertEquals(6, messages.size)
        assertEquals(ChatRole.SYSTEM, messages[0].role)
        assertEquals("触发：雨夜街灯，角色回头。\n\nV3触发：窗台灯火。", messages[0].content)
        assertEquals(ChatRole.USER, messages.last().role)
        assertTrue(messages.any { it.content.contains("命中：月光下的银发少女回头。") })
        assertTrue(messages.any { it.content.contains("MOONLIGHT 命中条目") })
        assertFalse(messages.any { it.content.contains("不应发送") || it.content.contains("不应因 catch 误触发") })
        val blueMessage = messages.single { it.content.startsWith("视觉设定：") }
        assertTrue(blueMessage.content.contains("常驻：银发、蓝眼，保持冷色调。画风=水彩"))
        assertTrue(blueMessage.content.contains("柔光 暖调"))
        assertTrue(blueMessage.content.contains("画风=水彩"))
        assertFalse(blueMessage.content.contains("被篡改"))
        assertFalse(blueMessage.content.contains("{@getvar"))

        val rendered = StPresetDirector.buildMessages(document, directorInput)
        assertEquals(messages, rendered.messages)
        val fakeChat = FakeChatClient(stReply)
        val rawReply = fakeChat.chat(rendered.messages, ChatOptions.Default)
        assertEquals(1, fakeChat.calls.size)
        assertEquals(rendered.messages, fakeChat.calls.single())

        // ④ StPresetDirector 产出冻结快照（loreHits / effectivePresetName / promptSources）
        val loreHits = listOf(
            FrozenLoreHit(v2Constant.id, v2Constant.title, constant = true, contentPreview = v2Constant.content),
            FrozenLoreHit(
                v2Triggered.id, v2Triggered.title, constant = false,
                matchedKeys = listOf("回头"), contentPreview = v2Triggered.content
            )
        )
        val outcome = StPresetDirector.parseOutcome(document, rawReply, body, 0, body.length, loreHits)
        assertEquals(document.id, outcome.snapshot.presetId)
        assertEquals("合成ST多图模板", outcome.snapshot.presetName)
        assertEquals(loreHits, outcome.snapshot.loreHits)
        assertEquals(1, outcome.passages.size)
        assertEquals("st-img-0", outcome.proposals.single().passageIds.single())
        assertEquals("推门", outcome.proposals.single().summary)

        val sessionInput = GenerationSessionInput(
            bookId = 42L, chapterIndex = 0, stableAnchor = "anchor-0",
            passages = outcome.passages, bodyHash = "hash-body",
            authorizedChapterIndexes = setOf(0), authorizedEndOffsets = mapOf(0 to body.length),
            characterSnapshot = listOf(CharacterSnapshot("c1", "她", "silver hair", "white dress", 0, 10)),
            lore = LoreSnapshot(bookId = 42L, entries = allLore),
            recipe = ImageRecipe(), schemeId = "scheme-1", configFingerprint = "cfg-1",
            director = DirectorPresetSnapshot(
                id = "builtin-tag", name = "Tag 词组风格",
                qualityPrefix = "masterpiece, best quality", negativePrompt = "lowres"
            ),
            stDirector = outcome.snapshot
        )
        val caps = ImageCapabilities(
            tags = true, perCharacterPrompt = true, maxCharacters = 6,
            modelFamily = ModelFamily.NOVELAI_V4
        )
        val shot = PlannedShot(id = "shot-0", order = 0, passageIds = listOf("st-img-0"), summary = "推门")
        val frozen = StPresetFrozenPrompt.freeze(sessionInput, shot, caps)
        assertEquals("合成ST多图模板", frozen.directorPresetName)
        assertEquals("st:${document.id}", frozen.directorPresetId)
        assertEquals(loreHits, frozen.loreHits)
        assertEquals("masterpiece, best quality, 1girl, standing, doorway, moonlight, indoors", frozen.positive)
        assertEquals(listOf("1.3::silver hair, blue eyes::, white dress, smiling"), frozen.character)
        assertEquals(listOf("extra arms, lowres"), frozen.characterNegativePrompts)
        assertFalse(frozen.negative.contains("extra arms"))
        assertFalse(frozen.draft)
        val sceneSource = frozen.promptSources.single { it.id == "st:scene" }
        assertEquals(PromptSourceKind.DIRECTOR_PRESET, sceneSource.kind)
        assertEquals(PromptSourceField.POSITIVE, sceneSource.field)
        assertTrue(sceneSource.label.contains("合成ST多图模板"))
        val constantSource = frozen.promptSources.single { it.id == "lore:${v2Constant.id}" }
        assertEquals(PromptSourceKind.LORE_CONSTANT, constantSource.kind)
        assertEquals("常驻画风", constantSource.label)
        val triggeredSource = frozen.promptSources.single { it.id == "lore:${v2Triggered.id}" }
        assertEquals(PromptSourceKind.LORE_TRIGGERED, triggeredSource.kind)
        assertTrue(triggeredSource.label.contains("雨夜触发") && triggeredSource.label.contains("回头"))
        assertTrue(frozen.promptSources.any { it.id == "st:character:0" && it.kind == PromptSourceKind.CHARACTER_SNAPSHOT })
        assertTrue(frozen.promptSources.any { it.id == "st:negative" && it.kind == PromptSourceKind.NEGATIVE_PRESET })

        // ⑤ GenerateConfirmCoordinator：芯片勾选、预设切换脏态、重新润色与确认生成闭环
        val stPreset = DirectorPreset(
            id = frozen.directorPresetId, name = "合成多图风格",
            targetModelType = DirectorModelType.TAG, systemPrompt = "st director"
        )
        val naturalPreset = DirectorPreset(
            id = "builtin-natural", name = "自然语言长句风格",
            targetModelType = DirectorModelType.NATURAL_LANGUAGE, systemPrompt = "natural director"
        )
        val target = GenerateConfirmTarget(
            shotId = shot.id, title = "镜头 1",
            positive = frozen.positive, negative = frozen.negative,
            loreHits = frozen.loreHits, presetId = frozen.directorPresetId, presetName = frozen.directorPresetName
        )
        val polisher = RecordingPolisher()
        val saver = RecordingSaver()
        val generated = mutableListOf<List<String>>()
        var finished = 0
        val coordinator = GenerateConfirmCoordinator(
            targets = listOf(target),
            presets = listOf(stPreset, naturalPreset),
            availableLore = allLore,
            context = GenerateConfirmContext(
                schemeId = "scheme-1",
                characterNotes = listOf("主角" to "silver hair"),
                instruction = "cinematic",
                selectionByShot = mapOf(shot.id to outcome.passages.single().text),
                windowByShot = mapOf(shot.id to "晚风")
            ),
            polisher = polisher,
            promptSaver = saver,
            generator = { ids -> generated += ids },
            expectedImages = 1,
            onFinished = { finished++ }
        )

        val initial = coordinator.state.value
        val initialShot = requireNotNull(initial.active)
        assertEquals(stPreset.id, initialShot.presetId)
        assertEquals(stPreset.name, initialShot.presetName)
        assertFalse(initialShot.needsRepolish)
        assertTrue(initial.canConfirm)
        val chips = initialShot.chips.associateBy { it.id }
        assertEquals(8, chips.size)
        assertTrue(chips.getValue(v2Constant.id).selected && chips.getValue(v2Constant.id).hit)
        assertTrue(chips.getValue(v2Triggered.id).selected && chips.getValue(v2Triggered.id).hit)
        assertEquals(listOf("回头"), chips.getValue(v2Triggered.id).matchedKeys)
        assertFalse(chips.getValue(v3Triggered.id).selected || chips.getValue(v3Triggered.id).hit)
        assertFalse(chips.containsKey("st-2"))

        coordinator.toggleChip(v2Triggered.id)
        coordinator.toggleChip(v3Triggered.id)
        val chipDirty = requireNotNull(coordinator.state.value.active)
        assertEquals(setOf(v2Constant.id, v3Triggered.id), chipDirty.selectedChipIds)
        assertTrue(chipDirty.needsRepolish)
        assertFalse(coordinator.state.value.canConfirm)

        coordinator.selectPreset(naturalPreset.id)
        val presetDirty = requireNotNull(coordinator.state.value.active)
        assertEquals(naturalPreset.id, presetDirty.presetId)
        assertEquals(naturalPreset.name, presetDirty.presetName)
        assertTrue(presetDirty.needsRepolish)
        assertFalse(coordinator.state.value.canConfirm)

        assertTrue(coordinator.repolish())
        val request = polisher.requests.single()
        assertEquals(naturalPreset.id, request.preset.id)
        assertEquals(listOf(v2Constant.id), request.constant.map { it.id })
        assertEquals(listOf(v3Triggered.id), request.triggered.map { it.id })
        assertEquals("scheme-1", request.schemeId)
        assertEquals("cinematic", request.instruction)
        assertEquals("晚风", request.window)
        assertEquals(outcome.passages.single().text, request.selection)
        assertEquals(listOf("主角" to "silver hair"), request.characterNotes)

        val polished = requireNotNull(coordinator.state.value.active)
        assertTrue(polished.repolished)
        assertFalse(polished.needsRepolish)
        assertTrue(polished.promptChanged)
        assertTrue(coordinator.state.value.canConfirm)

        assertTrue(coordinator.confirm())
        assertEquals(listOf(Triple(shot.id, polished.positive, polished.negative)), saver.saved)
        assertEquals(listOf(listOf(shot.id)), generated)
        assertEquals(1, finished)
        assertFalse(coordinator.state.value.confirming)
        assertTrue(coordinator.state.value.canConfirm)
    }

    @Test
    fun singleSidePlaceholderFallbackInjectsMissingChannelForBothDirections() {
        val constantOnly = StPresetDocument(
            id = "doc-const", name = "仅蓝灯",
            entries = listOf(
                StPresetEntry("c", "蓝灯", "system", true, "前={{worldInfoBefore}}", 0),
                StPresetEntry("u", "正文", "user", true, "{{正文}}", 1)
            )
        )
        val renderedConst = StPresetTemplateEngine.renderEntries(
            constantOnly,
            StDirectorVariables(body = "正文内容", constantLoreText = "【常驻】蓝灯", triggeredLoreText = "【触发】绿灯")
        )
        assertEquals(3, renderedConst.messages.size)
        assertEquals(ChatRole.SYSTEM, renderedConst.messages[0].role)
        assertEquals("【触发】绿灯", renderedConst.messages[0].content)
        assertEquals("前=【常驻】蓝灯", renderedConst.messages[1].content)
        assertEquals("正文内容", renderedConst.messages[2].content)
        assertTrue(renderedConst.warnings.any { it.contains("兜底") && it.contains("绿灯触发设定") })
        assertFalse(renderedConst.warnings.any { it.contains("蓝灯常驻设定") })

        val triggeredOnly = StPresetDocument(
            id = "doc-trig", name = "仅绿灯",
            entries = listOf(StPresetEntry("t", "绿灯", "user", true, "后={{worldInfoAfter}}", 0))
        )
        val renderedTrig = StPresetTemplateEngine.renderEntries(
            triggeredOnly,
            StDirectorVariables(body = "正文内容", constantLoreText = "【常驻】蓝灯", triggeredLoreText = "【触发】绿灯")
        )
        assertEquals(2, renderedTrig.messages.size)
        assertEquals(ChatRole.SYSTEM, renderedTrig.messages[0].role)
        assertEquals("【常驻】蓝灯", renderedTrig.messages[0].content)
        assertEquals("后=【触发】绿灯", renderedTrig.messages[1].content)
        assertTrue(renderedTrig.warnings.any { it.contains("兜底") && it.contains("蓝灯常驻设定") })
    }

    private class FakeChatClient(private val reply: String) : ChatApiClient {
        val calls = mutableListOf<List<ChatMessage>>()
        override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> =
            emptyFlow()
        override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
            calls += messages
            return reply
        }
        override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
    }

    private class RecordingPolisher : GenerateConfirmPolisher {
        val requests = mutableListOf<GenerateConfirmPolishRequest>()
        override suspend fun polish(request: GenerateConfirmPolishRequest): GenerateConfirmPolishResult {
            requests += request
            return GenerateConfirmPolishResult(
                positive = "polished, ${request.preset.id}, ${request.constant.joinToString(" ") { it.title }}",
                negative = "polished negative"
            )
        }
    }

    private class RecordingSaver : GenerateConfirmPromptSaver {
        val saved = mutableListOf<Triple<String, String, String>>()
        override suspend fun save(shotId: String, positive: String, negative: String) {
            saved += Triple(shotId, positive, negative)
        }
    }
}