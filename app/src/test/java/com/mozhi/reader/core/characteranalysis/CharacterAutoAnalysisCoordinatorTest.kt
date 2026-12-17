package com.mozhi.reader.core.characteranalysis

import com.mozhi.reader.ai.characteranalysis.AnalysisChapter
import com.mozhi.reader.ai.characteranalysis.CharacterAnalysisResult
import com.mozhi.reader.ai.characteranalysis.CharacterAnalyzer
import com.mozhi.reader.ai.characteranalysis.CharacterProfile
import com.mozhi.reader.ai.characteranalysis.CharacterRoleAssignment
import com.mozhi.reader.ai.characteranalysis.RawCharacterSuggestion
import com.mozhi.reader.ai.characteranalysis.parseCharacterRoles
import com.mozhi.reader.ai.characteranalysis.parseCharacterSuggestions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CharacterAutoAnalysisCoordinatorTest {
    @get:Rule val temporary = TemporaryFolder()

    private class FakeGateway : CharacterProfileGateway {
        val profiles = mutableListOf<CharacterProfile>()
        val chapters = mutableMapOf<Int, AnalysisChapter>()
        val accepted = mutableListOf<CharacterSuggestion>()
        override suspend fun profiles(bookId: Long): List<CharacterProfile> = profiles.toList()
        override suspend fun chapter(bookId: Long, chapterIndex: Int): AnalysisChapter? = chapters[chapterIndex]
        override suspend fun accept(bookId: Long, suggestion: CharacterSuggestion) { accepted += suggestion }
    }

    @Test fun analysisStartsFromFirstChapterAndResumesBacklogAfterReview() = runBlocking {
        val store = CharacterAnalysisStore(File(temporary.root, "analysis.json"))
        val gateway = FakeGateway().apply { (0..3).forEach { chapters[it] = AnalysisChapter(it, "第${it + 1}章", "正文$it") } }
        var batches = 0
        var ids = 0
        val analyzer = CharacterAnalyzer { _, _ ->
            batches++
            CharacterAnalysisResult(suggestions = listOf(RawCharacterSuggestion(null, "沈棠", SuggestionFields.APPEARANCE, "", "黑发")),
                roles = listOf(CharacterRoleAssignment("沈棠", CharacterRole.PROTAGONIST)))
        }
        val coordinator = CharacterAutoAnalysisCoordinator(store, analyzer, gateway,
            clock = { 100 }, idFactory = { "s-${ids++}" })

        val notYetComplete = coordinator.onProgress(1, completedChapters = 0, networkAllowed = true)
        assertTrue(notYetComplete.ranChapters.isEmpty())
        assertEquals(0, batches)

        // 读完第 1 章即分析第 1 章（索引 0），不再等累计 5 章。
        val first = coordinator.onProgress(1, completedChapters = 1, networkAllowed = true)
        assertEquals(listOf(0), first.ranChapters)
        assertTrue(first.paused)
        assertEquals(1, batches)
        assertEquals(1, first.pendingCount)

        val paused = coordinator.onProgress(1, completedChapters = 4, networkAllowed = true)
        assertTrue(paused.paused)
        assertEquals(1, batches)
        val pausedDoc = store.load()
        assertEquals(listOf(1, 2, 3), pausedDoc.stateFor(1).backlogChapters)
        assertTrue(pausedDoc.stateFor(1).paused)

        val firstSuggestion = pausedDoc.pendingFor(1).single()
        val afterReject = coordinator.review(1, firstSuggestion.id, accept = false, networkAllowed = true)
        assertEquals(listOf(1), afterReject.ranChapters)
        assertTrue(afterReject.paused)
        assertEquals(2, batches)
        assertTrue(gateway.accepted.isEmpty())

        val secondSuggestion = store.load().pendingFor(1).single()
        val afterAccept = coordinator.review(1, secondSuggestion.id, accept = true, networkAllowed = true)
        assertEquals(listOf(2), afterAccept.ranChapters)
        assertEquals(listOf(secondSuggestion), gateway.accepted)

        val thirdSuggestion = store.load().pendingFor(1).single()
        val afterThird = coordinator.review(1, thirdSuggestion.id, accept = false, networkAllowed = true)
        assertEquals(listOf(3), afterThird.ranChapters)

        val lastSuggestion = store.load().pendingFor(1).single()
        val done = coordinator.review(1, lastSuggestion.id, accept = true, networkAllowed = true)
        assertTrue(done.ranChapters.isEmpty())
        assertFalse(done.paused)
        val finalDoc = store.load()
        assertEquals(3, finalDoc.stateFor(1).analyzedThroughChapter)
        assertTrue(finalDoc.stateFor(1).backlogChapters.isEmpty())
        assertFalse(finalDoc.stateFor(1).paused)
        assertTrue(finalDoc.pendingFor(1).isEmpty())
        assertEquals(listOf(secondSuggestion, lastSuggestion), gateway.accepted)
    }

    @Test fun networkTypeNoLongerBlocksAndBookOverrideStillControlsAutomaticRuns() = runBlocking {
        val store = CharacterAnalysisStore(File(temporary.root, "analysis.json"))
        val gateway = FakeGateway().apply { (0..14).forEach { chapters[it] = AnalysisChapter(it, "第${it + 1}章", "正文$it") } }
        var runs = 0
        val coordinator = CharacterAutoAnalysisCoordinator(store, CharacterAnalyzer { _, _ ->
            runs++
            CharacterAnalysisResult(suggestions = listOf(RawCharacterSuggestion(null, "新角色", SuggestionFields.DESCRIPTION, "", "描述")))
        }, gateway, clock = { 10 }, idFactory = { "id-$runs-${System.nanoTime()}" })

        // 即使旧设置里写着“仅 Wi-Fi / 不允许移动网络”，也不再因网络类型推迟；首次分析从第 1 章开始。
        coordinator.updateSettings(global = AutoAnalysisSettings(enabled = true, allowMobileNetwork = false))
        val ran = coordinator.onProgress(2, completedChapters = 10, networkAllowed = false)
        assertFalse(ran.deferredByNetwork)
        assertEquals(listOf(0), ran.ranChapters)
        assertEquals(1, runs)

        coordinator.updateSettings(bookId = 2, override = BookAutoAnalysisOverride(enabled = false))
        val disabled = coordinator.onProgress(2, completedChapters = 15, networkAllowed = true)
        assertTrue(disabled.disabled)
        assertEquals(1, runs)
        assertEquals(AutoAnalysisSettings(enabled = false, allowMobileNetwork = false), store.load().settingsFor(2))
        assertEquals(AutoAnalysisSettings(enabled = true, allowMobileNetwork = false), store.load().settingsFor(3))
    }

    @Test fun nonJsonProxyReplyProducesFriendlyErrorWithoutSerializationStack() {
        val raw = "✅ 请求已进入后台并发处理（并发路数：1），请稍后重新发送本条消息获取结果。"
        val error = runCatching { parseCharacterSuggestions(emptyList(), raw) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        val message = error!!.message.orEmpty()
        assertTrue(message.contains("非 JSON 状态消息"))
        assertTrue(message.contains("同步直出结果的模型通道"))
        assertTrue(message.contains("原始返回摘要：✅ 请求已进入后台并发处理"))
        assertFalse(message.contains("Unexpected JSON"))
        assertFalse(message.contains("JSON input"))
        assertFalse(message.contains("Serializer"))
    }

    @Test fun htmlAndTruncatedAnalysisRepliesProduceFriendlyErrors() {
        val html = "<!DOCTYPE html><html><body>Invalid token</body></html>"
        val htmlError = runCatching { parseCharacterSuggestions(emptyList(), html) }.exceptionOrNull()
        assertTrue(htmlError is IllegalArgumentException)
        assertTrue(htmlError!!.message.orEmpty().contains("HTML 错误页"))
        assertFalse(htmlError.message.orEmpty().contains("Unexpected JSON"))
        val truncated = runCatching { parseCharacterSuggestions(emptyList(), "{\"suggestions\":[") }
            .exceptionOrNull()
        assertTrue(truncated is IllegalArgumentException)
        assertTrue(truncated!!.message.orEmpty().contains("不完整或格式异常"))
    }

    @Test fun analyzerParsingDropsUnknownLockedAndUnchangedSuggestions() {
        val existing = listOf(CharacterProfile("shen", "沈棠", "旧描述", "黑发", appearanceLocked = true))
        val parsed = parseCharacterSuggestions(existing, """
            {"suggestions":[
              {"key":"shen","name":"沈棠","field":"appearance","value":"短发"},
              {"key":"shen","name":"沈棠","field":"description","value":"新描述"},
              {"key":"","name":"沈棠","field":"description","value":"旧描述"},
              {"key":"","name":"新人物","field":"unknown","value":"忽略"},
              {"key":"","name":"新人物","field":"appearance","value":"蓝衣"},
              {"key":"","name":"","field":"description","value":"无名"}
            ]}
        """.trimIndent())
        assertEquals(2, parsed.size)
        assertEquals(SuggestionFields.DESCRIPTION, parsed[0].field)
        assertEquals("shen", parsed[0].characterKey)
        assertEquals("新描述", parsed[0].newValue)
        assertEquals("新人物", parsed[1].name)
        assertNull(parsed[1].characterKey)
        assertEquals("蓝衣", parsed[1].newValue)
    }

    @Test fun analyzerParsesAutomaticRolesAndClassifyRolesPersistsWithoutSuggestions() = runBlocking {
        val existing = listOf(CharacterProfile("shen", "沈棠", "旧描述", "黑发", appearanceLocked = true))
        val parsed = parseCharacterRoles(existing, """
            {"suggestions":[],
             "roles":[
               {"key":"shen","name":"别名","role":"protagonist"},
               {"key":"","name":"陆沉","role":"配角"},
               {"key":"","name":"无名","role":"unknown"},
               {"key":"shen","name":"沈棠","role":"supporting"}
             ]}
        """.trimIndent())
        assertEquals(2, parsed.size)
        assertEquals("沈棠", parsed[0].name)
        assertEquals(CharacterRole.PROTAGONIST, parsed[0].role)
        assertEquals("陆沉", parsed[1].name)
        assertEquals(CharacterRole.SUPPORTING, parsed[1].role)

        val store = CharacterAnalysisStore(File(temporary.root, "roles.json"))
        val gateway = FakeGateway().apply {
            chapters[0] = AnalysisChapter(0, "第一章", "正文")
            profiles += existing
        }
        val coordinator = CharacterAutoAnalysisCoordinator(store, CharacterAnalyzer { _, _ ->
            CharacterAnalysisResult(roles = listOf(
                CharacterRoleAssignment("沈棠", CharacterRole.PROTAGONIST, "shen"),
                CharacterRoleAssignment("陆沉", CharacterRole.SUPPORTING)
            ))
        }, gateway)
        assertTrue(coordinator.classifyRoles(1, 0))
        val roles = store.load().rolesFor(1)
        assertEquals(CharacterRole.PROTAGONIST, roles["沈棠"])
        assertEquals(CharacterRole.SUPPORTING, roles["陆沉"])
        assertTrue(store.load().suggestions.isEmpty())
    }

    @Test fun analysisBatchStoresAutoRolesAlongsideSuggestions() = runBlocking {
        val store = CharacterAnalysisStore(File(temporary.root, "auto-roles.json"))
        val gateway = FakeGateway().apply { chapters[0] = AnalysisChapter(0, "第一章", "正文") }
        val coordinator = CharacterAutoAnalysisCoordinator(store, CharacterAnalyzer { _, _ ->
            CharacterAnalysisResult(
                suggestions = listOf(RawCharacterSuggestion(null, "沈棠", SuggestionFields.DESCRIPTION, "", "描述")),
                roles = listOf(CharacterRoleAssignment("沈棠", CharacterRole.PROTAGONIST))
            )
        }, gateway)
        coordinator.onProgress(1, completedChapters = 1, networkAllowed = true)
        assertEquals(CharacterRole.PROTAGONIST, store.load().rolesFor(1)["沈棠"])
        assertEquals(1, store.load().pendingFor(1).size)
    }
}
