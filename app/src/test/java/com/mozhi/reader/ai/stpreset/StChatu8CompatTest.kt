package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.imports.StPresetImportResult
import com.mozhi.reader.ai.imports.StPresetImportRouter
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class StChatu8CompatTest {

    private fun entry(
        id: String, role: String, enabled: Boolean, content: String,
        triggerMode: String = "always", triggerWords: List<String> = emptyList()
    ) = StPresetEntry(id, id, role, enabled, content, 0, triggerMode, triggerWords)

    private fun doc(vararg entries: StPresetEntry, mergeSystemUser: Boolean = false) =
        StPresetDocument(entries = entries.toList(), mergeSystemUser = mergeSystemUser)

    @Test fun nestedIfWithGetvarEvaluatesWithoutCrashing() {
        val trueDoc = doc(
            entry("s", "system", true, "{@setvar::彩蛋开关::开@}"),
            entry("c", "system", true, "{@if {@getvar::彩蛋开关@} == 开@}彩蛋内容{@/if@}")
        )
        assertEquals("彩蛋内容", StPresetTemplateEngine.render(trueDoc, StDirectorVariables()).messages.single().content)

        val falseDoc = doc(
            entry("s", "system", true, "{@setvar::彩蛋开关::关@}"),
            entry("c", "system", true, "{@if {@getvar::彩蛋开关@} == 开@}不应出现{@/if@}留白")
        )
        assertEquals("留白", StPresetTemplateEngine.render(falseDoc, StDirectorVariables()).messages.single().content)

        val undefinedDoc = doc(
            entry("c", "system", true, "前{@if {@getvar::未定义开关@} == 开@}不应出现{@/if@}后")
        )
        val rendered = StPresetTemplateEngine.render(undefinedDoc, StDirectorVariables())
        assertEquals("前后", rendered.messages.single().content)
    }

    @Test fun stripsPresetCommentsLikeChatu8() {
        val raw = """
            //* 整行注释 *//
            //* 续行注释
            system {{// 行内注释 }}内容
            前文 //* 行内块注释 *//
            正文保留


            // 正常注释符不剥离
            末行
        """.trimIndent()
        val stripped = StChatu8Compat.stripPresetComments(raw)
        assertFalse(stripped.contains("整行注释"))
        assertFalse(stripped.contains("续行注释"))
        assertFalse(stripped.contains("行内注释"))
        assertTrue(stripped.contains("system 内容"))
        assertTrue(stripped.contains("前文"))
        assertTrue(stripped.contains("正文保留"))
        assertTrue(stripped.contains("// 正常注释符不剥离"))
        assertFalse(stripped.contains("\n\n\n"))

        val doc = doc(
            entry("c", "system", true, "//* 只有注释 *//\n{{// 也是注释 }}"),
            entry("s", "system", true, "{@setvar::生图数量::6@}"),
            entry("u", "user", true, "数量={{getvar::生图数量}}")
        )
        val result = StPresetTemplateEngine.renderEntries(doc, StDirectorVariables())
        assertEquals(StEntryRenderStatus.SKIPPED_BLANK, result.entries[0].status)
        assertEquals(StEntryRenderStatus.SKIPPED_BLANK, result.entries[1].status)
        assertEquals("数量=6", result.messages.single().content)
        assertEquals("6", result.variables["生图数量"])
    }

    @Test fun supportsSetvarGetvarRandomRollAndGlobalVars() {
        val text = "{{setvar::a::一}} {{setvar::b::二}} {{getvar::a}}/{{getglobalvar::b}} " +
            "{{random::左::中::右}} {{roll 100}} {{roll 2d6}}"
        val doc = doc(entry("c", "user", true, text))
        val result = StPresetTemplateEngine.render(doc, StDirectorVariables(), Random(42))
        val content = result.messages.single().content
        assertTrue(content.startsWith("一/二 "))
        assertTrue(content.contains("左") || content.contains("中") || content.contains("右"))
        assertFalse(content.contains("{@"))
        assertFalse(content.contains("setvar"))
        val rollValues = Regex("\\d+").findAll(content.removePrefix("一/二 ")).map { it.value.toInt() }.toList()
        assertTrue(rollValues.any { it in 1..100 })
        assertTrue(rollValues.any { it in 2..12 })
        assertEquals("一", result.variables["a"])
        assertEquals("二", result.variables["b"])
    }

    @Test fun mergeAdjacentAndMergeSystemUserBehaveLikeChatu8() {
        val base = doc(
            entry("s1", "system", true, "系统A"),
            entry("s2", "system", true, "系统B"),
            entry("u1", "user", true, "用户C"),
            entry("u2", "user", true, "用户D"),
            entry("a1", "assistant", true, "助手E")
        )
        val unmerged = StPresetTemplateEngine.render(base, StDirectorVariables())
        assertEquals(5, unmerged.messages.size)
        assertTrue(unmerged.warnings.any { it.contains("连续两条") })

        val merged = StPresetTemplateEngine.render(base, StDirectorVariables(), mergeAdjacent = true)
        assertEquals(3, merged.messages.size)
        assertEquals("系统A\n系统B", merged.messages[0].content)
        assertEquals("用户C\n用户D", merged.messages[1].content)
        assertFalse(merged.warnings.any { it.contains("连续两条") })

        val userMerged = StPresetTemplateEngine.render(
            base, StDirectorVariables(), mergeAdjacent = true, mergeSystemUser = true
        )
        assertEquals(2, userMerged.messages.size)
        assertEquals("系统A\n系统B\n用户C\n用户D", userMerged.messages[0].content)
        assertEquals("助手E", userMerged.messages[1].content)
    }

    @Test fun legacyHistoryFormatBecomesUserAssistantEntries() {
        val source = """
        {"旧版预设":{"history":[
          {"user":"第一轮用户","assistant":"第一轮助手"},
          {"user":"第二轮用户","assistant":"第二轮助手"}
        ]}}
        """.trimIndent()
        val parsed = StPresetTemplateEngine.parsePreset(source)
        assertEquals(4, parsed.entries.size)
        assertEquals(listOf("user", "assistant", "user", "assistant"), parsed.entries.map { it.role })
        assertEquals("第一轮用户", parsed.entries[0].content)
        assertEquals("第一轮助手", parsed.entries[1].content)
        val result = StPresetTemplateEngine.render(parsed, StDirectorVariables())
        assertEquals(4, result.messages.size)

        val templatedHistory = """
        {"旧版多图":{"history":[
          {"user":"正文：{{正文}}","assistant":"明白，输出<images></images>"}
        ]}}
        """.trimIndent()
        val routed = StPresetImportRouter.parse(templatedHistory)
        assertTrue(routed is StPresetImportResult.MultiImageTemplate)
        assertEquals(2, (routed as StPresetImportResult.MultiImageTemplate).document.entries.size)

        val multiLineComment = "前//* 多行\n注释 *//后"
        assertEquals("前后", StChatu8Compat.stripPresetComments(multiLineComment))
    }

    @Test fun novelAiDoubleBraceTagsAndUnknownDirectivesAreKeptQuietly() {
        val content = "1girl, {{cum}}, {{nipples}}, {{aglaea (flower)}}, artist:misaka_12003-gou, tags: {{tags}}"
        val doc = doc(entry("c", "user", true, content))
        val result = StPresetTemplateEngine.render(doc, StDirectorVariables())
        assertEquals(content, result.messages.single().content)
        assertTrue(result.warnings.isEmpty())

        val unknown = doc(entry("u", "system", true, "前{@custom::abc@}后"))
        val unknownResult = StPresetTemplateEngine.render(unknown, StDirectorVariables())
        assertEquals("前{@custom::abc@}后", unknownResult.messages.single().content)
        assertTrue(unknownResult.warnings.any { it.contains("custom") })
    }

    @Test fun hostPlaceholdersIncludeFloorContextAndUserNames() {
        val doc = doc(entry("c", "system", true, "用户={{user}}/<user> 楼层={{楼层信息}}"))
        val result = StPresetTemplateEngine.render(doc, StDirectorVariables(context = "上一章结尾", userName = "旅人"))
        assertEquals("用户=旅人/旅人 楼层=上一章结尾", result.messages.single().content)
        val defaultName = StPresetTemplateEngine.render(doc, StDirectorVariables())
        assertTrue(defaultName.messages.single().content.contains("用户=读者/读者"))
    }

    @Test fun expandsDollarCharacterAndOutfitMarkersAndStripsUnmatched() {
        val chars = mapOf("沈砚" to "black hair, grey coat", "shen" to "black hair, grey coat")
        val outfits = mapOf("夜行衣" to "dark cloak")
        assertEquals(
            "2girls, black hair, grey coat, dark cloak, night",
            StChatu8Compat.expandDollarPlaceholders(
                "2girls, \$沈砚\$, \$夜行衣\$, \$角色调用\$, night", chars, outfits
            )
        )
        assertEquals(
            "castle, moonlight",
            StChatu8Compat.expandDollarPlaceholders("castle, \$服装调用\$, \$调用\$, moonlight", chars, outfits)
        )
        val weighted = StChatu8Compat.expandDollarPlaceholders(
            "1.3::silver hair, blue eyes::, \$沈砚\$, smiles", chars, outfits
        )
        assertEquals("1.3::silver hair, blue eyes::, black hair, grey coat, smiles", weighted)
    }

    private fun replyWithImages(count: Int, size: String = "832x1216"): String = buildString {
        append("<thinking>先想一下，接下来输出 <images> 标签</thinking>\n<images>\n")
        repeat(count) { index ->
            append("  <image><regex>锚点$index</regex><size>$size</size>")
            append("<prompts><scene_composition>scene $index</scene_composition></prompts></image>\n")
        }
        append("</images>")
    }

    @Test fun imageReplyParserStripsThinkingAndAllowsTwentyImages() {
        val parsed = StImageReplyParser.parse(replyWithImages(20))
        assertEquals(20, parsed.images.size)
        assertEquals("scene 19", parsed.images.last().sceneComposition)

        val unclosedThinking = "<thinking>思考块未闭合\n" + replyWithImages(3, "832x1216, 竖图")
        val parsedUnclosed = StImageReplyParser.parse(unclosedThinking)
        assertEquals(3, parsedUnclosed.images.size)
        assertEquals("832x1216, 竖图", parsedUnclosed.images[0].size)

        val thirtyThree = StImageReplyParser.parse(replyWithImages(33))
        assertEquals(StImageReplyParser.MAX_IMAGES, thirtyThree.images.size)
        assertTrue(thirtyThree.warnings.isNotEmpty())
    }

    private fun freezeInput(snapshot: StDirectorSnapshot, recipeSize: String = ""): GenerationSessionInput {
        val body = "雨停了。他穿灰衣站在河边，手提灯笼。"
        val passage = SelectedPassage("st-img-0", 0, 0, body.length, body, "anchor")
        return GenerationSessionInput(
            bookId = 1L, chapterIndex = 0, stableAnchor = "anchor",
            passages = listOf(passage), bodyHash = "hash",
            authorizedChapterIndexes = setOf(0), authorizedEndOffsets = mapOf(0 to body.length),
            characterSnapshot = emptyList(), lore = LoreSnapshot.EMPTY,
            recipe = ImageRecipe(size = recipeSize), schemeId = "scheme", configFingerprint = "cfg",
            director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset()),
            stDirector = snapshot
        )
    }

    private fun snapshotWith(image: StDirectorImage) = StDirectorSnapshot(
        presetId = "st-multi-test", presetName = "测试预设", images = listOf(image)
    )

    private fun shot() = PlannedShot(id = "shot-0", order = 0, passageIds = listOf("st-img-0"), summary = "镜")

    @Test fun freezeAcceptsSingleColonArtistTagAndLooseLooseSizeTag() {
        val image = StDirectorImage(
            order = 0, regex = "锚点", size = "<size>832x1216, 竖图</size>",
            sceneComposition = "2girls, artist:misaka_12003-gou, 1.2::castle, moon::, night",
            characters = listOf(
                StDirectorCharacter(1, "1.2::silver hair, blue eyes::, white dress", centers = "画面中央", uc = "第 1 个角色: 路人屏蔽, extra arms"),
                StDirectorCharacter(2, "1.1::black hair::, red coat", uc = "多角色屏蔽")
            )
        )
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 6)
        val frozen = StPresetFrozenPrompt.freeze(freezeInput(snapshotWith(image)), shot(), caps)
        assertEquals("832x1216", frozen.recipe.size)
        assertTrue(frozen.positive.contains("artist:misaka_12003-gou"))
        assertEquals(2, frozen.character.size)
        assertEquals(listOf("extra arms", ""), frozen.characterNegativePrompts)
        assertFalse(frozen.negative.contains("extra arms"))
        assertFalse(frozen.negative.contains("路人屏蔽"))
        assertFalse(frozen.negative.contains("多角色屏蔽"))
        assertEquals(frozen.character, frozen.recipe.frozenCharacterPrompts)
    }

    @Test fun freezeAllowsV5ChineseNaturalLanguageWithinWiderBudget() {
        val chinese = "夜色下的江面泛着微光，少女穿白色长裙站在石桥上，风吹起发梢，远处灯火温柔。".repeat(45)
        assertTrue(chinese.length in 1_400..2_000)
        val image = StDirectorImage(
            order = 0, regex = "锚点", size = "<size>832x1216, 竖图</size>",
            sceneComposition = chinese, characters = emptyList()
        )
        val caps = ImageCapabilities(
            tags = true, perCharacterPrompt = true, multilingual = true, maxCharacters = 22,
            maxPromptChars = 4_000, maxNegativePromptChars = 4_000, maxCharacterPromptChars = 4_000
        )
        val frozen = StPresetFrozenPrompt.freeze(freezeInput(snapshotWith(image)), shot(), caps)
        assertTrue(frozen.positive.endsWith(chinese))
        assertEquals("832x1216", frozen.recipe.size)
        assertTrue(frozen.character.isEmpty())
        assertEquals(emptyList<String>(), frozen.recipe.frozenCharacterPrompts)
    }

    @Test fun freezeFlattensCharactersWhenRelayDisablesPerCharacterPrompt() {
        val image = StDirectorImage(
            order = 0, regex = "锚点", size = "832x1216",
            sceneComposition = "2girls, castle, night",
            characters = listOf(StDirectorCharacter(1, "1.2::silver hair, blue eyes::, white dress", uc = "bad hands"))
        )
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = false, maxCharacters = Int.MAX_VALUE)
        val frozen = StPresetFrozenPrompt.freeze(freezeInput(snapshotWith(image)), shot(), caps)
        assertTrue(frozen.character.isEmpty())
        assertTrue(frozen.positive.contains("1.2::silver hair, blue eyes::, white dress"))
        assertEquals(emptyList<String>(), frozen.recipe.frozenCharacterPrompts)
    }

    private fun renderRealPreset(file: File): Pair<StPresetDocument, StEntriesRenderResult> {
        val source = file.readText(Charsets.UTF_8)
        val parsed = StPresetImportRouter.parse(source)
        assertTrue("应识别为 ST 多图模板预设", parsed is StPresetImportResult.MultiImageTemplate)
        val document = (parsed as StPresetImportResult.MultiImageTemplate).document
        val result = StPresetTemplateEngine.renderEntries(
            document, StDirectorVariables(), Random(0), mergeAdjacent = true
        )
        return document to result
    }

    @Test fun realPresetDaChengCompactSmoke() {
        val file = File("C:/Users/ze233/Downloads/st_chatu8_test_context_大乘初期—正文文生图.json")
        assumeTrue(file.isFile)
        val (document, result) = renderRealPreset(file)
        assertEquals(65, document.entries.size)
        val entry0 = result.entries[0]
        assertEquals(StEntryRenderStatus.SKIPPED_BLANK, entry0.status)
        assertTrue(result.variables["生图数量"].orEmpty().startsWith("按正文长度估算"))
        assertEquals("Tag_think", result.variables["think_tag"])
        // 条目 0 仅含 setvar（渲染后为空被跳过），系统条目 12/13 合并后共 15 条消息。
        assertEquals(15, result.messages.size)
        assertTrue(result.messages.none { it.content.contains("//*") || it.content.contains("{{//") })
        assertTrue(result.messages.none { it.content.contains("{@if") || it.content.contains("{@getvar") })
        assertTrue(result.warnings.none { it.contains("未闭合") || it.contains("未知指令") })
        assertTrue(result.messages.sumOf { it.content.length } in 80_000..200_000)
    }

    @Test fun realPresetNaiV45Smoke() {
        val file = File("C:/Users/ze233/Downloads/st_chatu8_test_context_NAI V4.5 大乘适配版（动态张数·轻量锚点·彩蛋完整移植）.json")
        assumeTrue(file.isFile)
        val (document, result) = renderRealPreset(file)
        assertEquals(46, document.entries.size)
        assertEquals("自动", result.variables["生图数量"])
        assertEquals("关", result.variables["彩蛋开关"])
        assertEquals(9, result.messages.size)
        assertTrue(result.messages.none { it.content.contains("//*") || it.content.contains("{{//") })
        assertTrue(result.messages.none { it.content.contains("{@if") || it.content.contains("{@getvar") })
        assertTrue(result.warnings.none { it.contains("未闭合") || it.contains("未知指令") })
    }
}