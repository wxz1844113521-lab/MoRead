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
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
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

/** Real submit/snapshot/restore/client/PNG path; all HTTP stays inside an interceptor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ImageRoutingIntegrationTest {
    @Test fun threeDifferentModelsReceiveSerializedRequestsAndSfwChannelsRejectNsfwBeforeSending() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, MoReadDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        mockkObject(NovelWorkbenchWorker.Companion)
        every { NovelWorkbenchWorker.enqueue(any(), any()) } just Runs
        try {
            val book = BookEntity(7, "Fixture", "", null, "", BookSourceType.TXT, 1,
                totalChapters = 1, maxReachedChapterIndex = 0, maxReachedCharOffset = 100)
            db.bookDao().insertBook(book)
            val library = mockk<LibraryRepository>()
            coEvery { library.getBook(7) } returns book
            coEvery { library.bookTextRevision(7) } returns "v1"
            val configs = listOf(
                ImageApiSettings(baseUrl = "https://one.test/draw-api/v1", model = "xiadeng-image-1", activePresetId = "a"),
                ImageApiSettings(baseUrl = "https://two.test/draw/api/v1/images/generations", model = "", activePresetId = "b"),
                ImageApiSettings(baseUrl = "https://three.test", model = "gpt-image-2.6-flare", activePresetId = "c")
            )
            val settings = mockk<ImageApiSettingsStore>()
            every { settings.presets } returns flowOf(configs.map { cfg -> ImageApiPreset(cfg.activePresetId!!, cfg.activePresetId,
                cfg.provider, ImageProviderProfile(baseUrl = cfg.baseUrl, model = cfg.model)) })
            coEvery { settings.current() } returns configs.first()
            coEvery { settings.settingsForPreset(any()) } answers { configs.first { it.activePresetId == firstArg<String>() } }
            coEvery { settings.migrateCredentials(any()) } just Runs
            var dispatch = ImageGenerationDispatchSettings(true, setOf("b", "c"), 3)
            coEvery { settings.currentGenerationDispatchSettings() } answers { dispatch }
            val keys = mockk<ApiKeyStore>()
            every { keys.get(any()) } returns "local-fixture-only"
            val png = ByteArrayOutputStream().also { output ->
                Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888).also { bitmap ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); bitmap.recycle()
                }
            }.toByteArray()
            val received = CopyOnWriteArrayList<Pair<String, JsonObject>>()
            val inFlight = AtomicInteger()
            val peakInFlight = AtomicInteger()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                peakInFlight.accumulateAndGet(inFlight.incrementAndGet(), ::maxOf)
                try {
                    received += request.url.encodedPath to Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
                    Thread.sleep(40)
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(png)}"}]}""".toResponseBody("application/json".toMediaType())).build()
                } finally { inFlight.decrementAndGet() }
            }.build()
            val clients = AiClientFactory(mockk(), mockk(), mockk(), settings, keys, http, mockk())
            val readerSettings = mockk<ReaderSettingsRepository>(relaxed = true)
            every { readerSettings.settings } returns flowOf(ReaderSettings())
            val composer = mockk<ImagePromptComposer>()
            val consistency = ImageConsistencyRepository(db, library, mockk(), readerSettings, clients, settings, composer, context)
            val images = IllustrationRepository(context, db.illustrationDao(), readerSettings)
            val storage = mockk<ImageStorageSettingsStore>()
            coEvery { storage.current() } returns ImageStorageSettings(ImageStorageQuality.PNG)
            val media = AiMediaGenerationService(
                context, clients, composer, images, mockk(), consistency, storage, settings,
                IllustrationExecutionSettingsStore.inMemory(), scope
            )
            val repository = NovelWorkbenchRepository(context, db, library, mockk(), images, consistency,
                mockk(), media, settings, ImageGenerationChannelResolver(clients, settings), mockk())
            val task = NovelWorkbenchTaskEntity("routing", 7, 0, "BACKGROUND", "place", "Landscape",
                prompt = "quiet landscape", sourceRevision = "v1", createdAt = 1, updatedAt = 1)
            val draft = GenerationDraft(task.id, "ordinary landscape, no people, no text", presetId = "a",
                size = "1536x1024", count = 3, automaticRouting = true)
            repository.submit(listOf(GenerationPlanItem(task, draft)), true)
            repository.run(7)
            val tasks = db.novelWorkbenchDao().tasks(7)
            assertEquals(listOf("REVIEW", "REVIEW", "REVIEW"), tasks.map { it.status })
            assertEquals(3, received.size)
            assertTrue("不同模型端点应允许并行请求，实际 peak=${peakInFlight.get()}", peakInFlight.get() in 2..3)
            assertEquals(setOf("xiadeng-image-1", null, "gpt-image-2.6-flare"), received.map { it.second["model"]?.jsonPrimitive?.content }.toSet())
            assertEquals(setOf("/draw-api/v1/images/generations", "/draw/api/v1/images/generations", "/v1/images/generations"), received.map { it.first }.toSet())
            received.forEach { (_, body) ->
                assertEquals(if (body["model"]?.jsonPrimitive?.content == "xiadeng-image-1") "16*9" else "1536x1024",
                    body["size"]!!.jsonPrimitive.content)
            }
            val actual = tasks.map { WorkbenchCandidate.decode(it.candidateJson)!! }
            actual.forEach { candidate ->
                val recipe = ImageRecipeCodec.decode(candidate.recipeJson)!!
                assertNull(recipe.seed)
                assertEquals(ImagePurpose.BACKGROUND, recipe.purpose)
            }
            // All three fixture services are SFW only under blacklist routing.
            dispatch = dispatch.copy(routing = ImageRoutingSettings(sfwOnlyPresetIds = setOf("a", "b", "c")))
            val blockedTask = task.copy(id = "nsfw")
            assertTrue(runCatching { repository.submit(listOf(GenerationPlanItem(blockedTask, draft.copy(taskId = "nsfw", nsfw = true))), true) }.isFailure)
            assertTrue(runCatching { media.generateIllustration(7, null, null, "", "scene", null,
                recipe = ImageRecipe(nsfw = true, backend = "xiadeng-image-1"), resolvedClient = clients.imageGeneration("a")) }.isFailure)
            assertEquals(3, received.size)
            // Purpose pool and SFW blacklist both apply when dispatch is enabled.
            dispatch = dispatch.copy(routing = ImageRoutingSettings(
                mapOf(ImagePurpose.BACKGROUND to ImagePurposeRule(true, setOf("b"))),
                sfwOnlyPresetIds = setOf("a", "b", "c")))
            assertTrue(runCatching { repository.submit(listOf(GenerationPlanItem(blockedTask, draft.copy(taskId = "nsfw", nsfw = true))), true) }.isFailure)
            assertEquals(3, received.size)
            // Fixed history restores its original preset even when another one is active.
            val fixed = ImageRecipe(promptOverride = "ordinary landscape", backend = "gpt-image-2.6-flare",
                generationChannelPresetId = "c", exactRequest = true, size = "1536x1024")
            val restored = media.generateIllustration(7, null, null, "", "ordinary landscape", null,
                persist = false, recipe = fixed)
            assertEquals("gpt-image-2.6-flare", received.last().second["model"]!!.jsonPrimitive.content)
            assertEquals(4, received.size)
            // An enabled empty purpose pool must fail before any network call.
            dispatch = dispatch.copy(routing = ImageRoutingSettings(mapOf(ImagePurpose.BACKGROUND to ImagePurposeRule(true))))
            assertTrue(runCatching { media.generateIllustration(7, null, null, "", "landscape", null,
                recipe = fixed.copy(purpose = ImagePurpose.BACKGROUND, automaticRouting = true)) }.isFailure)
            // A revocation while preparing the request is checked again at the send boundary.
            dispatch = dispatch.copy(routing = ImageRoutingSettings(sfwOnlyPresetIds = emptySet()))
            var checks = 0
            assertTrue(runCatching { media.generateIllustration(7, null, null, "", "ordinary landscape", null,
                recipe = fixed.copy(nsfw = true), beforePaidRequest = {
                    if (++checks == 3) dispatch = dispatch.copy(routing = ImageRoutingSettings(sfwOnlyPresetIds = setOf("c")))
                    true
                }) }.isFailure)
            assertEquals(4, received.size)
            // With dispatch disabled, automation still checks the final resolved provider's
            // billing policy, not an unrelated current OpenAI configuration.
            val officialClient = mockk<ImageGenerationClient>()
            every { officialClient.capabilities } returns ImageCapabilities(tags = true, seed = true)
            val officialPaid = ResolvedImageGeneration(officialClient, "NovelAI official", presetId = "official", settings =
                ImageApiSettings(ImageApiProvider.NOVELAI, "https://image.novelai.net", "nai-diffusion-4-5-full",
                    size = "1024x1536", steps = 35, freeTierOnly = false))
            dispatch = dispatch.copy(enabled = false, routing = ImageRoutingSettings())
            val billingError = runCatching { media.generateIllustration(7, null, null, "", "ordinary landscape", null,
                recipe = ImageRecipe(promptOverride = "ordinary landscape"), resolvedClient = officialPaid, automation = true) }.exceptionOrNull()
            assertTrue(billingError is IllegalStateException)
            assertEquals(context.getString(com.mozhi.reader.R.string.image_billing_automation_paused,
                officialPaid.settings!!.billingDecision(officialPaid.settings.effectiveSize).summary), billingError!!.message)
            coVerify(exactly = 0) { officialClient.generateImages(any<ImageRequest>()) }
            assertEquals(4, received.size)
            // A saved current profile on an automatic recipe is only a preference.
            // Three requests must fan out across the SFW pool instead of sticking to "a".
            dispatch = dispatch.copy(enabled = true, routing = ImageRoutingSettings())
            val autoBound = ImageRecipe(
                promptOverride = "ordinary landscape",
                generationChannelPresetId = "a",
                automaticRouting = true
            )
            val autoResults = (0 until 3).map {
                media.generateIllustration(7, null, null, "", "ordinary landscape", null,
                    persist = false, recipe = autoBound)
            }
            assertEquals(7, received.size)
            assertEquals(
                setOf("xiadeng-image-1", null, "gpt-image-2.6-flare"),
                received.takeLast(3).map { it.second["model"]?.jsonPrimitive?.content }.toSet()
            )
            // Pre-snapshot rows created by older versions must use the purpose pool too.
            dispatch = dispatch.copy(routing = ImageRoutingSettings(purposes = mapOf(
                ImagePurpose.BACKGROUND to ImagePurposeRule(enabled = true, presetIds = setOf("a", "b")),
                ImagePurpose.SPRITE to ImagePurposeRule(enabled = true, presetIds = setOf("c"))
            )))
            // Before routing intent was persisted, the selected backend was saved on the recipe.
            // Recovering automatic routing must release that old model-family constraint.
            val preDispatchRecipe = JsonObject(Json.parseToJsonElement(ImageRecipe(
                backend = "NovelAI nai-diffusion-4-5-full", generationChannelPresetId = "a",
                promptOverride = "ordinary landscape"
            ).encode()).jsonObject - "automaticRouting").toString()
            val legacyTasks = listOf(
                task.copy(id = "legacy-bg-1", kind = "BACKGROUND", recipeJson = ImageRecipe(
                    generationChannelPresetId = "a", purpose = ImagePurpose.GENERAL, automaticRouting = true
                ).encode()),
                task.copy(id = "legacy-bg-2", kind = "BACKGROUND", recipeJson = preDispatchRecipe),
                task.copy(id = "legacy-sprite", kind = "SPRITE", recipeJson = ImageRecipe(
                    generationChannelPresetId = "a", purpose = ImagePurpose.GENERAL, automaticRouting = true
                ).encode())
            )
            legacyTasks.forEach { db.novelWorkbenchDao().saveTask(it) }
            repository.run(7)
            val legacyRows = db.novelWorkbenchDao().tasks(7).filter { it.id.startsWith("legacy-") }
            assertEquals(listOf("REVIEW", "REVIEW", "REVIEW"), legacyRows.map { it.status })
            val legacyRecipes = legacyRows.associate { row ->
                row.id to ImageRecipeCodec.decode(WorkbenchCandidate.decode(row.candidateJson)!!.recipeJson)!!
            }
            assertEquals(setOf("a", "b"), legacyRecipes.filterKeys { it.startsWith("legacy-bg-") }
                .values.mapNotNull { it.generationChannelPresetId }.toSet())
            assertEquals("c", legacyRecipes.getValue("legacy-sprite").generationChannelPresetId)
            assertTrue(legacyRecipes.filterKeys { it.startsWith("legacy-bg-") }.values
                .all { it.purpose == ImagePurpose.BACKGROUND && it.automaticRouting })
            assertEquals(ImagePurpose.SPRITE, legacyRecipes.getValue("legacy-sprite").purpose)
            assertEquals(10, received.size)
            assertEquals(setOf("xiadeng-image-1", null, "gpt-image-2.6-flare"),
                received.takeLast(3).map { it.second["model"]?.jsonPrimitive?.content }.toSet())
            // The three supplied profiles are all SFW-only. A legacy NSFW row has no eligible lane.
            dispatch = dispatch.copy(routing = dispatch.routing.copy(sfwOnlyPresetIds = setOf("a", "b", "c")))
            val blockedLegacyNsfw = task.copy(id = "legacy-nsfw", kind = "BACKGROUND", recipeJson = ImageRecipe(
                generationChannelPresetId = "a", automaticRouting = true, nsfw = true
            ).encode())
            db.novelWorkbenchDao().saveTask(blockedLegacyNsfw)
            repository.run(7)
            assertEquals("FAILED", db.novelWorkbenchDao().task(blockedLegacyNsfw.id)!!.status)
            assertEquals(10, received.size)
            // A saved automatic queue recipe must become a single-channel request when the
            // global switch is turned off after the row was created. Keep the old preset as
            // its fallback and verify the media service does not re-expand the pool.
            dispatch = dispatch.copy(enabled = false)
            repeat(2) {
                media.generateIllustration(7, null, null, "", "ordinary landscape", null,
                    persist = false, recipe = autoBound, automation = true)
            }
            assertEquals(12, received.size)
            assertTrue("不同模型端点应允许并行请求，实际 peak=${peakInFlight.get()}", peakInFlight.get() in 2..3)
            assertEquals(0, inFlight.get())
            assertEquals(setOf("xiadeng-image-1"), received.takeLast(2)
                .map { it.second["model"]?.jsonPrimitive?.content }.toSet())
            (actual.map { it.imagePath } + restored.imagePath).forEach { path ->
                java.io.File(path).delete(); java.io.File(path + ".recipe.json").delete()
            }
            legacyRows.forEach { row ->
                val image = WorkbenchCandidate.decode(row.candidateJson)!!
                java.io.File(image.imagePath).delete(); java.io.File(image.imagePath + ".recipe.json").delete()
            }
            autoResults.forEach { result ->
                java.io.File(result.imagePath).delete(); java.io.File(result.imagePath + ".recipe.json").delete()
            }
        } finally { db.close(); scope.cancel(); unmockkObject(NovelWorkbenchWorker.Companion) }
    }
}
