package com.mozhi.reader.ai.media

import android.app.Application
import androidx.room.Room
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.ImageBillingDecision
import com.mozhi.reader.core.media.ImageBillingRisk
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationQueueTest {
    private lateinit var db: MoReadDatabase
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val library = mockk<LibraryRepository>()
    private val media = mockk<AiMediaGenerationService>()
    private val recipes = mockk<ImageConsistencyRepository>()
    private val imageApiSettings = mockk<ImageApiSettingsStore>()
    private val channelResolver = mockk<ImageGenerationChannelResolver>()
    private lateinit var queue: IllustrationQueue
    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MoReadDatabase::class.java).build()
        val book = BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1, totalChapters = 20, maxReachedChapterIndex = 19, maxReachedCharOffset = 100)
        db.bookDao().insertBook(book)
        coEvery { library.getBook(1) } returns book
        coEvery { library.getChapter(1, any()) } answers { ChapterEntity(bookId = 1, chapterIndex = arg(1), title = "chapter", href = "", charCount = 6) }
        coEvery { library.readChapterText(1, any()) } returns "source"
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            ImageBillingDecision(ImageBillingRisk.FREE_SAFE, "1024x1024", 28, "安全档")
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings()
        coEvery { channelResolver.resolveOne(any(), any()) } answers {
            val presetId = firstArg<String?>()
            val current = channel(presetId ?: "current", "OpenAI fixture")
            current.copy(presetId = presetId, resolved = current.resolved.copy(presetId = presetId))
        }
        queue = IllustrationQueue(db, library, recipes, media, imageApiSettings, channelResolver, scope)
    }
    @After fun close() { scope.cancel(); db.close() }
    private fun row(index: Int, status: String = "pending") = IllustrationQueueEntity("job-$index", 1, index, "source",
        ImageRecipe(shot = ShotSpec(action = "scene $index"), automaticRouting = true).encode(), status, createdAt = 1)
    private suspend fun done() { withTimeout(10_000) { queue.running.first { it.isEmpty() } } }

    @Test fun prepareRejectsOversizedChapterWithoutTruncatingOrPlanning() = runBlocking {
        val chapter = ChapterEntity(bookId = 1, chapterIndex = 0, title = "chapter", href = "", charCount = 12_001)
        coEvery { library.getChapters(1) } returns listOf(chapter)
        coEvery { library.readChapterText(1, chapter) } returns "x".repeat(12_001)

        val error = runCatching { queue.prepare(1, 0, 0) }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("第 1 章正文"))
        assertTrue(error?.message.orEmpty().contains("12001"))
        coVerify(exactly = 0) {
            recipes.plan(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test fun prepareMarksScenePlanningFailureAsFailedInsteadOfPaidPendingWork() = runBlocking {
        val chapter = ChapterEntity(bookId = 1, chapterIndex = 0, title = "chapter", href = "", charCount = 6)
        coEvery { library.getChapters(1) } returns listOf(chapter)
        coEvery { recipes.plan(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            ImageRecipe(planStatus = ImagePlanStatus.DEGRADED_FALLBACK, planFailureReason = "scene-planning-unavailable")

        val rows = queue.prepare(1, 0, 0)

        assertEquals(1, rows.size)
        assertEquals("failed", rows.single().status)
        assertTrue(rows.single().error.contains("尚未调用生图服务"))
    }

    @Test fun pauseFinishesPaidRequestAndResumeSkipsCompletedChapters() = runBlocking {
        var calls = 0
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            calls++
            if (calls == 1) queue.pause(1)
            IllustrationEntity(bookId = 1, chapterIndex = arg(1), prompt = "prompt", imagePath = "candidate-$calls.png", createdAt = 1)
        }
        queue.enqueue(listOf(row(0), row(1)))
        queue.start(1); done()
        assertEquals(listOf("done", "pending"), db.imageConsistencyDao().queue(1).map { it.status })
        assertEquals(1, db.illustrationDao().getForBook(1).size)
        queue.start(1); done()
        assertEquals(2, calls)
        assertTrue(db.imageConsistencyDao().queue(1).all { it.status == "done" && it.illustrationId != null })
    }
    @Test fun restartDoesNotAutomaticallyReplayUnknownPaidRequestsAndFailureIsIndividuallyRetryable() = runBlocking {
        var calls = 0
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            calls++
            if (calls == 1) error("network failed")
            IllustrationEntity(bookId = 1, prompt = "prompt", imagePath = "image.png", createdAt = 1)
        }
        db.imageConsistencyDao().saveQueue(listOf(row(0, "running"), row(1)))
        queue.start(1); done()
        assertEquals(1, calls)
        assertEquals(listOf("running", "failed"), db.imageConsistencyDao().queue(1).map { it.status })
        val failed = db.imageConsistencyDao().queue(1).last()
        db.imageConsistencyDao().saveQueue(row(2))
        queue.retry(failed); done()
        assertEquals(2, calls)
        assertEquals(listOf("running", "done", "pending"), db.imageConsistencyDao().queue(1).map { it.status })
    }

    @Test fun twentyChapterBatchResumesAndRetriesOnlyTheFailedChapter() = runBlocking {
        val calls = mutableListOf<Int>()
        var failedOnce = false
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            val chapter = arg<Int>(1)
            calls += chapter
            if (chapter == 7 && !failedOnce) { failedOnce = true; error("temporary network failure") }
            if (chapter == 9 && calls.count { it == 9 } == 1) queue.pause(1)
            IllustrationEntity(bookId = 1, chapterIndex = chapter, prompt = "prompt", imagePath = "chapter-$chapter.png", createdAt = 1)
        }
        queue.enqueue((0 until 20).map { row(it) })
        queue.start(1); done()
        assertEquals(9, db.illustrationDao().getForBook(1).size)
        queue.start(1); done()
        assertEquals(19, db.illustrationDao().getForBook(1).size)
        queue.retry(db.imageConsistencyDao().queue(1).single { it.status == "failed" }); done()
        assertEquals(20, db.illustrationDao().getForBook(1).size)
        assertEquals(21, calls.size)
        assertEquals(2, calls.count { it == 7 })
        assertTrue((0 until 20).filter { it != 7 }.all { chapter -> calls.count { it == chapter } == 1 })
        assertTrue(db.imageConsistencyDao().queue(1).all { it.status == "done" })
    }

    @Test fun batchRetryTouchesOnlyFailedRowsAndKeepsDoneRowsAndAssets() = runBlocking {
        val calls = mutableListOf<Int>()
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            val chapter = arg<Int>(1)
            calls += chapter
            IllustrationEntity(bookId = 1, chapterIndex = chapter, prompt = "prompt",
                imagePath = "retry-$chapter.png", createdAt = 1)
        }
        val keptId = db.illustrationDao().insert(IllustrationEntity(
            bookId = 1,
            chapterIndex = 0,
            prompt = "kept",
            imagePath = "kept.png",
            createdAt = 1
        ))
        db.imageConsistencyDao().saveQueue(listOf(
            row(0, "done").copy(illustrationId = keptId),
            row(1, "failed"),
            row(2, "failed"),
            row(3, "pending")
        ))

        queue.retryFailed(1)
        done()

        assertEquals(listOf(1, 2), calls.sorted())
        val rows = db.imageConsistencyDao().queue(1).associateBy { it.chapterIndex }
        assertEquals("done", rows.getValue(0).status)
        assertEquals(keptId, rows.getValue(0).illustrationId)
        assertEquals("done", rows.getValue(1).status)
        assertEquals("done", rows.getValue(2).status)
        assertEquals("pending", rows.getValue(3).status)
        assertEquals(2, db.illustrationDao().getForBook(1).count { it.chapterIndex in 1..2 })
    }

    @Test fun duplicateStartWhileQueueIsRunningDoesNotReplayPendingRows() = runBlocking {
        var calls = 0
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            calls++
            IllustrationEntity(bookId = 1, chapterIndex = arg(1), prompt = "prompt",
                imagePath = "duplicate-$calls.png", createdAt = 1)
        }
        queue.enqueue(listOf(row(0)))

        queue.start(1)
        queue.start(1)
        done()
        queue.start(1)
        done()

        assertEquals(1, calls)
        assertEquals("done", db.imageConsistencyDao().queue(1).single().status)
    }

    @Test fun dispatchUsesTwoChannelsConcurrentlyWithoutExceedingTheLimit() = runBlocking {
        val active = java.util.concurrent.atomic.AtomicInteger()
        val peak = java.util.concurrent.atomic.AtomicInteger()
        val bothStarted = CompletableDeferred<Unit>()
        val channels = listOf(
            channel("primary", "NovelAI nai-diffusion-4-5-full"),
            channel("relay-a", "NovelAI nai-diffusion-4-5-full")
        )
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-a"), maxConcurrency = 2)
        coEvery { channelResolver.resolve(any(), any()) } returns channels
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            val chapter = arg<Int>(1)
            val current = active.incrementAndGet()
            peak.updateAndGet { old -> maxOf(old, current) }
            if (current == 2) bothStarted.complete(Unit)
            withTimeout(5_000) { bothStarted.await() }
            active.decrementAndGet()
            IllustrationEntity(bookId = 1, chapterIndex = chapter, prompt = "prompt",
                imagePath = "parallel-$chapter.png", createdAt = 1)
        }

        queue.enqueue(listOf(row(0), row(1), row(2), row(3)))
        queue.start(1)
        done()

        assertEquals(
            db.imageConsistencyDao().queue(1).joinToString { "${it.chapterIndex}:${it.status}:${it.error}" },
            2,
            peak.get()
        )
        assertTrue(db.imageConsistencyDao().queue(1).all { it.status == "done" })
        val boundPresetIds = db.imageConsistencyDao().queue(1)
            .mapNotNull { ImageRecipeCodec.decode(it.recipeJson)?.generationChannelPresetId }
            .toSet()
        assertEquals(setOf("primary", "relay-a"), boundPresetIds)
    }

    @Test fun automaticQueueRecipeWithSavedCurrentPresetStillRotatesAcrossConfiguredChannels() = runBlocking {
        val primary = channel("primary", "OpenAI primary")
        val relay = channel("relay-a", "OpenAI relay")
        val assigned = java.util.concurrent.CopyOnWriteArrayList<String?>()
        val active = java.util.concurrent.atomic.AtomicInteger()
        val peak = java.util.concurrent.atomic.AtomicInteger()
        val bothStarted = CompletableDeferred<Unit>()
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-a"), maxConcurrency = 2)
        coEvery { channelResolver.resolve(any(), any()) } returns listOf(primary, relay)
        coEvery { channelResolver.resolveOne(any(), any()) } answers {
            if (firstArg<String>() == "primary") primary else relay
        }
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            val recipe = arg<ImageRecipe>(10)
            val selected = arg<ResolvedImageGeneration>(13)
            assigned += selected.presetId
            assertEquals(selected.presetId, recipe.generationChannelPresetId)
            val running = active.incrementAndGet()
            peak.updateAndGet { old -> maxOf(old, running) }
            if (running == 2) bothStarted.complete(Unit)
            withTimeout(5_000) { bothStarted.await() }
            active.decrementAndGet()
            IllustrationEntity(bookId = 1, chapterIndex = arg(1), prompt = "prompt",
                imagePath = "auto-bound-${arg<Int>(1)}.png", createdAt = 1)
        }

        val autoBoundRows = (0..1).map { index ->
            row(index).copy(recipeJson = ImageRecipe(
                shot = ShotSpec(action = "scene $index"),
                generationChannelPresetId = "primary",
                automaticRouting = true
            ).encode())
        }
        queue.enqueue(autoBoundRows)
        queue.start(1)
        done()

        assertEquals(2, peak.get())
        assertEquals(setOf("primary", "relay-a"), assigned.toSet())
        assertTrue(db.imageConsistencyDao().queue(1).all { it.status == "done" })
        coVerify(exactly = 0) { channelResolver.resolveOne(any(), any()) }
    }

    @Test fun disabledDispatchLeavesFinalLaneBillingAuthorizationToMediaService() = runBlocking {
        val fallbackPresetId = "saved-free-lane"
        val autoRecipe = ImageRecipe(
            shot = ShotSpec(action = "safe landscape"),
            generationChannelPresetId = fallbackPresetId,
            automaticRouting = true
        )
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } coAnswers {
            error("Queue must not authorize against the unrelated current profile")
        }
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            assertEquals(fallbackPresetId, arg<ImageRecipe>(10).generationChannelPresetId)
            assertNull(arg<ResolvedImageGeneration?>(13))
            IllustrationEntity(
                bookId = 1,
                chapterIndex = arg(1),
                prompt = "safe landscape",
                imagePath = "fallback-${arg<Int>(1)}.png",
                createdAt = 1
            )
        }

        queue.enqueue(listOf(row(0).copy(recipeJson = autoRecipe.encode())))
        queue.start(1)
        done()

        assertEquals("done", db.imageConsistencyDao().queue(1).single().status)
        coVerify(exactly = 0) { media.authorizeImageRequest(any(), any(), any(), any()) }
        coVerify(exactly = 1) {
            media.generateIllustration(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                match { it.generationChannelPresetId == fallbackPresetId }, any(), any(), null,
                any(), automation = true
            )
        }
    }

    @Test fun oneQueueFailureDoesNotCancelConcurrentRows() = runBlocking {
        val channels = listOf(
            channel("primary", "NovelAI nai-diffusion-4-5-full"),
            channel("relay-a", "NovelAI nai-diffusion-4-5-full")
        )
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-a"), maxConcurrency = 2)
        coEvery { channelResolver.resolve(any(), any()) } returns channels
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            val chapter = arg<Int>(1)
            if (chapter == 0) error("relay timed out")
            IllustrationEntity(bookId = 1, chapterIndex = chapter, prompt = "prompt",
                imagePath = "partial-$chapter.png", createdAt = 1)
        }

        queue.enqueue(listOf(row(0), row(1), row(2), row(3)))
        queue.start(1)
        done()

        val rows = db.imageConsistencyDao().queue(1).associateBy { it.chapterIndex }
        assertEquals("failed", rows.getValue(0).status)
        assertTrue((1..3).all { rows.getValue(it).status == "done" })
        assertEquals(3, db.illustrationDao().getForBook(1).size)
    }

    @Test fun queueResolvesCompatibleChannelsPerRowRequirements() = runBlocking {
        val primary = channel("primary", "NovelAI nai-diffusion-4-5-full", maxCharacters = 1)
        val relay = channel("relay-a", "NovelAI nai-diffusion-4-5-full", maxCharacters = 4)
        val boundChannels = mutableMapOf<Int, String?>()
        val highRequirement = row(1).copy(
            recipeJson = ImageRecipe(
                shot = ShotSpec(action = "scene"),
                automaticRouting = true,
                cast = (1..3).map { LookSpec(id = "look-$it", characterKey = "character-$it", name = "Character $it") }
            ).encode()
        )
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-a"), maxConcurrency = 2)
        coEvery {
            channelResolver.resolve(any(), match { it.characterCount == 0 })
        } returns listOf(primary)
        coEvery {
            channelResolver.resolve(any(), match { it.characterCount == 3 })
        } returns listOf(relay)
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            val chapter = arg<Int>(1)
            boundChannels[chapter] = arg<ImageRecipe>(10).generationChannelPresetId
            IllustrationEntity(
                bookId = 1,
                chapterIndex = chapter,
                prompt = "prompt",
                imagePath = "compatible-$chapter.png",
                createdAt = 1
            )
        }

        queue.enqueue(listOf(row(0), highRequirement))
        queue.start(1)
        done()

        assertEquals("primary", boundChannels[0])
        assertEquals("relay-a", boundChannels[1])
        assertTrue(db.imageConsistencyDao().queue(1).all { it.status == "done" })
        coVerify(exactly = 1) {
            channelResolver.resolve(any(), match { it.characterCount == 0 })
        }
        coVerify(exactly = 1) {
            channelResolver.resolve(any(), match { it.characterCount == 3 })
        }
    }

    @Test fun enabledDispatchWithoutCompatibleChannelFailsWithoutSendingRequest() = runBlocking {
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-a"), maxConcurrency = 2)
        coEvery { channelResolver.resolve(any(), any()) } returns emptyList()

        queue.enqueue(listOf(row(0)))
        queue.start(1)
        done()

        val saved = db.imageConsistencyDao().queue(1).single()
        assertEquals("failed", saved.status)
        assertTrue(saved.error.contains("没有兼容的生图渠道"))
        coVerify(exactly = 0) {
            media.generateIllustration(
                any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), automation = true
            )
        }
    }

    @Test fun pauseStopsSchedulingNewRowsWhileInFlightRowsFinish() = runBlocking {
        val channels = listOf(
            channel("primary", "NovelAI nai-diffusion-4-5-full"),
            channel("relay-a", "NovelAI nai-diffusion-4-5-full")
        )
        val calls = java.util.concurrent.atomic.AtomicInteger()
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-a"), maxConcurrency = 2)
        coEvery { channelResolver.resolve(any(), any()) } returns channels
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            val call = calls.incrementAndGet()
            if (call == 2) queue.pause(1)
            delay(40)
            IllustrationEntity(bookId = 1, chapterIndex = arg(1), prompt = "prompt",
                imagePath = "pause-$call.png", createdAt = 1)
        }

        queue.enqueue((0 until 6).map(::row))
        queue.start(1)
        done()

        assertEquals(2, calls.get())
        assertEquals(2, db.imageConsistencyDao().queue(1).count { it.status == "done" })
        assertEquals(4, db.imageConsistencyDao().queue(1).count { it.status == "pending" })
    }

    @Test fun retryKeepsThePersistedChannelAndNeverRegeneratesDoneRows() = runBlocking {
        val primary = channel("primary", "NovelAI nai-diffusion-4-5-full")
        val relay = channel("relay-a", "NovelAI nai-diffusion-4-5-full")
        val calls = mutableListOf<String>()
        val bound = row(1, "failed").copy(
            recipeJson = ImageRecipe(
                shot = ShotSpec(action = "scene"),
                backend = relay.resolved.label,
                generationChannelPresetId = "relay-a"
            ).encode()
        )
        db.imageConsistencyDao().saveQueue(listOf(row(0, "done"), bound))
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("primary"), maxConcurrency = 2)
        coEvery { channelResolver.resolve(any(), any()) } returns listOf(primary, relay)
        coEvery { channelResolver.resolveOne("relay-a", any()) } returns relay
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            calls += "relay-a"
            IllustrationEntity(bookId = 1, chapterIndex = arg(1), prompt = "prompt",
                imagePath = "retry-relay.png", createdAt = 1)
        }

        queue.retry(bound)
        done()

        assertEquals(listOf("relay-a"), calls)
        val rows = db.imageConsistencyDao().queue(1).associateBy { it.chapterIndex }
        assertEquals("done", rows.getValue(0).status)
        assertEquals("done", rows.getValue(1).status)
        assertEquals("relay-a", ImageRecipeCodec.decode(rows.getValue(1).recipeJson)?.generationChannelPresetId)
    }

    @Test fun missingPersistedChannelFailsInsteadOfSilentlySwitching() = runBlocking {
        val primary = channel("primary", "NovelAI nai-diffusion-4-5-full")
        val bound = row(1, "failed").copy(
            recipeJson = ImageRecipe(
                shot = ShotSpec(action = "scene"),
                backend = "NovelAI nai-diffusion-4-5-full",
                generationChannelPresetId = "deleted-relay",
                automaticRouting = true
            ).encode()
        )
        db.imageConsistencyDao().saveQueue(bound)
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("primary"), maxConcurrency = 2)
        coEvery { channelResolver.resolve(any(), any()) } returns listOf(primary)
        coEvery { channelResolver.resolveOne("deleted-relay", any()) } returns null

        queue.retry(bound)
        done()

        val saved = db.imageConsistencyDao().queue(1).single()
        assertEquals("failed", saved.status)
        assertTrue(saved.error.contains("原生成渠道不可用"))
        coVerify(exactly = 0) { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) }
    }

    @Test fun automaticBatchRetryKeepsEachPersistedChannelInsteadOfRotatingAgain() = runBlocking {
        val primary = channel("primary", "OpenAI primary")
        val relay = channel("relay-a", "OpenAI relay")
        val assigned = java.util.concurrent.CopyOnWriteArrayList<String?>()
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-a"), maxConcurrency = 2)
        coEvery { channelResolver.resolve(any(), any()) } returns listOf(primary, relay)
        coEvery { channelResolver.resolveOne("primary", any()) } returns primary
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            assigned += arg<ResolvedImageGeneration>(13).presetId
            IllustrationEntity(bookId = 1, chapterIndex = arg(1), prompt = "prompt", imagePath = "retry-${arg<Int>(1)}.png", createdAt = 1)
        }
        db.imageConsistencyDao().saveQueue((0..1).map { index -> row(index, "failed").copy(recipeJson = ImageRecipe(
            shot = ShotSpec(action = "scene"), generationChannelPresetId = "primary", automaticRouting = true
        ).encode()) })

        queue.retryFailed(1); done()

        assertEquals(listOf("primary", "primary"), assigned)
        assertTrue(db.imageConsistencyDao().queue(1).all { it.status == "done" })
    }

    @Test fun interleavedQueueRequirementsRotateWithinEachPool() = runBlocking {
        val primary = channel("primary", "OpenAI primary")
        val relay = channel("relay-a", "OpenAI relay")
        val sprite = channel("sprite", "OpenAI sprite")
        val assigned = java.util.concurrent.ConcurrentHashMap<Int, String>()
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            ImageGenerationDispatchSettings(enabled = true, maxConcurrency = 3)
        coEvery { channelResolver.resolve(any(), any()) } answers {
            if (secondArg<ImageGenerationChannelRequirements>().purpose == com.mozhi.reader.core.media.ImagePurpose.SPRITE)
                listOf(sprite) else listOf(primary, relay)
        }
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true) } coAnswers {
            val chapter = arg<Int>(1)
            assigned[chapter] = arg<ResolvedImageGeneration>(13).presetId!!
            IllustrationEntity(bookId = 1, chapterIndex = chapter, prompt = "prompt", imagePath = "mixed-$chapter.png", createdAt = 1)
        }
        queue.enqueue((0..3).map { index -> row(index).copy(recipeJson = ImageRecipe(
            shot = ShotSpec(action = "scene"), automaticRouting = true,
            purpose = if (index % 2 == 0) com.mozhi.reader.core.media.ImagePurpose.BACKGROUND else com.mozhi.reader.core.media.ImagePurpose.SPRITE
        ).encode()) })
        queue.start(1); done()

        assertEquals(setOf("primary", "relay-a"), listOf(assigned[0], assigned[2]).toSet())
        assertEquals(setOf("sprite"), listOf(assigned[1], assigned[3]).toSet())
    }

    @Test fun summaryCountsEveryDurableQueueState() {
        val summary = IllustrationQueueSummary.from(listOf(
            row(0, "done"),
            row(1, "failed"),
            row(2, "pending"),
            row(3, "running")
        ))

        assertEquals(4, summary.total)
        assertEquals(1, summary.done)
        assertEquals(1, summary.failed)
        assertEquals(1, summary.waiting)
        assertEquals(1, summary.running)
        assertEquals(.5f, summary.fraction, .0001f)
    }

    /** 移出队列只清队列记录；已生成的插图仍在作品页，不能连带删掉用户资产。 */
    @Test fun removingAQueueRowKeepsTheFinishedIllustration() = runBlocking {
        val illustrationId = db.illustrationDao().insert(IllustrationEntity(bookId = 1, chapterIndex = 3,
            prompt = "prompt", imagePath = "kept.png", createdAt = 1))
        val done = row(3, status = "done").copy(illustrationId = illustrationId)
        db.imageConsistencyDao().saveQueue(done)
        queue.remove(done)
        assertTrue(db.imageConsistencyDao().queue(1).isEmpty())
        assertEquals(illustrationId, db.illustrationDao().getForBook(1).single().id)
    }

    /** 运行中的任务删除会与完成回写竞争，必须拒绝，并提示先暂停。 */
    @Test fun removingARunningRowIsRejected() = runBlocking {
        val running = row(4, status = "running")
        db.imageConsistencyDao().saveQueue(running)
        val error = runCatching { queue.remove(running) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        val rows = db.imageConsistencyDao().queue(1)
        assertEquals(1, rows.size)
        assertEquals(running.id, rows.single().id)
        assertEquals("running", rows.single().status)
    }

    private fun channel(
        id: String,
        label: String,
        maxCharacters: Int = 10
    ): ImageGenerationChannel {
        val client = mockk<ImageGenerationClient>(relaxed = true)
        every { client.capabilities } returns ImageCapabilities(
            maxCharacters = maxCharacters,
            maxReferences = 10,
            maxCharacterReferences = 10,
            seed = true
        )
        return ImageGenerationChannel(
            name = id,
            presetId = id,
            resolved = ResolvedImageGeneration(client = client, label = label, presetId = id,
                settings = com.mozhi.reader.core.media.ImageApiSettings(baseUrl = "https://$id.test", model = label))
        )
    }
}
