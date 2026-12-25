package com.mozhi.reader

import com.mozhi.reader.ai.characteranalysis.AnalysisChapter
import com.mozhi.reader.ai.characteranalysis.CharacterAnalysisResult
import com.mozhi.reader.ai.characteranalysis.CharacterAnalyzer
import com.mozhi.reader.ai.characteranalysis.CharacterProfile
import com.mozhi.reader.ai.characteranalysis.CharacterRoleAssignment
import com.mozhi.reader.ai.characteranalysis.RawCharacterSuggestion
import com.mozhi.reader.ai.characteranalysis.parseCharacterAnalysis
import com.mozhi.reader.ai.stpreset.StChatu8Compat
import com.mozhi.reader.ai.stpreset.StImageReplyParser
import com.mozhi.reader.ai.stpreset.StPresetTemplateEngine
import com.mozhi.reader.ai.stpreset.StShotAnchorMapper
import com.mozhi.reader.core.characteranalysis.CharacterAnalysisStore
import com.mozhi.reader.core.characteranalysis.CharacterAutoAnalysisCoordinator
import com.mozhi.reader.core.characteranalysis.CharacterProfileGateway
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.epub.EpubTextExtractor
import com.mozhi.reader.feature.importer.EpubNavigationNode
import com.mozhi.reader.feature.importer.EpubReadingOrderItem
import com.mozhi.reader.feature.importer.TextEncodingDetector
import com.mozhi.reader.feature.importer.TxtChapterSplitter
import com.mozhi.reader.feature.importer.buildEpubImportStructure
import java.io.File
import java.nio.charset.Charset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V141PresetsAndImporterBugfixTest {
    @get:Rule val temporary = TemporaryFolder()

    // ---------- 1. ST 导演预设解析与变量展开 ----------

    @Test
    fun `inline closed preset comment keeps following prompt text`() {
        val raw = "//* 作者备注 *// 必须保留的导演指令\n//* 独占一行 *//\n第二行正文"
        val stripped = StChatu8Compat.stripPresetComments(raw)
        assertFalse(stripped.contains("作者备注"))
        assertFalse(stripped.contains("独占一行"))
        assertEquals("必须保留的导演指令\n第二行正文", stripped)
    }

    @Test
    fun `tag think mentioning xml tags does not hijack real shot fields`() {
        val reply = """
            <think>草稿思考：<ledger>错误账本</ledger></think>
            <images>
              <image>
                <Tag_think>我一度想用 <regex>错误锚点</regex> 和 <size>100x100</size>，后来改了。</Tag_think>
                <regex>真正的正文锚点</regex>
                <title_styled>雨夜重逢</title_styled>
                <size>832x1216</size>
                <prompts><scene_composition>rainy street, neon reflection</scene_composition></prompts>
              </image>
            </images>
            <ledger>真正的跨章账本</ledger>
        """.trimIndent()

        val parsed = StImageReplyParser.parse(reply)
        val shot = parsed.images.single()
        assertEquals("真正的正文锚点", shot.regex)
        assertEquals("832x1216", shot.size)
        assertEquals("雨夜重逢", shot.titleStyled)
        assertEquals("真正的跨章账本", parsed.ledger)
        assertEquals("真正的跨章账本", StImageReplyParser.extractLedger(reply))
    }

    @Test
    fun `preset parser strips utf8 bom and honors native disable flag`() {
        val bomJson = "\uFEFF" + """
            {
              "社区预设": {
                "entries": [
                  {"id":"keep","role":"system","content":"保留条目"},
                  {"id":"off1","role":"user","disable":true,"content":"ST原生停用"},
                  {"id":"off2","role":"assistant","disabled":true,"content":"disabled别名停用"},
                  {"id":"explicit","role":"system","enabled":true,"disable":true,"content":"enabled优先"}
                ]
              }
            }
        """.trimIndent()

        val doc = StPresetTemplateEngine.parsePreset(bomJson)
        assertEquals("社区预设", doc.name)
        assertTrue(doc.entries[0].enabled)
        assertFalse(doc.entries[1].enabled)
        assertFalse(doc.entries[2].enabled)
        assertTrue(doc.entries[3].enabled)
    }

    @Test
    fun `truncateSummary never splits utf16 surrogate pair`() {
        val text = "1234\uD83D\uDE006789"
        val truncated = StShotAnchorMapper.truncateSummary(text, 6)
        assertTrue(truncated.endsWith("…"))
        val body = truncated.removeSuffix("…")
        assertTrue("不应留下孤立高代理字符", body.none { it.isHighSurrogate() } ||
            body.indices.all { i -> !body[i].isHighSurrogate() || (i + 1 < body.length && body[i + 1].isLowSurrogate()) })
        assertEquals("1234…", truncated)
    }

    // ---------- 2. 角色档案分析与合并持久化 ----------

    @Test
    fun `character analysis strips thinking fence prose nulls and case variance`() {
        val raw = """
            <thinking>分析过程 {"suggestions":[{"name":"误导"}]}</thinking>
            好的，这是提取结果：
            ```JSON
            {
              "suggestions": [
                {"key": null, "name": "林晚", "field": "Appearance", "value": "银白长发", "appearanceTags": null},
                {"key": "", "name": "陆沉", "field": "DESCRIPTION", "value": "冷面剑客", "appearanceTags": ""}
              ],
              "roles": [
                {"key": null, "name": "林晚", "role": "protagonist"}
              ]
            }
            ```
            希望对你有帮助。
        """.trimIndent()

        val result = parseCharacterAnalysis(emptyList(), raw)
        assertEquals(2, result.suggestions.size)
        assertEquals(SuggestionFields.APPEARANCE, result.suggestions[0].field)
        assertEquals("银白长发", result.suggestions[0].newValue)
        assertEquals("", result.suggestions[0].appearanceTags)
        assertEquals(SuggestionFields.DESCRIPTION, result.suggestions[1].field)
        assertEquals(1, result.roles.size)
        assertEquals(CharacterRole.PROTAGONIST, result.roles.single().role)
    }

    @Test
    fun `character analysis refuses to merge ambiguous duplicate names or unknown keys`() {
        val existing = listOf(
            CharacterProfile("k1", "林婉", "甲描述", "黑发", appearanceLocked = false),
            CharacterProfile("k2", "林婉", "乙描述", "红发", appearanceLocked = true),
            CharacterProfile("k3", "苏清", "旧描述", "白裙", appearanceLocked = false)
        )
        val raw = """
            {
              "suggestions": [
                {"key": "", "name": "林婉", "field": "appearance", "value": "金发"},
                {"key": "new-key-99", "name": "苏清", "field": "appearance", "value": "青衣"}
              ],
              "roles": [
                {"key": "k1", "name": "林婉", "role": "protagonist"},
                {"key": "k2", "name": "林婉", "role": "supporting"}
              ]
            }
        """.trimIndent()

        val result = parseCharacterAnalysis(existing, raw)
        assertEquals(null, result.suggestions[0].characterKey)
        assertEquals(null, result.suggestions[1].characterKey)
        assertEquals(2, result.roles.size)
        assertEquals("k1", result.roles[0].characterKey)
        assertEquals("k2", result.roles[1].characterKey)
    }

    @Test
    fun `coordinator rechecks locked profiles after llm call and avoids same name role hijack`() = runBlocking {
        val store = CharacterAnalysisStore(File(temporary.root, "race.json"))
        val accepted = mutableListOf<CharacterSuggestion>()
        var lockedNow = false
        val gateway = object : CharacterProfileGateway {
            override suspend fun profiles(bookId: Long): List<CharacterProfile> = listOf(
                CharacterProfile("hero", "林婉", "主角描述", "手工锁定的银发", appearanceLocked = lockedNow),
                CharacterProfile("side", "林婉", "配角描述", "普通黑发", appearanceLocked = false)
            )
            override suspend fun chapter(bookId: Long, chapterIndex: Int): AnalysisChapter =
                AnalysisChapter(chapterIndex, "第一章", "正文")
            override suspend fun accept(bookId: Long, suggestion: CharacterSuggestion) {
                accepted += suggestion
            }
        }
        val coordinator = CharacterAutoAnalysisCoordinator(
            store = store,
            analyzer = CharacterAnalyzer { _, _ ->
                // 模拟慢请求期间用户手工锁定了主角外貌。
                lockedNow = true
                CharacterAnalysisResult(
                    suggestions = listOf(
                        RawCharacterSuggestion("hero", "林婉", SuggestionFields.APPEARANCE, "手工锁定的银发", "AI想改掉")
                    ),
                    roles = listOf(
                        CharacterRoleAssignment("林婉", CharacterRole.SUPPORTING, "side")
                    )
                )
            },
            gateway = gateway,
            clock = { 100L },
            idFactory = { "sug-1" }
        )

        val outcome = coordinator.onProgress(1L, completedChapters = 1, networkAllowed = true)
        assertEquals(listOf(0), outcome.ranChapters)
        assertTrue("请求期间新锁定的外貌绝不能被覆盖", accepted.isEmpty())
        assertTrue("请求期间新锁定的外貌不应再入待审", store.load().pendingFor(1L).isEmpty())
    }

    @Test
    fun `coordinator does not auto apply protagonist appearance when same name supporting exists`() = runBlocking {
        val store = CharacterAnalysisStore(File(temporary.root, "same-name-role.json"))
        val accepted = mutableListOf<CharacterSuggestion>()
        val gateway = object : CharacterProfileGateway {
            override suspend fun profiles(bookId: Long): List<CharacterProfile> = listOf(
                CharacterProfile("hero", "阿宁", "主角", "黑发", appearanceLocked = false),
                CharacterProfile("side", "阿宁", "配角", "短发", appearanceLocked = false)
            )
            override suspend fun chapter(bookId: Long, chapterIndex: Int): AnalysisChapter =
                AnalysisChapter(chapterIndex, "第一章", "正文")
            override suspend fun accept(bookId: Long, suggestion: CharacterSuggestion) {
                accepted += suggestion
            }
        }
        val coordinator = CharacterAutoAnalysisCoordinator(
            store = store,
            analyzer = CharacterAnalyzer { _, _ ->
                CharacterAnalysisResult(
                    suggestions = listOf(
                        RawCharacterSuggestion("hero", "阿宁", SuggestionFields.APPEARANCE, "黑发", "白发", "white hair")
                    ),
                    roles = listOf(
                        CharacterRoleAssignment("阿宁", CharacterRole.SUPPORTING, "side")
                    )
                )
            },
            gateway = gateway,
            clock = { 100L },
            idFactory = { "sug-hero" }
        )

        coordinator.onProgress(1L, completedChapters = 1, networkAllowed = true)
        assertTrue("不能因同名配角而静默改写主角外貌", accepted.isEmpty())
        assertEquals(1, store.load().pendingFor(1L).size)
    }

    @Test
    fun `analysis store restores backup file when primary json is corrupted`() = runBlocking {
        val file = File(temporary.root, "analysis.json")
        val store = CharacterAnalysisStore(file)
        store.update { it.copy(characterRoles = mapOf(1L to mapOf("林晚" to "protagonist"))) }
        store.update { it.copy(characterRoles = mapOf(1L to mapOf("林晚" to "protagonist", "陆沉" to "supporting"))) }
        file.writeText("{corrupted-json")

        val restored = store.load()
        assertEquals(CharacterRole.PROTAGONIST, restored.rolesFor(1L)["林晚"])
        assertTrue(temporary.root.list()!!.any { it.startsWith("analysis.json.corrupt-") })
    }

    // ---------- 3. 电子书导入、章节切分与存储安全 ----------

    @Test
    fun `epub extractor rejects encoded path traversal and removes spaced display none`() {
        val extractor = EpubTextExtractor()
        val html = """
            <body>
              <p style="display: none;">隐藏说明</p>
              <div style="COLOR:red; DISPLAY: NONE !important"><p style="display:none">嵌套隐藏</p></div>
              <p>图前</p>
              <img src="%2e%2e/%2e%2e/%2e%2e/secret.png"/>
              <img src="../../../etc/passwd"/>
              <img src="../images/ok%201.png"/>
              <p>图后</p>
            </body>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val extracted = extractor.extractWithImages(html, baseUri = "OPS/text/ch1.xhtml")
        assertFalse(extracted.text.contains("隐藏说明"))
        assertFalse(extracted.text.contains("嵌套隐藏"))
        assertEquals(1, extracted.images.size)
        assertEquals("OPS/images/ok 1.png", extracted.images.single().href)
        val expectedOffset = extracted.text.indexOf(EpubTextExtractor.IMAGE_PLACEHOLDER,
            extracted.text.indexOf(EpubTextExtractor.IMAGE_PLACEHOLDER,
                extracted.text.indexOf(EpubTextExtractor.IMAGE_PLACEHOLDER) + 1) + 1)
        assertEquals(expectedOffset, extracted.images.single().charOffset)
    }

    @Test
    fun `epub toc mapper matches url encoded query and relative parent hrefs`() {
        val structure = buildEpubImportStructure(
            readingOrder = listOf(
                EpubReadingOrderItem(null, "Text/ch 1.xhtml"),
                EpubReadingOrderItem(null, "Text/a+b.xhtml")
            ),
            tableOfContents = listOf(
                EpubNavigationNode("第一章 启程", "../Text/ch%201.xhtml?src=nav#start"),
                EpubNavigationNode("第二章 归途", "./Text/a+b.xhtml#top")
            )
        )

        assertEquals(listOf("第一章 启程", "第二章 归途"), structure.chapters.map { it.title })
        assertEquals(listOf(0, 1), structure.tocEntries.map { it.chapterIndex })
    }

    @Test
    fun `txt encoding detector handles bom and mixed gb18030 text`() {
        val detector = TextEncodingDetector()
        val sample = "第一章 烟雨\nChapter 1: Hello!\n烟雨入梦，灯火可亲。"
        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        val utf16Be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charsets.UTF_16BE)
        val gbBytes = sample.toByteArray(Charset.forName("GB18030"))

        assertEquals(sample, detector.decode(utf16Le).text)
        assertEquals(sample, detector.decode(utf16Be).text)
        assertEquals(sample, detector.decode(gbBytes).text)
    }

    @Test
    fun `txt custom multiline regex does not swallow first body line into title`() {
        val text = "第1章\n他睁开了眼。\n第2章\n风起了。"
        val result = TxtChapterSplitter().splitWithCustomRegex(text, """^第\d+章\s""")
        requireNotNull(result)
        assertEquals(2, result.chapters.size)
        assertEquals("第1章", result.chapters[0].title)
        assertEquals("他睁开了眼。", result.chapters[0].content)
        assertEquals("第2章", result.chapters[1].title)
        assertEquals("风起了。", result.chapters[1].content)
    }
}
