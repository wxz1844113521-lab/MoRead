package com.mozhi.reader

import android.content.Context
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageKeyPoolCoordinator
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.KeyHealthState
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationDefaultsStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustrationv2.GenerationSessionDocument
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationScheduler
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterViewModel
import com.mozhi.reader.feature.illustrationv2.center.RESUME_RELOAD_DEBOUNCE_MS
import com.mozhi.reader.feature.illustrationv2.center.shouldReloadOnResume
import com.mozhi.reader.feature.illustrationv2.host.SessionRecoveryOnceGuard
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class V141CreateTabSpeedAndKeyPoolTest {
    @get:Rule val temp = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val keyOne = "pst-secret-key-alpha-1111"
    private val keyTwo = "pst-secret-key-beta-2222"

    @Before fun setUp() {
        Dispatchers.setMain(testDispatcher)
        SessionRecoveryOnceGuard.resetForTests()
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
        SessionRecoveryOnceGuard.resetForTests()
    }

    private fun sampleSession(id: String, bookId: Long = 7L, chapterIndex: Int = 2) = GenerationSession(
        id = id,
        input = GenerationSessionInput(
            bookId = bookId,
            chapterIndex = chapterIndex,
            stableAnchor = "anchor-$id",
            passages = emptyList(),
            bodyHash = "hash-$id",
            authorizedChapterIndexes = setOf(chapterIndex),
            authorizedEndOffsets = mapOf(chapterIndex to 10),
            characterSnapshot = emptyList(),
            lore = LoreSnapshot.EMPTY,
            recipe = ImageRecipe(),
            schemeId = "nai",
            configFingerprint = "cfg"
        ),
        shots = listOf(PlannedShot("shot-$id", 0, emptyList(), "summary-$id")),
        updatedAt = 100L
    )

    @Test fun generationSessionStoreCachesRepeatedLoadsAndInvalidatesOnWriteAndExternalChange() = runBlocking {
        val file = File(temp.root, "sessions-cache.json")
        val store = GenerationSessionStore(file)
        val siblingStore = GenerationSessionStore(File(file.absolutePath))

        store.update { listOf(sampleSession("s1")) }
        assertEquals(0, store.decodeCountForTest)

        assertEquals(listOf("s1"), store.load().sessions.map { it.id })
        assertEquals(listOf("s1"), store.load().sessions.map { it.id })
        assertEquals(listOf("s1"), siblingStore.load().sessions.map { it.id })
        assertEquals("Repeated loads must hit in-memory cache", 0, store.decodeCountForTest)
        assertEquals("Sibling store for same canonical file must share cache", 0, siblingStore.decodeCountForTest)

        store.update { it + sampleSession("s2") }
        assertEquals(listOf("s1", "s2"), siblingStore.load().sessions.map { it.id })
        assertEquals("Write must keep cache warm without re-decoding", 0, siblingStore.decodeCountForTest)

        val externalCodec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val externalDoc = GenerationSessionDocument(sessions = listOf(sampleSession("ext")))
        val previousModified = file.lastModified()
        file.writeText(externalCodec.encodeToString(externalDoc))
        file.setLastModified(previousModified + 5_000L)

        val reloaded = store.load()
        assertEquals(listOf("ext"), reloaded.sessions.map { it.id })
        assertEquals("External file modification must invalidate cache and re-decode", 1, store.decodeCountForTest)
    }

    @Test fun centerViewModelBecomesReadyBeforeFullChapterListFinishes() = runBlocking {
        val library = mockk<LibraryRepository>(relaxed = true)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val automation = mockk<IllustrationAutomationRepository>(relaxed = true)
        val scheduler = mockk<IllustrationAutomationScheduler>(relaxed = true)
        val defaultsStore = mockk<IllustrationAutomationDefaultsStore>(relaxed = true)
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val directorPresets = mockk<DirectorPresetStore>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        val chaptersGate = CompletableDeferred<List<ChapterEntity>>()

        every { context.filesDir } returns temp.newFolder("files")
        every { runtime.directorPresets } returns directorPresets
        every { directorPresets.load() } returns DirectorPresetFile()
        every { illustrations.observeForBook(7L) } returns flowOf(emptyList())
        every { automation.observeTasks(7L) } returns flowOf(emptyList())
        coEvery { library.getBook(7L) } returns BookEntity(
            id = 7L,
            title = "Long Novel",
            author = "Author",
            coverPath = null,
            epubPath = "",
            sourceType = BookSourceType.TXT,
            importedAt = 1L,
            totalChapters = 1000,
            lastReadChapterIndex = 3,
            maxReachedChapterIndex = 3
        )
        coEvery { library.getChapter(7L, 3) } returns ChapterEntity(
            bookId = 7L,
            chapterIndex = 3,
            title = "Chapter 3",
            href = "",
            charCount = 1200
        )
        coEvery { library.getChapters(7L) } coAnswers { chaptersGate.await() }

        val vm = IllustrationCenterViewModel(
            library, illustrations, automation, scheduler, defaultsStore, runtime, mockk(relaxed = true), context
        )
        vm.open(7L, 3)

        assertTrue("Header must become ready without waiting for full TOC", vm.state.value.ready)
        assertEquals("Long Novel", vm.state.value.bookTitle)
        assertEquals("Chapter 3", vm.state.value.chapterTitle)
        assertTrue("Chapter titles must still be empty while full TOC is loading", vm.state.value.chapterTitles.isEmpty())

        chaptersGate.complete(
            listOf(
                ChapterEntity(bookId = 7L, chapterIndex = 0, title = "Prologue", href = "", charCount = 300),
                ChapterEntity(bookId = 7L, chapterIndex = 3, title = "Chapter 3", href = "", charCount = 1200)
            )
        )
        withContext(Dispatchers.Default) {
            val deadline = System.currentTimeMillis() + 3_000L
            while (vm.state.value.chapterTitles.size < 2 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10L)
            }
        }
        assertEquals(mapOf(0 to "Prologue", 3 to "Chapter 3"), vm.state.value.chapterTitles)
    }

    @Test fun resumeReloadSkipsFirstEntryDebouncesAndSkipsBusyState() {
        assertFalse(shouldReloadOnResume(hasSeenFirstResume = false, isBusy = false, elapsedSinceLastReloadMs = 10_000L))
        assertFalse(shouldReloadOnResume(hasSeenFirstResume = true, isBusy = true, elapsedSinceLastReloadMs = 10_000L))
        assertFalse(
            shouldReloadOnResume(
                hasSeenFirstResume = true,
                isBusy = false,
                elapsedSinceLastReloadMs = RESUME_RELOAD_DEBOUNCE_MS - 1L
            )
        )
        assertTrue(
            shouldReloadOnResume(
                hasSeenFirstResume = true,
                isBusy = false,
                elapsedSinceLastReloadMs = RESUME_RELOAD_DEBOUNCE_MS
            )
        )
    }

    @Test fun sessionRecoveryOnceGuardClaimsEachStoreOnceUntilUnclaimed() {
        val storeKey = "/tmp/test/sessions-v2.json"
        assertTrue(SessionRecoveryOnceGuard.claim(storeKey))
        assertFalse(SessionRecoveryOnceGuard.claim(storeKey))
        SessionRecoveryOnceGuard.unclaim(storeKey)
        assertTrue(SessionRecoveryOnceGuard.claim(storeKey))
    }

    @Test fun sanitizeThrowablePreservesErrorTypesAndStatusCodes() {
        val keys = listOf(keyOne, keyTwo)

        val invalidKey = ImageKeyPoolCoordinator.sanitizeThrowable(
            AiClientException.InvalidKey(401, "rejected $keyOne"), keys
        ) as AiClientException.InvalidKey
        assertEquals(401, invalidKey.code)
        assertFalse(invalidKey.detail.orEmpty().contains(keyOne))
        assertTrue(invalidKey.detail.orEmpty().contains("pst-***1111"))

        val http = ImageKeyPoolCoordinator.sanitizeThrowable(
            AiClientException.Http(403, "forbidden $keyTwo"), keys
        ) as AiClientException.Http
        assertEquals(403, http.code)
        assertFalse(http.detail.orEmpty().contains(keyTwo))
        assertTrue(http.detail.orEmpty().contains("pst-***2222"))

        val rateLimited = ImageKeyPoolCoordinator.sanitizeThrowable(
            AiClientException.RateLimited(retryAfterSeconds = 42L), keys
        ) as AiClientException.RateLimited
        assertEquals(42L, rateLimited.retryAfterSeconds)

        val exhausted = ImageKeyPoolCoordinator.sanitizeThrowable(
            AiClientException.FallbackExhausted(
                original = AiClientException.InvalidKey(401, "bad $keyOne"),
                fallback = AiClientException.Http(402, "quota $keyTwo")
            ),
            keys
        ) as AiClientException.FallbackExhausted
        val orig = exhausted.original as AiClientException.InvalidKey
        val fb = exhausted.fallback as AiClientException.Http
        assertEquals(401, orig.code)
        assertEquals(402, fb.code)
        assertFalse(exhausted.message.orEmpty().contains(keyOne))
        assertFalse(exhausted.message.orEmpty().contains(keyTwo))
    }

    @Test fun trippedKeysAutoRecoverAfterCooldownAndProbeOldestWhenAllTripped() = runBlocking {
        val now = AtomicLong(10_000L)
        val coordinator = ImageKeyPoolCoordinator(
            clock = { now.get() },
            sleeper = { now.addAndGet(it) },
            jitterMillis = { 0L },
            tripCooldownMs = 60_000L
        )
        val attempts = CopyOnWriteArrayList<String>()

        val firstFailure = runCatching {
            coordinator.executeWithKeyPool(
                poolKey = "trip-pool",
                keys = listOf(keyOne, keyTwo),
                provider = ImageApiProvider.NOVELAI,
                baseUrl = "https://image.novelai.net",
                model = "nai-diffusion-4-5-full"
            ) { apiKey, _, _, _ ->
                attempts += apiKey
                if (apiKey == keyOne) {
                    now.set(10_000L)
                    throw AiClientException.InvalidKey(401, "temp auth fail $keyOne")
                }
                now.set(20_000L)
                throw AiClientException.Http(403, "temp forbidden $keyTwo")
            }
        }.exceptionOrNull()
        assertTrue(firstFailure is AiClientException.Http)
        assertEquals(403, (firstFailure as AiClientException.Http).code)
        assertFalse(firstFailure.detail.orEmpty().contains(keyTwo))

        now.set(25_000L)
        val tripped = coordinator.healthSnapshot(listOf(keyOne, keyTwo), ImageApiProvider.NOVELAI, "https://image.novelai.net")
        assertEquals(KeyHealthState.TRIPPED, tripped[0].state)
        assertEquals(401, tripped[0].tripCode)
        assertTrue(tripped[0].remainingCooldownSeconds > 0)
        assertEquals(KeyHealthState.TRIPPED, tripped[1].state)
        assertEquals(403, tripped[1].tripCode)

        val probed = CopyOnWriteArrayList<String>()
        val recovered = coordinator.executeWithKeyPool(
            poolKey = "trip-pool",
            keys = listOf(keyOne, keyTwo),
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "nai-diffusion-4-5-full"
        ) { apiKey, _, _, _ ->
            probed += apiKey
            "recovered-on-$apiKey"
        }
        assertEquals("Oldest tripped key must be probed when all keys are tripped", listOf(keyOne), probed)
        assertEquals("recovered-on-$keyOne", recovered)

        now.set(85_000L)
        val afterCooldown = coordinator.healthSnapshot(listOf(keyOne, keyTwo), ImageApiProvider.NOVELAI, "https://image.novelai.net")
        assertEquals(KeyHealthState.READY, afterCooldown[0].state)
        assertEquals(KeyHealthState.READY, afterCooldown[1].state)
    }

    @Test fun concurrentWaiterRechecksTripStateAfterAcquiringPermitAndSwitchesKey() = runBlocking {
        val coordinator = ImageKeyPoolCoordinator(
            jitterMillis = { 0L },
            tripCooldownMs = 60_000L
        )
        val keyOneCalls = AtomicInteger(0)
        val keyTwoCalls = AtomicInteger(0)
        val job0Started = CompletableDeferred<Unit>()
        val job1Started = CompletableDeferred<Unit>()
        val releaseJob0 = CompletableDeferred<Unit>()
        val releaseJob1 = CompletableDeferred<Unit>()

        val job0 = async(Dispatchers.Default) {
            runCatching {
                coordinator.executeWithKeyPool(
                    poolKey = "job0-pool",
                    keys = listOf(keyOne),
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://image.novelai.net",
                    model = "nai-diffusion-4-5-full",
                    globalConcurrency = 1
                ) { apiKey, _, _, _ ->
                    keyOneCalls.incrementAndGet()
                    job0Started.complete(Unit)
                    releaseJob0.await()
                    throw AiClientException.InvalidKey(401, "revoked $apiKey")
                }
            }
        }
        job0Started.await()

        val job1 = async(Dispatchers.Default) {
            coordinator.executeWithKeyPool(
                poolKey = "job1-pool",
                keys = listOf(keyTwo),
                provider = ImageApiProvider.NOVELAI,
                baseUrl = "https://image.novelai.net",
                model = "nai-diffusion-4-5-full",
                globalConcurrency = 1
            ) { _, _, _, _ ->
                keyTwoCalls.incrementAndGet()
                job1Started.complete(Unit)
                releaseJob1.await()
                "ok-job1"
            }
        }
        job1Started.await()

        val job2 = async(Dispatchers.Default) {
            coordinator.executeWithKeyPool(
                poolKey = "race-pool",
                keys = listOf(keyOne, keyTwo),
                provider = ImageApiProvider.NOVELAI,
                baseUrl = "https://image.novelai.net",
                model = "nai-diffusion-4-5-full",
                globalConcurrency = 2
            ) { apiKey, _, _, _ ->
                if (apiKey == keyOne) {
                    keyOneCalls.incrementAndGet()
                    error("keyOne must not be called again after tripping during permit wait")
                }
                keyTwoCalls.incrementAndGet()
                "ok-job2"
            }
        }
        delay(60L)
        releaseJob0.complete(Unit)
        releaseJob1.complete(Unit)

        val job0Error = job0.await().exceptionOrNull() as AiClientException.InvalidKey
        assertEquals(401, job0Error.code)
        assertFalse(job0Error.detail.orEmpty().contains(keyOne))
        assertEquals("ok-job1", job1.await())
        assertEquals("ok-job2", job2.await())
        assertEquals("Tripped key must not be retried by queued waiter", 1, keyOneCalls.get())
        assertEquals(2, keyTwoCalls.get())
    }
}
