package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ToolSpec
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.PromptBreakdownSupport
import com.mozhi.reader.ai.media.PromptTranslationService
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.feature.illustrationv2.center.partitionCharacterGroups
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V1395ReviewFixesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun promptBreakdownStripsWeightedArtistBlocksBracketsYearUnderscoreAndExternalPrefixes() {
        val raw = "masterpiece, best quality, ::ginhaha, atdan, hoprosuke::, -5::lowres artist::, [ke-ta], year_2024, year 2025, 1girl, rainy balcony, warm lantern"
        val breakdown = PromptBreakdownSupport.parse(
            rawPrompt = raw,
            recipeJson = ImageRecipe(style = StyleSpec(tags = "", natural = "", fixedPositive = "")).encode(),
            extraStylePrefixes = listOf("::ginhaha, atdan, hoprosuke::, -5::lowres artist::, [ke-ta]")
        )
        assertEquals(
            "masterpiece, best quality, ::ginhaha, atdan, hoprosuke::, -5::lowres artist::, [ke-ta], year_2024, year 2025",
            breakdown.stylePrefix
        )
        assertEquals("1girl, rainy balcony, warm lantern", breakdown.scenePrompt)
    }

    @Test fun promptTranslationStripsThinkRoutesNsfwDirectlyAndNeverCachesSoftRefusal() = runBlocking {
        val cacheFile = File(tmp.root, "trans-v1395.json")
        cacheFile.writeText("""{"old":"抱歉，我无法翻译此类敏感内容。"}""", Charsets.UTF_8)
        val safeCalls = AtomicInteger(0)
        val uncCalls = AtomicInteger(0)
        val safeProvider = AiProviderEntity(1L, "主力", "https://safe.test/v1", "k1", AiProviderType.CHAT, createdAt = 1L)
        val uncProvider = AiProviderEntity(2L, "无审查", "https://unc.test/v1", "k2", AiProviderType.CHAT, createdAt = 2L)
        val uncModel = AiModelEntity(20L, 2L, "unc-trans", AiModelType.CHAT, createdAt = 2L)
        val dao = mockk<AiProviderDao>(relaxed = true)
        coEvery { dao.getProvider(2L) } returns uncProvider
        coEvery { dao.findModel(2L, "unc-trans", AiModelType.CHAT) } returns uncModel

        val safeChat = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> = flowOf()
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
                safeCalls.incrementAndGet()
                val text = messages.last().content
                return if (text.contains("refuse_me")) {
                    "<think>safety check</think>抱歉，我无法翻译此类内容。"
                } else {
                    "<think>analyzing</think>雨夜阳台暖灯"
                }
            }
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val uncChat = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> = flowOf()
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
                uncCalls.incrementAndGet()
                return "<think>ok</think>已译无审查内容"
            }
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val clients = mockk<AiClientFactory>()
        coEvery { clients.forRole(ModelRole.TRANSLATION) } returns ResolvedChatClient(safeChat, ChatOptions.Default, safeProvider, "trans-main")
        every { clients.forModel(uncProvider, uncModel) } returns ResolvedChatClient(uncChat, ChatOptions.Default, uncProvider, "unc-trans")

        val resolver = IllustrationPromptClientResolver(
            clients,
            UncensoredPromptSettingsStore.inMemory(
                UncensoredPromptSettings(uncensoredProviderId = 2L, uncensoredModelName = "unc-trans", autoFallbackOnContentFilter = true)
            ),
            dao
        )
        val svc = PromptTranslationService(resolver, cacheFile)

        assertEquals("雨夜阳台暖灯", svc.translatePrompt("1girl, rainy balcony"))
        assertEquals(1, safeCalls.get())

        assertEquals("已译无审查内容", svc.translatePrompt("nsfw, 1girl, explicit pose"))
        assertEquals(1, safeCalls.get())
        assertEquals(1, uncCalls.get())

        assertEquals("已译无审查内容", svc.translatePrompt("1girl, refuse_me scene"))
        assertEquals(2, safeCalls.get())
        assertEquals(2, uncCalls.get())

        assertTrue(PromptTranslationService.isSoftRefusal("抱歉，我无法翻译此内容。"))
        assertTrue(PromptTranslationService.isSoftRefusal("I'm sorry, I cannot translate this request."))
        assertFalse(PromptTranslationService.isSoftRefusal("少女在窗边凝望雨夜。"))

        val cachedDisk = cacheFile.readText(Charsets.UTF_8)
        assertFalse(cachedDisk.contains("抱歉"))
        assertTrue(cachedDisk.contains("已译无审查内容"))
    }

    @Test fun genericPasserbyCharactersAreFoldedIntoMinorGroup() {
        val list = listOf(
            NovelWorkbenchCharacterEntity(bookId = 1L, characterKey = "hero", name = "林晚", appearance = "long black hair", confirmed = true, appearanceLocked = false, sinceChapter = 0, updatedAt = 10L),
            NovelWorkbenchCharacterEntity(bookId = 1L, characterKey = "p1", name = "胖子", appearance = "fat man", confirmed = true, appearanceLocked = false, sinceChapter = 0, updatedAt = 9L),
            NovelWorkbenchCharacterEntity(bookId = 1L, characterKey = "p2", name = "妇人", appearance = "old woman", confirmed = true, appearanceLocked = false, sinceChapter = 0, updatedAt = 8L),
            NovelWorkbenchCharacterEntity(bookId = 1L, characterKey = "p3", name = "路人甲", appearance = "bystander", confirmed = true, appearanceLocked = false, sinceChapter = 0, updatedAt = 7L),
            NovelWorkbenchCharacterEntity(bookId = 1L, characterKey = "locked_guard", name = "侍卫", appearance = "armored guard", confirmed = true, appearanceLocked = true, sinceChapter = 0, updatedAt = 6L),
            NovelWorkbenchCharacterEntity(bookId = 1L, characterKey = "empty", name = "沈舟", appearance = "", confirmed = true, appearanceLocked = false, sinceChapter = 0, updatedAt = 5L)
        )
        val partition = partitionCharacterGroups(list, mapOf("林晚" to CharacterRole.PROTAGONIST))
        assertEquals(listOf("林晚", "侍卫"), partition.primary.map { it.name })
        assertEquals(setOf("胖子", "妇人", "路人甲", "沈舟"), partition.minor.map { it.name }.toSet())
    }
}
