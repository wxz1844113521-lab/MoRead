package com.mozhi.reader.ai.novel

import android.app.Application
import android.graphics.Bitmap
import androidx.room.Room
import com.mozhi.reader.ai.client.*
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.*
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Real routing, billing, HTTP serialization and local image storage; no external network. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ImageRoutingRegressionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: MoReadDatabase
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = mockk<ImageApiSettingsStore>()
    private val library = mockk<LibraryRepository>()
    private lateinit var clients: AiClientFactory
    private lateinit var media: AiMediaGenerationService
    private lateinit var repository: NovelWorkbenchRepository
    private lateinit var queue: IllustrationQueue
    private val requests = CopyOnWriteArrayList<JsonObject>()
    private var failHttp = false
    private var configs = listOf("a", "b", "c").map {
        ImageApiSettings(baseUrl = "https://$it.test/v1", model = "model-$it", activePresetId = it)
    }
    private var dispatch = ImageGenerationDispatchSettings(true, setOf("b", "c"), 3)

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MoReadDatabase::class.java).build()
        val book = BookEntity(8, "Fixture", "", null, "", BookSourceType.TXT, 1,
            totalChapters = 1, maxReachedChapterIndex = 0, maxReachedCharOffset = 100)
        db.bookDao().insertBook(book)
        coEvery { library.getBook(8) } returns book
        coEvery { library.bookTextRevision(8) } returns "v1"
        coEvery { library.getChapter(8, 0) } returns ChapterEntity(bookId = 8,
            chapterIndex = 0, title = "Fixture", href = "", charCount = 6)
        coEvery { library.readChapterText(8, any()) } returns "source"
        every { settings.presets } answers { flowOf(configs.mapNotNull { cfg ->
            cfg.activePresetId?.let { id -> ImageApiPreset(id, id, cfg.provider,
                ImageProviderProfile(baseUrl = cfg.baseUrl, model = cfg.model, sfwOnly = cfg.sfwOnly)) }
        }) }
        coEvery { settings.current() } answers { configs.first() }
        coEvery { settings.settingsForPreset(any()) } answers { configs.firstOrNull { it.activePresetId == firstArg<String>() } }
        coEvery { settings.migrateCredentials(any()) } just Runs
        coEvery { settings.currentGenerationDispatchSettings() } answers { dispatch }
        val keys = mockk<ApiKeyStore>()
        every { keys.get(any()) } returns "local-fixture-only"
        val png = ByteArrayOutputStream().also { output ->
            Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888).also {
                it.compress(Bitmap.CompressFormat.PNG, 100, output); it.recycle()
            }
        }.toByteArray()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
            val response = if (failHttp) """{"error":{"message":"fixture unavailable"}}"""
                else """{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(png)}"}]}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (failHttp) 503 else 200).message(if (failHttp) "Unavailable" else "OK")
                .body(response.toResponseBody("application/json".toMediaType())).build()
        }.build()
        clients = AiClientFactory(mockk(), mockk(), mockk(), settings, keys, http, mockk())
        val reader = mockk<ReaderSettingsRepository>(relaxed = true)
        every { reader.settings } returns flowOf(ReaderSettings())
        val composer = mockk<ImagePromptComposer>()
        val consistency = ImageConsistencyRepository(db, library, mockk(), reader, clients, settings, composer, context)
        val images = IllustrationRepository(context, db.illustrationDao(), reader)
        val storage = mockk<ImageStorageSettingsStore>()
        coEvery { storage.current() } returns ImageStorageSettings(ImageStorageQuality.PNG)
        media = AiMediaGenerationService(
            context, clients, composer, images, mockk(), consistency, storage, settings,
            IllustrationExecutionSettingsStore.inMemory(), scope
        )
        repository = NovelWorkbenchRepository(context, db, library, mockk(), images, consistency,
            mockk(), media, settings, ImageGenerationChannelResolver(clients, settings), mockk())
        queue = IllustrationQueue(db, library, consistency, media, settings,
            ImageGenerationChannelResolver(clients, settings), scope)
        mockkObject(NovelWorkbenchWorker.Companion)
        every { NovelWorkbenchWorker.enqueue(any(), any()) } just Runs
        Unit
    }

    @After fun close() {
        File(context.filesDir, "illustrations/8").deleteRecursively()
        db.close(); scope.cancel(); unmockkObject(NovelWorkbenchWorker.Companion)
    }

    private fun item(id: String, kind: String = "BACKGROUND") = GenerationPlanItem(
        NovelWorkbenchTaskEntity(id, 8, 0, kind, id, "Fixture", prompt = "scenery, forest",
            sourceRevision = "v1", createdAt = 1, updatedAt = 1),
        GenerationDraft(id, "scenery, forest", presetId = "a", size = "1536x1024", automaticRouting = true)
    )

    private fun queueRow(recipe: ImageRecipe = ImageRecipe(promptOverride = "scenery, forest",
        shot = ShotSpec(action = "scenery, forest"), automaticRouting = true)) =
        IllustrationQueueEntity("queue-fixture", 8, 0, "source", recipe.encode(), createdAt = 1)

    private suspend fun queueDone() = withTimeout(10_000) { queue.running.first { it.isEmpty() } }

    @Test fun unnamedChannelRetryCannotFollowChangedCurrentConfiguration() = runBlocking {
        configs = listOf(configs.first().copy(activePresetId = null))
        dispatch = dispatch.copy(presetIds = emptySet())
        failHttp = true
        queue.enqueue(listOf(queueRow()))
        queue.start(8); queueDone()
        val failed = db.imageConsistencyDao().queue(8).single()
        assertEquals("failed", failed.status)
        assertEquals(1, requests.size)
        assertTrue(ImageRecipeCodec.decode(failed.recipeJson)!!.generationChannelBound)

        configs = listOf(configs.first().copy(baseUrl = "https://replacement.test/v1",
            model = "replacement-model", activePresetId = "replacement"))
        failHttp = false
        queue.retry(failed); queueDone()

        val retried = db.imageConsistencyDao().queue(8).single()
        assertEquals("failed", retried.status)
        assertEquals(1, requests.size)
        assertNull(ImageRecipeCodec.decode(retried.recipeJson)!!.generationChannelPresetId)
    }

    @Test fun legacyBoundUnnamedChannelWithoutRecoverableIdentityFailsBeforeHttp() = runBlocking {
        val failed = queueRow(ImageRecipe(promptOverride = "scenery, forest",
            shot = ShotSpec(action = "scenery, forest"), automaticRouting = true,
            generationChannelBound = true)).copy(status = "failed")
        db.imageConsistencyDao().saveQueue(failed)
        queue.retry(failed); queueDone()

        assertEquals("failed", db.imageConsistencyDao().queue(8).single().status)
        assertTrue(requests.isEmpty())
    }

    @Test fun unchangedUnnamedChannelCanRetryAfterDispatchIsDisabled() = runBlocking {
        configs = listOf(configs.first().copy(activePresetId = null))
        dispatch = dispatch.copy(presetIds = emptySet())
        failHttp = true
        queue.enqueue(listOf(queueRow()))
        queue.start(8); queueDone()
        val failed = db.imageConsistencyDao().queue(8).single()
        val bound = ImageRecipeCodec.decode(failed.recipeJson)!!
        assertEquals("failed", failed.status)
        assertNull(bound.generationChannelPresetId)
        assertTrue(bound.generationChannelConfigHash.matches(Regex("[0-9a-f]{64}")))

        dispatch = dispatch.copy(enabled = false)
        failHttp = false
        queue.retry(failed); queueDone()

        val done = db.imageConsistencyDao().queue(8).single()
        assertEquals(done.error, "done", done.status)
        assertEquals(listOf("model-a", "model-a"), requests.map { it.getValue("model").jsonPrimitive.content })
        assertNull(ImageRecipeCodec.decode(done.recipeJson)!!.generationChannelPresetId)
    }

    @Test fun changedNamedConfigurationCannotReuseQueueBinding() = runBlocking {
        failHttp = true
        queue.enqueue(listOf(queueRow()))
        queue.start(8); queueDone()
        val failed = db.imageConsistencyDao().queue(8).single()
        assertEquals("failed", failed.status)
        assertEquals(1, requests.size)

        configs = configs.map { if (it.activePresetId == "a") it.copy(baseUrl = "https://replacement.test/v1") else it }
        failHttp = false
        queue.retry(failed); queueDone()

        assertEquals("failed", db.imageConsistencyDao().queue(8).single().status)
        assertEquals(1, requests.size)
    }

    @Test fun boundNamedRetryAfterDispatchIsDisabledUsesOriginalChannelThroughRealService() = runBlocking {
        failHttp = true
        queue.enqueue(listOf(queueRow().let { it.copy(recipeJson = ImageRecipeCodec.decode(it.recipeJson)!!
            .copy(generationChannelPresetId = "b").encode()) }))
        queue.start(8); queueDone()
        val failed = db.imageConsistencyDao().queue(8).single()
        assertEquals("failed", failed.status)
        assertEquals(listOf("model-b"), requests.map { it.getValue("model").jsonPrimitive.content })

        dispatch = dispatch.copy(enabled = false)
        failHttp = false
        queue.retry(failed); queueDone()

        val done = db.imageConsistencyDao().queue(8).single()
        assertEquals(done.error, "done", done.status)
        assertEquals(listOf("model-b", "model-b"), requests.map { it.getValue("model").jsonPrimitive.content })
        assertEquals("b", ImageRecipeCodec.decode(done.recipeJson)!!.generationChannelPresetId)
        assertTrue(ImageRecipeCodec.decode(done.recipeJson)!!.automaticRouting)
    }

    @Test fun relayAllowsBackgroundAutomationWhileOfficialPaidStillPauses() = runBlocking {
        configs = listOf(
            ImageApiSettings(baseUrl = "https://relay.test/v1", model = "nai-diffusion-4-5-full", activePresetId = "a"),
            ImageApiSettings(provider = ImageApiProvider.NOVELAI, baseUrl = "https://image.novelai.net",
                model = "nai-diffusion-4-5-full", size = "1024x1536", steps = 35, freeTierOnly = false, activePresetId = "official")
        )
        dispatch = dispatch.copy(presetIds = emptySet())
        val planned = item("confirmed")
        repository.submit(listOf(planned), billingConfirmed = true)
        repository.run(8)
        val result = db.novelWorkbenchDao().task("confirmed")!!
        assertEquals(result.error, "REVIEW", result.status)
        assertEquals(1, requests.size)

        val relayBackground = runCatching { media.generateIllustration(8, null, null, "", "scenery, forest", null,
            persist = false,
            recipe = ImageRecipe(promptOverride = "scenery, forest", automaticRouting = true),
            resolvedClient = clients.imageGeneration("a"), automation = true) }
        assertTrue(relayBackground.exceptionOrNull()?.message, relayBackground.isSuccess)
        assertEquals(2, requests.size)

        val officialBackground = runCatching { media.generateIllustration(8, null, null, "", "scenery, forest", null,
            persist = false,
            recipe = ImageRecipe(promptOverride = "scenery, forest", automaticRouting = true),
            resolvedClient = clients.imageGeneration("official"), automation = true) }
        assertTrue(officialBackground.exceptionOrNull() is IllegalStateException)
        assertEquals(2, requests.size)
    }

    @Test fun interleavedPurposePoolsEachRotateAcrossTheirOwnModels() = runBlocking {
        dispatch = dispatch.copy(routing = ImageRoutingSettings(purposes = mapOf(
            ImagePurpose.BACKGROUND to ImagePurposeRule(true, setOf("a", "b")),
            ImagePurpose.SPRITE to ImagePurposeRule(true, setOf("c"))
        )))
        repository.submit(listOf(item("bg-1"), item("sprite-1", "SPRITE"), item("bg-2"), item("sprite-2", "SPRITE")), true)
        val background = db.novelWorkbenchDao().tasks(8).filter { it.kind == "BACKGROUND" }
        assertEquals(setOf("a", "b"), background.map { ImageRecipeCodec.decode(it.recipeJson)!!.generationChannelPresetId }.toSet())
        repository.run(8)
        assertTrue(db.novelWorkbenchDao().tasks(8).all { it.status == "REVIEW" })
        assertEquals(setOf("model-a", "model-b", "model-c"), requests.map { it.getValue("model").jsonPrimitive.content }.toSet())
    }

    @Test fun knownSfwServicesCannotBeEnabledForNsfwByAnAccidentalAllowlist() = runBlocking {
        configs = listOf(
            configs[0].copy(baseUrl = "https://ai01.teleapi.top/draw-api/v1"),
            configs[1].copy(baseUrl = "https://imageic-online-free.rros.de5.net/draw/api/v1/images/generations"),
            configs[2].copy(baseUrl = "https://mengmaai.pro")
        )
        dispatch = dispatch.copy(routing = ImageRoutingSettings(nsfwPresetIds = setOf("a", "b", "c")))
        val nsfw = item("blocked").let { it.copy(draft = it.draft.copy(nsfw = true)) }
        assertTrue(runCatching { repository.submit(listOf(nsfw), true) }.isFailure)
        for (cfg in configs) {
            assertTrue(runCatching { media.generateIllustration(8, null, null, "", "fixture", null,
                recipe = ImageRecipe(promptOverride = "fixture", nsfw = true),
                resolvedClient = clients.imageGeneration(cfg.activePresetId!!)) }.isFailure)
        }
        assertTrue(requests.isEmpty())
    }

    @Test fun knownSfwHostnameAliasesCannotBypassRestrictionsBeforeHttp() = runBlocking {
        configs = listOf(
            configs[0].copy(baseUrl = "https://AI01.TELEAPI.TOP./draw-api/v1"),
            configs[1].copy(baseUrl = "https://imageic-online-free.rros.de5.net./draw/api/v1/images/generations"),
            configs[2].copy(baseUrl = "https://%6dengmaai.pro/v1")
        )
        dispatch = dispatch.copy(routing = ImageRoutingSettings(nsfwPresetIds = setOf("a", "b", "c")))
        val nsfw = item("alias-blocked").let { it.copy(draft = it.draft.copy(nsfw = true)) }
        assertTrue(runCatching { repository.submit(listOf(nsfw), true) }.isFailure)
        for (cfg in configs) {
            assertTrue(runCatching { media.generateIllustration(8, null, null, "", "fixture", null,
                recipe = ImageRecipe(promptOverride = "fixture", nsfw = true),
                resolvedClient = clients.imageGeneration(cfg.activePresetId!!)) }.isFailure)
        }
        assertTrue(requests.isEmpty())
    }

    @Test fun directServiceInterleavesPurposePoolsWithoutStarvingSecondBackgroundModel() = runBlocking {
        dispatch = dispatch.copy(routing = ImageRoutingSettings(purposes = mapOf(
            ImagePurpose.BACKGROUND to ImagePurposeRule(true, setOf("a", "b")),
            ImagePurpose.SPRITE to ImagePurposeRule(true, setOf("c"))
        )))
        for (purpose in listOf(ImagePurpose.BACKGROUND, ImagePurpose.SPRITE, ImagePurpose.BACKGROUND, ImagePurpose.SPRITE)) {
            media.generateIllustration(8, null, null, "", "scenery, forest", null, persist = false,
                recipe = ImageRecipe(promptOverride = "scenery, forest", automaticRouting = true, purpose = purpose))
        }
        assertEquals(listOf("model-a", "model-c", "model-b", "model-c"), requests.map { it.getValue("model").jsonPrimitive.content })
    }

    @Test fun newlyDeclaredSfwRestrictionIsRecheckedImmediatelyBeforeSending() = runBlocking {
        dispatch = dispatch.copy(routing = ImageRoutingSettings(nsfwPresetIds = setOf("a")))
        val resolved = clients.imageGeneration("a")
        var checks = 0
        val result = runCatching {
            media.generateIllustration(8, null, null, "", "fixture", null, persist = false,
                recipe = ImageRecipe(promptOverride = "fixture", nsfw = true), resolvedClient = resolved,
                beforePaidRequest = {
                    if (++checks == 4) configs = configs.map { it.copy(sfwOnly = true) }
                    true
                })
        }
        assertEquals(4, checks)
        assertTrue(result.isFailure)
        assertTrue(requests.isEmpty())
    }

    @Test fun boundAutomaticRecipeKeepsItsChannelWhileNewRequestsStillRotate() = runBlocking {
        val bound = ImageRecipe(promptOverride = "scenery, forest", automaticRouting = true,
            generationChannelPresetId = "b", generationChannelBound = true)
        repeat(2) {
            media.generateIllustration(8, null, null, "", "scenery, forest", null, persist = false, recipe = bound)
        }
        media.generateIllustration(8, null, null, "", "scenery, forest", null, persist = false,
            recipe = bound.copy(generationChannelBound = false, generationChannelPresetId = null))
        assertEquals(listOf("model-b", "model-b", "model-a"), requests.map { it.getValue("model").jsonPrimitive.content })
    }

    @Test fun scheduledAutomaticClientIsBlockedWhenDispatchWasRevoked() = runBlocking {
        val resolved = clients.imageGeneration("b")
        dispatch = dispatch.copy(enabled = false)
        assertTrue(runCatching {
            media.generateIllustration(8, null, null, "", "scenery, forest", null, persist = false,
                recipe = ImageRecipe(promptOverride = "scenery, forest", automaticRouting = true,
                    generationChannelPresetId = "b", generationChannelBound = true), resolvedClient = resolved)
        }.isFailure)
        assertTrue(requests.isEmpty())
    }
}
