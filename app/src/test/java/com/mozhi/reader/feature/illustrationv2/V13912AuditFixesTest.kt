package com.mozhi.reader.feature.illustrationv2

import com.mozhi.reader.ai.client.OpenAiMediaClient
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.core.database.dao.IllustrationAutomationDao
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderAdapter
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.illustration.automation.BookPreGenRunState
import com.mozhi.reader.core.illustration.automation.BookPreGenSessionRegistry
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.core.illustration.automation.PreGenStopReason
import com.mozhi.reader.core.illustration.automation.resolveChapterShotLimit
import com.mozhi.reader.core.illustrationv2.host.ChapterNsfwRoutingSupport
import com.mozhi.reader.feature.bookdetail.resolvePreGenResumeRange
import com.mozhi.reader.feature.illustrationautomation.PipelineTaskAction
import com.mozhi.reader.feature.illustrationautomation.checkAndHandleDailyLimitBeforeImage
import com.mozhi.reader.feature.illustrationautomation.effectivePreGenCooldownMillis
import com.mozhi.reader.feature.illustrationautomation.effectivePreGenImageConcurrency
import com.mozhi.reader.feature.illustrationautomation.effectivePreGenPlanningConcurrency
import com.mozhi.reader.feature.illustrationautomation.runAutomationPipeline
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression suite covering the 6 v1.39.12 audit fixes. */
class V13912AuditFixesTest {

    @After
    fun tearDown() {
        BookPreGenSessionRegistry.shared.clearAll()
    }

    @Test
    fun pacingBypassAppliesToCurrentOriginOnly() {
        val steady = BookPreGenRunState(active = true, pacing = PreGenPacing.STEADY)
        val balanced = BookPreGenRunState(active = true, pacing = PreGenPacing.BALANCED)

        // CURRENT chapter bypasses slow STEADY/BALANCED pacing completely.
        assertEquals(2, effectivePreGenPlanningConcurrency(2, steady, IllustrationAutomationTask.Origin.CURRENT))
        assertEquals(4, effectivePreGenImageConcurrency(4, steady, IllustrationAutomationTask.Origin.CURRENT))
        assertEquals(0L, effectivePreGenCooldownMillis(0L, steady, IllustrationAutomationTask.Origin.CURRENT))
        assertEquals(2, effectivePreGenPlanningConcurrency(2, balanced, IllustrationAutomationTask.Origin.CURRENT))
        assertEquals(4, effectivePreGenImageConcurrency(4, balanced, IllustrationAutomationTask.Origin.CURRENT))
        assertEquals(0L, effectivePreGenCooldownMillis(0L, balanced, IllustrationAutomationTask.Origin.CURRENT))

        // PREGENERATE chapter remains throttled by active batch pre-gen pacing.
        assertEquals(1, effectivePreGenPlanningConcurrency(2, steady, IllustrationAutomationTask.Origin.PREGENERATE))
        assertEquals(1, effectivePreGenImageConcurrency(4, steady, IllustrationAutomationTask.Origin.PREGENERATE))
        assertEquals(3_500L, effectivePreGenCooldownMillis(0L, steady, IllustrationAutomationTask.Origin.PREGENERATE))
    }

    @Test
    fun dailyLimitStopsPregenerateOnlyAndNeverBlocksCurrentChapter() = runBlocking {
        val currentTask = sampleTask("cur", bookId = 42L, chapterIndex = 5, origin = IllustrationAutomationTask.Origin.CURRENT)
        val pregenTask = sampleTask("pre", bookId = 42L, chapterIndex = 6, origin = IllustrationAutomationTask.Origin.PREGENERATE)
        val tasks = mutableListOf(currentTask, pregenTask)
        val launched = mutableListOf<String>()
        var dailyStopped = 0

        runAutomationPipeline(
            bookId = 42L,
            planningConcurrency = 1,
            loadTasks = { tasks.toList() },
            isPolicyEnabled = { true },
            prepareTask = { it },
            disablePolicyIfQueued = {},
            runTask = { task, done ->
                done()
                launched += task.id
                val idx = tasks.indexOfFirst { it.id == task.id }
                tasks[idx] = task.copy(status = IllustrationAutomationTask.Status.COMPLETED)
                PipelineTaskAction.COMPLETED
            },
            clearLiveProgress = { _, _ -> },
            isDailyLimitReached = { true },
            onDailyLimitReached = { dailyStopped++ }
        )

        assertEquals(1, dailyStopped)
        assertEquals(listOf("cur"), launched)
        assertEquals(IllustrationAutomationTask.Status.COMPLETED, tasks.first { it.id == "cur" }.status)
        assertEquals(IllustrationAutomationTask.Status.QUEUED, tasks.first { it.id == "pre" }.status)
    }

    @Test
    fun circuitBreakerTripsOnlyOnPregenerateAndPreservesCurrentChapter() = runBlocking {
        val tasks = mutableListOf(
            sampleTask("p0", 7L, 0, IllustrationAutomationTask.Origin.PREGENERATE),
            sampleTask("p1", 7L, 1, IllustrationAutomationTask.Origin.PREGENERATE),
            sampleTask("p2", 7L, 2, IllustrationAutomationTask.Origin.PREGENERATE),
            sampleTask("p3", 7L, 3, IllustrationAutomationTask.Origin.PREGENERATE),
            sampleTask("cur", 7L, 4, IllustrationAutomationTask.Origin.CURRENT)
        )
        val launched = mutableListOf<String>()
        var tripped = 0

        runAutomationPipeline(
            bookId = 7L,
            planningConcurrency = 1,
            loadTasks = { tasks.toList() },
            isPolicyEnabled = { true },
            prepareTask = { it },
            disablePolicyIfQueued = {},
            runTask = { task, done ->
                done()
                launched += task.id
                val idx = tasks.indexOfFirst { it.id == task.id }
                if (task.origin == IllustrationAutomationTask.Origin.CURRENT) {
                    tasks[idx] = task.copy(status = IllustrationAutomationTask.Status.COMPLETED)
                    PipelineTaskAction.COMPLETED
                } else {
                    tasks[idx] = task.copy(status = IllustrationAutomationTask.Status.FAILED, error = "boom")
                    PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
                }
            },
            clearLiveProgress = { _, _ -> },
            circuitBreakerThreshold = { 3 },
            onCircuitBreakerTripped = { _, _ -> tripped++ },
            isTaskFailed = { id -> tasks.firstOrNull { it.id == id && it.status == IllustrationAutomationTask.Status.FAILED }?.error }
        )

        assertEquals(1, tripped)
        assertTrue("CURRENT task must still execute after pregen circuit breaker trips", "cur" in launched)
        assertFalse("p3 must not launch after 3 consecutive pregen failures", "p3" in launched)
    }

    @Test
    fun beforeImageDailyLimitSkipsCurrentAndCancelsOnlyPregenerate() = runBlocking {
        val dao = mockk<IllustrationAutomationDao>(relaxed = true)
        coEvery { dao.generatedToday(99L, "2026-12-23") } returns 50
        coEvery { dao.cancelQueuedPregenerate(99L, any(), any()) } returns 2
        val repository = IllustrationAutomationRepository(dao)

        BookPreGenSessionRegistry.shared.start(
            bookId = 99L, pacing = PreGenPacing.STEADY, dailyImageLimit = 50,
            circuitBreakerEnabled = true, targetChapters = 3, startChapterIndex = 0
        )

        // CURRENT chapter must not trigger daily limit exception.
        val currentResult = checkAndHandleDailyLimitBeforeImage(
            bookId = 99L,
            repository = repository,
            todayKey = "2026-12-23",
            origin = IllustrationAutomationTask.Origin.CURRENT
        )
        assertNull(currentResult)
        assertTrue(BookPreGenSessionRegistry.shared.activeConfig(99L) != null)

        // PREGENERATE chapter triggers limit, marks stopped, and calls cancelQueuedPregenerate (never disable).
        val pregenResult = checkAndHandleDailyLimitBeforeImage(
            bookId = 99L,
            repository = repository,
            todayKey = "2026-12-23",
            origin = IllustrationAutomationTask.Origin.PREGENERATE
        )
        assertNotNull(pregenResult)
        assertEquals(PreGenStopReason.STOPPED_BY_DAILY_LIMIT, BookPreGenSessionRegistry.shared.stateFor(99L)?.stopReason)
        coVerify(exactly = 1) { dao.cancelQueuedPregenerate(99L, any(), any()) }
        coVerify(exactly = 0) { dao.cancelQueued(any(), any(), any()) }
    }

    @Test
    fun applyNsfwSnapshotDropsBlankCharactersCleansCastAndOrphanReferences() {
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 0,
            stableAnchor = "anchor",
            passages = listOf(SelectedPassage("p0", 0, 0, 10, "sample text", "anchor")),
            bodyHash = "hash",
            authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to 10),
            characterSnapshot = listOf(
                CharacterSnapshot("keep", "林晚", "silver hair, blue eyes, white dress", "white coat", 0, 10),
                CharacterSnapshot("drop", "路人甲", "white shirt, black skirt", "uniform", 0, 10)
            ),
            lore = LoreSnapshot.EMPTY,
            recipe = ImageRecipe(
                cast = listOf(
                    LookSpec(id = "l1", characterKey = "keep", name = "林晚", natural = "silver hair, blue eyes, school uniform", tags = "silver hair, dress", sinceChapter = 0),
                    LookSpec(id = "l2", characterKey = "drop", name = "路人甲", natural = "white dress, skirt", tags = "uniform, shirt", sinceChapter = 0)
                ),
                references = listOf(
                    ReferenceSpec(assetId = "ref-keep", kind = ReferenceKind.CHARACTER, characterKey = "keep"),
                    ReferenceSpec(assetId = "ref-drop", kind = ReferenceKind.CHARACTER, characterKey = "drop"),
                    ReferenceSpec(assetId = "ref-style", kind = ReferenceKind.STYLE, characterKey = null)
                ),
                referenceVersions = mapOf("ref-keep" to "v1", "ref-drop" to "v1", "ref-style" to "v1")
            ),
            schemeId = "scheme-1",
            configFingerprint = "cfg",
            director = DirectorPresetSnapshot(
                id = "d1", name = "自然语言", targetModelType = DirectorModelType.NATURAL_LANGUAGE,
                negativePrompt = "nsfw, explicit, lowres"
            )
        )

        val cleaned = ChapterNsfwRoutingSupport.applyNsfwSnapshot(input, isNsfw = true)

        assertEquals(listOf("keep"), cleaned.characterSnapshot.map { it.key })
        assertEquals("", cleaned.characterSnapshot.first().wardrobe)
        assertFalse(cleaned.characterSnapshot.first().appearance.contains("dress", ignoreCase = true))
        assertEquals(listOf("keep"), cleaned.recipe.cast.map { it.characterKey })
        assertFalse(cleaned.recipe.cast.first().tags.contains("dress", ignoreCase = true))
        assertFalse(cleaned.recipe.cast.first().natural.contains("uniform", ignoreCase = true))
        assertEquals(setOf("ref-keep", "ref-style"), cleaned.recipe.references.map { it.assetId }.toSet())
        assertEquals(setOf("ref-keep", "ref-style"), cleaned.recipe.referenceVersions.keys)
        assertFalse(cleaned.director.negativePrompt.contains("nsfw", ignoreCase = true))
    }

    @Test
    fun autoShotLimitRespectsPerBookPolicyDensity() {
        val richPolicy = IllustrationAutomationPolicy(density = IllustrationDensity.RICH)
        val minimalPolicy = IllustrationAutomationPolicy(density = IllustrationDensity.MINIMAL)
        val customPolicy = IllustrationAutomationPolicy(density = IllustrationDensity.CUSTOM, customImageCount = 6)

        assertEquals(8, resolveChapterShotLimit(maxShotsPerChapter = 0, chapterLength = 3000, fallbackPolicy = richPolicy))
        assertEquals(2, resolveChapterShotLimit(maxShotsPerChapter = 0, chapterLength = 3000, fallbackPolicy = minimalPolicy))
        assertEquals(6, resolveChapterShotLimit(maxShotsPerChapter = 0, chapterLength = 3000, fallbackPolicy = customPolicy))
    }

    @Test
    fun openAiChatPathHonorsCountAndSkipsBlankCanvasHint() = runBlocking {
        val provider = AiProviderEntity(
            id = 1, name = "relay", baseUrl = "https://example.test/v1",
            apiKeyAlias = "alias", type = AiProviderType.CHAT, apiFormat = "OPENAI",
            adapter = AiProviderAdapter.CUSTOM, createdAt = 1
        )
        val chatModel = AiModelEntity(
            id = 1, providerId = 1, modelName = "gpt-image-1",
            type = AiModelType.IMAGE, endpointPath = "/chat/completions", createdAt = 1
        )
        val capturedContents = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val req = chain.request()
            val rawBody = Buffer().also { req.body?.writeTo(it) }.readUtf8()
            val content = Json.parseToJsonElement(rawBody).jsonObject
                .getValue("messages").jsonArray[0].jsonObject.getValue("content").jsonPrimitive.content
            capturedContents += content
            val bodyJson = """{"choices":[{"message":{"images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,AQID"}}]}}]}"""
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json")
                .body(bodyJson.toResponseBody("application/json".toMediaType())).build()
        }).build()

        val client = OpenAiMediaClient(provider, chatModel, "key", http)
        val multi = client.generateImages("A quiet lake.", count = 3, size = "1536x1024")
        assertEquals(3, multi.size)
        assertEquals(3, capturedContents.size)
        assertTrue(capturedContents.all { it.contains("Canvas: 1536x1024.") })

        capturedContents.clear()
        client.generateImages("A quiet lake.", count = 1, size = "   ")
        assertEquals(1, capturedContents.size)
        assertFalse(capturedContents.first().contains("Canvas:"))

        capturedContents.clear()
        client.generateImages("A quiet lake.", count = 1, size = "")
        assertEquals(1, capturedContents.size)
        assertFalse(capturedContents.first().contains("Canvas:"))
    }

    @Test
    fun resumeRangePicksFirstUnfinishedChapterInsidePreviousBatch() {
        val lastRun = BookPreGenRunState(active = false, startChapterIndex = 2, targetChapters = 5)
        val tasks = listOf(
            sampleTask("t2", 1L, 2, IllustrationAutomationTask.Origin.PREGENERATE, IllustrationAutomationTask.Status.COMPLETED),
            sampleTask("t3", 1L, 3, IllustrationAutomationTask.Origin.PREGENERATE, IllustrationAutomationTask.Status.COMPLETED),
            sampleTask("t4", 1L, 4, IllustrationAutomationTask.Origin.PREGENERATE, IllustrationAutomationTask.Status.PAUSED),
            sampleTask("t5", 1L, 5, IllustrationAutomationTask.Origin.PREGENERATE, IllustrationAutomationTask.Status.CANCELLED)
        )
        assertEquals(4 to 3, resolvePreGenResumeRange(lastRun, tasks, setOf(2, 3), currentChapterIndex = 0, defaultChapterCount = 10, totalChapters = 20))

        // If the whole previous range is completed, fall back to current chapter + default count.
        val allDone = (2..6).toSet()
        assertEquals(1 to 10, resolvePreGenResumeRange(lastRun, emptyList(), allDone, currentChapterIndex = 1, defaultChapterCount = 10, totalChapters = 20))

        // Even if chapter 4 has an illustration, a FAILED task explicitly needs retry.
        val failedWithArt = listOf(
            sampleTask("t4f", 1L, 4, IllustrationAutomationTask.Origin.PREGENERATE, IllustrationAutomationTask.Status.FAILED)
        )
        assertEquals(4 to 3, resolvePreGenResumeRange(lastRun, failedWithArt, setOf(2, 3, 4), currentChapterIndex = 0, defaultChapterCount = 10, totalChapters = 20))
    }

    private fun sampleTask(
        id: String,
        bookId: Long,
        chapterIndex: Int,
        origin: IllustrationAutomationTask.Origin,
        status: IllustrationAutomationTask.Status = IllustrationAutomationTask.Status.QUEUED
    ) = IllustrationAutomationTask(
        id = id,
        bookId = bookId,
        chapterIndex = chapterIndex,
        sourceFingerprint = "fp-$id",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = origin,
        status = status,
        createdAt = chapterIndex.toLong(),
        updatedAt = chapterIndex.toLong()
    )
}
