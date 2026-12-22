package com.mozhi.reader.ai.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.NovelAiImageClient
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NovelAiSessionWireIntegrationTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun reviewedWireCandidateAdoptionRedrawAndHistoricalSwitchUseTwoRequests() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val databaseName = "nai-wire-${System.nanoTime()}.db"
        var database = Room.databaseBuilder(context, MoReadDatabase::class.java, databaseName).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val bodies = mutableListOf<JsonObject>()
        val generatedPaths = mutableSetOf<String>()
        val body = "雨停了。他穿灰衣站在河边，手提灯笼。"
        val offset = 4
        val anchor = ReaderTextAnchorCodec.encode(ReaderTextAnchors.create(body, offset, body.length, ChineseConversionMode.OFF))
        try {
            val book = BookEntity(7, "Wire fixture", "", null, "", BookSourceType.TXT, 1,
                totalChapters = 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
            database.bookDao().insertBook(book)
            val library = mockk<LibraryRepository>()
            coEvery { library.getBook(7) } coAnswers { database.bookDao().getBook(7) }
            val reader = mockk<ReaderSettingsRepository>(relaxed = true)
            every { reader.settings } returns flowOf(ReaderSettings())
            val config = ImageApiSettings(provider = ImageApiProvider.NOVELAI,
                baseUrl = "https://image.novelai.net", model = "nai-diffusion-4-5-full",
                size = "832x1216", steps = 22, sampler = "k_euler_ancestral", scale = 5.5f,
                activePresetId = "wire-nai", positivePrompt = "unreviewed global positive",
                negativePrompt = "unreviewed global negative", userMessagePrefix = "unreviewed prefix")
            val settings = mockk<ImageApiSettingsStore>()
            coEvery { settings.migrateCredentials(any()) } just Runs
            coEvery { settings.current() } returns config
            coEvery { settings.settingsForPreset("wire-nai") } returns config
            coEvery { settings.currentGenerationDispatchSettings() } returns ImageGenerationDispatchSettings()
            val keys = mockk<ApiKeyStore>()
            every { keys.get(config.apiKeyAlias) } returns "local-synthetic-key"
            every { keys.get(match { it.endsWith("#pool") }) } returns null
            val zip = syntheticZip()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                assertEquals("image.novelai.net", request.url.host)
                assertEquals("/ai/generate-image", request.url.encodedPath)
                assertEquals("Bearer local-synthetic-key", request.header("Authorization"))
                bodies += Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Synthetic ZIP")
                    .body(zip.toResponseBody("application/zip".toMediaType())).build()
            }.build()
            val clients = AiClientFactory(mockk(), mockk(), mockk(), settings, keys, http, mockk())
            assertTrue(clients.imageGeneration("wire-nai").client is NovelAiImageClient)
            val composer = mockk<ImagePromptComposer>()
            val consistency = ImageConsistencyRepository(database, library, mockk(), reader, clients, settings, composer, context)
            val illustrations = IllustrationRepository(context, database.illustrationDao(), reader)
            val storage = mockk<ImageStorageSettingsStore>()
            coEvery { storage.current() } returns ImageStorageSettings(ImageStorageQuality.PNG, writeParameters = true)
            val media = AiMediaGenerationService(
                context, clients, composer, illustrations, mockk(), consistency, storage, settings,
                IllustrationExecutionSettingsStore.inMemory(), scope
            )
            var analyses = 0
            val planner = object : SessionPlanner {
                override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): DirectorPlan {
                    analyses++
                    val scene = if (analyses == 1) {
                        "solo, riverbank, grey coat, holding lantern, calm"
                    } else {
                        "solo, riverbank, grey coat, raising lantern, calm"
                    }
                    val cleaned = input.recipe.copy(
                        style = input.recipe.style.copy(tags = "", natural = "", fixedPositive = "", negative = ""),
                        cast = emptyList(), shot = ShotSpec(), frozenCharacterPrompts = null,
                        characterCenters = emptyList(), promptOverride = "", exactRequest = false,
                        savedAudit = null, automaticRouting = false, useAdvancedRules = false
                    )
                    return DirectorPlan(
                        cleaned.copy(seed = 4_294_967_290L + analyses),
                        scene,
                        com.mozhi.reader.ai.lorebook.LoreHits()
                    )
                }
            }
            val gateway = NovelAiSessionGateway(clients, media, illustrations, planner)
            val input = GenerationSessionInput(7, 0, anchor,
                listOf(SelectedPassage("selected", 0, offset, body.length, body.substring(offset), anchor)),
                fingerprint(body), setOf(0), mapOf(0 to body.length),
                listOf(CharacterSnapshot("shen", "沈砚", "black hair, brown eyes", "grey coat", 0, body.length)),
                LoreSnapshot(7, 1, "wire-lore-v1", listOf(
                    LoreEntry("constant", "Morning", isConstant = true, content = "misty morning"))),
                ImageRecipe(style = StyleSpec(tags = "soft watercolor", negative = "watermark"),
                    cast = listOf(LookSpec("locked-shen", "shen", "沈砚", tags = "black hair, brown eyes"))),
                "wire-nai", gateway.configurationFingerprint("wire-nai"),
                director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset()))
            val sessions = IllustrationSessionRepository(GenerationSessionStore(temporary.root.resolve("sessions.json")))
            val environment = SessionEnvironment {
                val liveBook = database.bookDao().getBook(7) ?: error("Book removed")
                val currentAnchor = ReaderTextAnchorCodec.encode(ReaderTextAnchors.create(body, offset, body.length, ChineseConversionMode.OFF))
                SessionValidity(input.copy(bodyHash = fingerprint(body),
                    authorizedEndOffsets = mapOf(0 to liveBook.maxReachedCharOffset),
                    configFingerprint = gateway.configurationFingerprint("wire-nai")),
                    currentAnchor == input.stableAnchor && body.substring(offset) == input.passages.single().text)
            }
            val service = IllustrationSessionService(sessions, gateway, environment)
            val session = sessions.create(input, listOf(listOf("selected")))
            val shotId = session.shots.single().id
            val firstReview = service.analyze(session.id, shotId).frozenPrompt!!
            assertEquals(0, bodies.size)
            assertTrue(firstReview.recipe.cast.isEmpty())
            assertEquals(ShotSpec(), firstReview.recipe.shot)
            assertTrue(firstReview.recipe.references.isEmpty())
            service.approve(session.id, shotId, firstReview.fingerprint)
            assertEquals(0, bodies.size)
            service.generateApproved(session.id, listOf(shotId))
            val firstVersion = sessions.get(session.id).shots.single().activeVersion()
            assertEquals(firstVersion.error, ShotStatus.CANDIDATE, firstVersion.status)
            assertEquals(1, bodies.size)
            assertWire(firstReview, bodies.single())
            generatedPaths += firstVersion.asset!!.path
            assertTrue(File(firstVersion.asset.path).isFile)
            assertTrue(illustrations.observeForReader(7).first().isEmpty())
            assertTrue(database.illustrationDao().getForBook(7).isEmpty())
            val firstAsset = service.adopt(session.id, shotId, firstVersion.id)
            generatedPaths += firstAsset.path
            assertFalse(File(firstVersion.asset.path).exists())
            val firstReader = illustrations.observeForReader(7).first().single { it.chapterIndex == 0 }
            assertEquals(firstAsset.assetId, firstReader.id)
            assertEquals(anchor, firstReader.textAnchorJson)
            assertEquals(offset, firstReader.charOffset)
            assertEquals(1, bodies.size)

            val secondReview = service.redraw(session.id, shotId, input).frozenPrompt!!
            assertTrue(firstReview.character.isEmpty())
            assertTrue(secondReview.character.isEmpty())
            assertNotEquals(firstReview.positive, secondReview.positive)
            service.approve(session.id, shotId, secondReview.fingerprint)
            service.generateApproved(session.id, listOf(shotId))
            val secondVersion = sessions.get(session.id).shots.single().activeVersion()
            assertEquals(secondVersion.error, ShotStatus.CANDIDATE, secondVersion.status)
            generatedPaths += secondVersion.asset!!.path
            assertEquals(2, bodies.size)
            assertWire(secondReview, bodies.last())
            assertEquals(firstAsset.assetId, illustrations.observeForReader(7).first().single { it.chapterIndex == 0 }.id)
            val secondAsset = service.adopt(session.id, shotId, secondVersion.id)
            generatedPaths += secondAsset.path
            assertNotEquals(firstAsset.assetId, secondAsset.assetId)
            assertEquals(secondAsset.assetId, illustrations.observeForReader(7).first().single { it.chapterIndex == 0 }.id)
            assertEquals(2, database.illustrationDao().getForBook(7).size)

            val historical = service.adopt(session.id, shotId, firstVersion.id)
            assertEquals(firstAsset.assetId, historical.assetId)
            assertEquals(firstAsset.assetId, illustrations.observeForReader(7).first().single { it.chapterIndex == 0 }.id)
            assertEquals(2, bodies.size)
            assertEquals(2, analyses)
            val versions = sessions.get(session.id).shots.single().versions
            assertEquals(2, versions.size)
            assertTrue(versions.all { File(it.asset!!.path).isFile })
            assertTrue(versions.all { File(it.asset!!.path + ".recipe.json").isFile })
            assertEquals(firstReview.recipe.seed, ImageRecipeCodec.decode(versions.first().asset!!.recipeJson)!!.seed)
            assertEquals(secondReview.recipe.seed, ImageRecipeCodec.decode(versions.last().asset!!.recipeJson)!!.seed)
            database.close()
            database = Room.databaseBuilder(context, MoReadDatabase::class.java, databaseName).build()
            val reopenedIllustrations = IllustrationRepository(context, database.illustrationDao(), reader)
            val reopenedSessions = IllustrationSessionRepository(GenerationSessionStore(temporary.root.resolve("sessions.json")))
            val reopenedGateway = NovelAiSessionGateway(clients, media, reopenedIllustrations, planner)
            val reopenedService = IllustrationSessionService(reopenedSessions, reopenedGateway, environment)
            assertTrue(reopenedService.recover().isEmpty())
            val recoveredShot = reopenedSessions.get(session.id).shots.single()
            assertEquals(ShotStatus.ADOPTED, recoveredShot.status)
            assertEquals(firstVersion.id, recoveredShot.adoptedVersionId)
            assertEquals(versions, recoveredShot.versions)
            assertEquals(firstAsset.assetId, reopenedIllustrations.observeForReader(7).first().single { it.chapterIndex == 0 }.id)
            assertEquals(2, database.illustrationDao().getForBook(7).size)
            assertEquals(body.length, database.bookDao().getBook(7)!!.maxReachedCharOffset)
            assertEquals(2, bodies.size)
            assertEquals(2, analyses)
            val interrupted = secondVersion.copy(id = "interrupted-wire", parentVersionId = secondVersion.id,
                status = ShotStatus.REQUESTING, asset = null)
            reopenedSessions.update(session.id) { current -> current.copy(status = SessionStatus.RUNNING,
                currentShotId = shotId, shots = current.shots.map { shot -> shot.copy(
                    status = ShotStatus.REQUESTING, activeVersionId = interrupted.id, versions = shot.versions + interrupted) }) }
            val interruptedSessions = IllustrationSessionRepository(GenerationSessionStore(temporary.root.resolve("sessions.json")))
            val interruptedService = IllustrationSessionService(interruptedSessions, reopenedGateway, environment)
            assertTrue(interruptedService.recover().isEmpty())
            val interruptedSession = interruptedSessions.get(session.id)
            assertEquals(SessionStatus.INTERRUPTED, interruptedSession.status)
            assertEquals(ShotStatus.UNKNOWN, interruptedSession.shots.single().status)
            assertEquals(firstVersion.id, interruptedSession.shots.single().adoptedVersionId)
            assertTrue(runCatching { interruptedService.generateApproved(session.id, listOf(shotId)) }.isFailure)
            val unknownVersion = interruptedSession.shots.single().activeVersion()
            val retryReview = interruptedService.retryUnknownAsNewVersion(session.id, shotId, input)
            assertEquals(ShotStatus.REVIEW, retryReview.shot.status)
            assertEquals(unknownVersion.id, retryReview.shot.activeVersion().parentVersionId)
            assertEquals(ShotStatus.UNKNOWN, retryReview.shot.versions.first { it.id == unknownVersion.id }.status)
            assertEquals(3, analyses)
            assertEquals(firstAsset.assetId, reopenedIllustrations.observeForReader(7).first().single { it.chapterIndex == 0 }.id)
            assertEquals(2, bodies.size)
            assertEquals(3, analyses)
            coVerify(exactly = 0) { composer.compose(any(), any(), any(), any()) }
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
            scope.cancel()
            generatedPaths.forEach { path -> File(path).delete(); File("$path.recipe.json").delete() }
        }
    }

    private fun assertWire(frozen: FrozenPrompt, payload: JsonObject) {
        assertEquals("nai-diffusion-4-5-full", payload["model"]!!.jsonPrimitive.content)
        assertEquals("generate", payload["action"]!!.jsonPrimitive.content)
        assertEquals(frozen.positive, payload["input"]!!.jsonPrimitive.content)
        assertFalse(payload.toString().contains("unreviewed"))
        val parameters = payload["parameters"]!!.jsonObject
        assertEquals(frozen.recipe.seed, parameters["seed"]!!.jsonPrimitive.long)
        assertEquals("832x1216", frozen.recipe.size)
        assertEquals(832, parameters["width"]!!.jsonPrimitive.int)
        assertEquals(1216, parameters["height"]!!.jsonPrimitive.int)
        assertEquals(frozen.recipe.generation!!.steps, parameters["steps"]!!.jsonPrimitive.int)
        assertEquals(frozen.recipe.generation.sampler, parameters["sampler"]!!.jsonPrimitive.content)
        assertEquals(frozen.recipe.generation.scale, parameters["scale"]!!.jsonPrimitive.float)
        assertEquals(frozen.negative, parameters["negative_prompt"]!!.jsonPrimitive.content)
        val caption = parameters["v4_prompt"]!!.jsonObject["caption"]!!.jsonObject
        assertEquals(frozen.positive, caption["base_caption"]!!.jsonPrimitive.content)
        val characters = caption["char_captions"]!!.jsonArray
        assertTrue(characters.isEmpty())
        assertTrue(frozen.character.isEmpty())
        assertFalse(parameters["v4_prompt"]!!.jsonObject["use_coords"]!!.jsonPrimitive.boolean)
        assertEquals(frozen.negative, parameters["v4_negative_prompt"]!!.jsonObject["caption"]!!.jsonObject["base_caption"]!!.jsonPrimitive.content)
    }

    private fun syntheticZip(): ByteArray {
        val png = ByteArrayOutputStream().also { output ->
            Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888).also { bitmap ->
                bitmap.eraseColor(Color.BLUE)
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                bitmap.recycle()
            }
        }.toByteArray()
        return ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("image_0.png"))
                zip.write(png)
                zip.closeEntry()
            }
        }.toByteArray()
    }
}
