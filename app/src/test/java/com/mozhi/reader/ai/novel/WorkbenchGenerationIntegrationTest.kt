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
import com.mozhi.reader.core.speech.TtsSettingsStore
import io.mockk.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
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

/** Runs the real draft -> snapshot -> client payload -> PNG -> Room -> reader path, with HTTP intercepted locally. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WorkbenchGenerationIntegrationTest {
    @Test fun editedParametersReachClientAndAcceptedInlineImageSurvivesHistoryCleanupAndReopen() = verifyFlow(true)
    @Test fun recipePreservesParametersWhenEmbeddedMetadataIsDisabled() = verifyFlow(false)

    private fun verifyFlow(writeParameters: Boolean) = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dbName = "workbench-wire-${System.nanoTime()}.db"
        var db = Room.databaseBuilder(context, MoReadDatabase::class.java, dbName).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        mockkObject(NovelWorkbenchWorker.Companion)
        every { NovelWorkbenchWorker.enqueue(any(), any()) } just Runs
        try {
            val book = BookEntity(7, "Fixture", "", null, "", BookSourceType.TXT, 1,
                totalChapters = 30, lastReadChapterIndex = 29, lastReadCharOffset = 30,
                maxReachedChapterIndex = 29, maxReachedCharOffset = 30)
            db.bookDao().insertBook(book)
            val library = mockk<LibraryRepository>()
            coEvery { library.getBook(7) } returns book
            coEvery { library.bookTextRevision(7) } returns "fixture-v1"
            val readerSettings = mockk<ReaderSettingsRepository>(relaxed = true)
            every { readerSettings.settings } returns flowOf(ReaderSettings())
            val imageSettings = mockk<ImageApiSettingsStore>()
            val cfg = ImageApiSettings(ImageApiProvider.SD_WEBUI, "http://127.0.0.1:7860", "chosen-checkpoint",
                size = "832x1216", positivePrompt = "global prompt must not be appended", negativePrompt = "global negative",
                steps = 22, sampler = "DPM++ 2M", scale = 6.5f, activePresetId = "local")
            every { imageSettings.presets } returns flowOf(listOf(ImageApiPreset("local", "Local fake", cfg.provider,
                ImageProviderProfile(baseUrl = cfg.baseUrl, model = cfg.model))))
            coEvery { imageSettings.migrateCredentials(any()) } just Runs
            coEvery { imageSettings.current() } returns cfg
            coEvery { imageSettings.settingsForPreset("local") } returns cfg
            coEvery { imageSettings.setBookStyleTemplateId(7, any(), any()) } just Runs
            coEvery { imageSettings.currentGenerationDispatchSettings() } returns ImageGenerationDispatchSettings()
            val png = ByteArrayOutputStream().also { output ->
                Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888).also { bitmap ->
                    bitmap.eraseColor(android.graphics.Color.BLUE)
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); bitmap.recycle()
                }
            }.toByteArray()
            val bodies = mutableListOf<JsonObject>()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                assertEquals("/sdapi/v1/txt2img", chain.request().url.encodedPath)
                bodies += Json.parseToJsonElement(Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()).jsonObject
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"images":["${Base64.getEncoder().encodeToString(png)}"]}""".toResponseBody("application/json".toMediaType())).build()
            }.build()
            val clients = AiClientFactory(mockk(), mockk(), mockk(), imageSettings, mockk(relaxed = true), http, mockk())
            val composer = mockk<ImagePromptComposer>()
            val consistency = ImageConsistencyRepository(db, library, mockk(), readerSettings, clients, imageSettings, composer, context)
            val illustrations = IllustrationRepository(context, db.illustrationDao(), readerSettings)
            val storage = mockk<ImageStorageSettingsStore>()
            coEvery { storage.current() } returns ImageStorageSettings(ImageStorageQuality.PNG, writeParameters = writeParameters)
            val media = AiMediaGenerationService(
                context, clients, composer, illustrations, mockk(), consistency, storage, imageSettings,
                IllustrationExecutionSettingsStore.inMemory(), scope
            )
            val repository = NovelWorkbenchRepository(context, db, library, mockk<NovelMarkDirector>(), illustrations, consistency,
                mockk<AudiobookRepository>(), media, imageSettings, ImageGenerationChannelResolver(clients, imageSettings), mockk<TtsSettingsStore>())
            val task = NovelWorkbenchTaskEntity("wire", 7, 11, "INLINE", "selection-4", "Selected scene",
                prompt = "initial prompt", sourceText = "rain has stopped", charOffset = 4,
                scopeEnd = 40, sourceRevision = "fixture-v1", createdAt = 1, updatedAt = 1,
                recipeJson = ImageRecipe(style = StyleSpec(referenceIds = listOf("removed")),
                    references = listOf(ReferenceSpec("removed", ReferenceKind.STYLE))).encode())
            val draft = GenerationDraft(task.id, "edited portrait, full body", "watermark, cropped feet", "local",
                size = "835x1219", seed = 123, count = 2, creativeStyle = StyleSpec(referenceIds = emptyList()))
            repository.submit(listOf(GenerationPlanItem(task, draft)), true)
            val frozenRequests = db.novelWorkbenchDao().tasks(7).associate { it.id to it.requestSnapshotJson }
            consistency.saveStyleDefault(7, ImagePurpose.INLINE,
                StyleSpec(natural = "new watercolor", fixedPositive = "new scheme only", negative = "new negative", schemaVersion = 2))
            repository.saveDefault(7, "INLINE", draft.copy(negative = "changed default", size = "1024x1024"))
            assertEquals(frozenRequests, db.novelWorkbenchDao().tasks(7).associate { it.id to it.requestSnapshotJson })
            repository.run(7)
            val tasks = db.novelWorkbenchDao().tasks(7)
            assertEquals(listOf("REVIEW", "REVIEW"), tasks.map { it.status })
            tasks.forEach { completed ->
                val attempt = completed.generationTrace().current!!
                assertEquals(listOf(ImageGenerationPhase.Preparing, ImageGenerationPhase.Requesting, ImageGenerationPhase.Persisting),
                    attempt.phases.map { it.phase })
                assertTrue(attempt.phases.all { it.endedAt != null && it.endedAt >= it.startedAt })
                assertNotNull(attempt.endedAt)
                assertEquals("Local fake", attempt.channel)
                assertEquals("chosen-checkpoint", attempt.model)
            }
            assertEquals(2, bodies.size)
            bodies.forEachIndexed { index, body ->
                assertEquals(draft.positive, body["prompt"]!!.jsonPrimitive.content)
                assertEquals(draft.negative, body["negative_prompt"]!!.jsonPrimitive.content)
                assertEquals(123L + index, body["seed"]!!.jsonPrimitive.long)
                assertEquals(832, body["width"]!!.jsonPrimitive.int)
                assertEquals(1216, body["height"]!!.jsonPrimitive.int)
                assertEquals(22, body["steps"]!!.jsonPrimitive.int)
                assertEquals("DPM++ 2M", body["sampler_name"]!!.jsonPrimitive.content)
                assertEquals(6.5f, body["cfg_scale"]!!.jsonPrimitive.float)
                assertEquals("chosen-checkpoint", body["override_settings"]!!.jsonObject["sd_model_checkpoint"]!!.jsonPrimitive.content)
            }
            assertTrue(db.illustrationDao().getForBook(7).isEmpty())
            val candidate = WorkbenchCandidate.decode(tasks.first().candidateJson)!!
            assertEquals("annotations", File(candidate.imagePath).parentFile!!.name)
            assertTrue(File(candidate.imagePath + ".recipe.json").isFile)
            repository.adopt(tasks.first().id)
            repository.discard(tasks.last().id)
            assertFalse(File(candidate.imagePath).exists())
            val saved = db.illustrationDao().getForBook(7).single()
            assertFalse(saved.imagePath.contains("annotations"))
            assertTrue(File(saved.imagePath).isFile)
            assertTrue(File(saved.imagePath + ".recipe.json").isFile)
            assertEquals(11, saved.chapterIndex)
            assertEquals(4, saved.charOffset)
            coVerify(exactly = 1) { readerSettings.setArtEmbedded(7, true) }
            repository.clearHistory(7)
            assertTrue(db.novelWorkbenchDao().tasks(7).isEmpty())
            db.close()
            db = Room.databaseBuilder(context, MoReadDatabase::class.java, dbName).build()
            val reopened = IllustrationRepository(context, db.illustrationDao(), readerSettings)
            val reader = reopened.observeForReader(7).first().single()
            assertEquals(saved.id, reader.id)
            assertEquals(11, reader.chapterIndex)
            assertEquals(4, reader.charOffset)
            assertEquals(1, db.workbenchRefinementDao().uses(7).count { it.current })
            assertEquals(29, db.bookDao().getBook(7)!!.lastReadChapterIndex)
            val recipe = ImageRecipeCodec.decode(reader.recipeJson)!!
            val parameters = HistoricalImageParameters.read(saved.imagePath)
                ?: HistoricalImageParameters.fromRecipe(recipe)
            assertEquals(22, recipe.generation?.steps)
            assertEquals(6.5f, recipe.generation?.scale)
            assertEquals("DPM++ 2M", recipe.generation?.sampler)
            assertEquals(draft.positive, parameters.positive)
            assertEquals(22, parameters.steps)
            assertEquals("DPM++ 2M", parameters.sampler)
            assertEquals(123L, parameters.seed)
        } finally {
            db.close(); context.deleteDatabase(dbName); scope.cancel()
            unmockkObject(NovelWorkbenchWorker.Companion)
        }
    }
}
