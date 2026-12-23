package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.client.ToolSpec
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.illustrationv2.host.StreamingChapterIllustrationPipeline
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V13910StreamingRecoverRaceTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun streamingPipelineRegistersActiveSessionBeforeMarkingRunningAgainstConcurrentRecover() = runBlocking {
        val dir = tmp.newFolder()
        val body = "雨夜灯下她回望玄关，手里握着温热的瓷杯。"
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val library = mockk<LibraryRepository>()
        coEvery { library.getBook(7L) } returns BookEntity(7L, "书", "作者", null, "", BookSourceType.TXT, 1L, 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
        coEvery { library.getChapter(7L, 0) } returns ChapterEntity(bookId = 7L, chapterIndex = 0, title = "第1章", href = "", charCount = body.length)
        coEvery { library.readChapterTextStrict(7L, any()) } returns body
        val consistency = mockk<ImageConsistencyRepository>()
        coEvery { consistency.looks(7L) } returns emptyList()
        coEvery { consistency.style(7L) } returns StyleSpec()
        coEvery { consistency.referenceVersions(any()) } returns emptyMap()
        val db = mockk<MoReadDatabase>(relaxed = true)
        coEvery { db.novelWorkbenchDao().characters(7L) } returns emptyList()
        every { db.studioLibraryDao().observeMaterials(7L) } returns flowOf(emptyList())
        val apiSettings = mockk<ImageApiSettingsStore>()
        every { apiSettings.presets } returns flowOf(listOf(ImageApiPreset("nai", "NovelAI", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full"))))
        every { apiSettings.activePresetId } returns flowOf("nai")
        every { apiSettings.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())
        coEvery { apiSettings.current() } returns ImageApiSettings(provider = ImageApiProvider.NOVELAI, activePresetId = "nai")
        val provider = AiProviderEntity(1L, "主力", "https://safe.test/v1", "k1", AiProviderType.CHAT, createdAt = 1L)
        val chatClient = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> =
                flowOf(ChatDelta.Text("""{"images":[{"source":"雨夜灯下她回望玄关","title":"雨夜","rating":"general","size":"832x1216","scene":"rainy night, doorway","composition":{"shot":"upper body","camera":"eye level","layout":"center","lighting":"warm lamp"},"characters":[]}]}"""))
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String = ""
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(tags = true, seed = true, maxPromptChars = 2000, maxNegativePromptChars = 2000)
        val clients = mockk<AiClientFactory>()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns ResolvedChatClient(chatClient, ChatOptions.Default, provider, "gpt-test")
        val nai = ResolvedImageGeneration(imageClient, "NovelAI", presetId = "nai", settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai"))
        coEvery { clients.imageGeneration("nai") } returns nai
        coEvery { clients.imageGenerationForRequest("nai", any()) } returns nai
        coEvery { clients.resolveKeyPool("nai") } returns listOf("k")
        coEvery { clients.imageGenerationWithKey(any(), any(), any(), any(), any(), any()) } returns nai
        val media = mockk<AiMediaGenerationService>(relaxed = true)
        coEvery { media.currentDispatchSettings() } returns ImageGenerationDispatchSettings()
        coEvery { media.currentImageConcurrency() } returns 1
        every { media.imageSettingsStore() } returns apiSettings
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val resolver = IllustrationPromptClientResolver.forTesting(clients, UncensoredPromptSettingsStore.inMemory())
        val runtime = NovelAiIllustrationRuntime(context, library, consistency, db, apiSettings, clients, media, illustrations, resolver)
        val pipeline = StreamingChapterIllustrationPipeline(runtime, IllustrationPlanningThrottle.forTest({ 0L }, {}, baseCooldownMillis = 0L), resolver)
        var recoveredStatus: SessionStatus? = null
        val progress = object : IllustrationAutomationProgress {
            override suspend fun beforeTextAnalysis(sessionId: String) = Unit
            override suspend fun analysisPrepared(sessionId: String, expectedImages: Int) {
                if (recoveredStatus == null) {
                    runtime.service.recover()
                    recoveredStatus = runtime.sessions.get(sessionId).status
                }
            }
            override suspend fun beforeImageRequest(requestKey: String, count: Int) = Unit
            override suspend fun imageGenerated(sessionId: String, expectedImages: Int, generatedImages: Int) = Unit
            override suspend fun imagesAdopted(sessionId: String, adoptedImages: Int) = Unit
            override suspend fun beforeAutomaticAdoption() = Unit
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        val item = IllustrationAutomationTask(
            id = "t-stream", bookId = 7L, chapterIndex = 0, sourceFingerprint = hash,
            mode = IllustrationAutomationMode.AUTO_ILLUSTRATION,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.QUEUED,
            createdAt = 1L, updatedAt = 1L
        )
        runCatching { pipeline.processChapter(item, IllustrationAutomationPolicy(mode = IllustrationAutomationMode.AUTO_ILLUSTRATION), progress, interShotCooldownMillis = 0L) }
        assertEquals(SessionStatus.RUNNING, recoveredStatus)
        assertTrue(runtime.service.activeGeneratingSessions.isEmpty())
    }
}
