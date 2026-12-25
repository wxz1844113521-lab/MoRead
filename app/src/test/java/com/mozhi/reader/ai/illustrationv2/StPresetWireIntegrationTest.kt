package com.mozhi.reader.ai.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.NovelAiImageClient
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.ai.stpreset.StChatu8Compat
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.ReaderTextAnchorCodec
import com.mozhi.reader.core.library.ReaderTextAnchors
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageStorageQuality
import com.mozhi.reader.core.media.ImageStorageSettings
import com.mozhi.reader.core.media.ImageStorageSettingsStore
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.long
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StPresetWireIntegrationTest {
    @get:Rule val temporary = TemporaryFolder()

    private val body = "雨停了。他穿灰衣站在河边，手提灯笼。"
    private val anchor by lazy {
        ReaderTextAnchorCodec.encode(ReaderTextAnchors.create(body, 0, body.length, ChineseConversionMode.OFF))
    }

    private fun officialConfig(model: String) = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI, baseUrl = "https://image.novelai.net", model = model,
        size = "832x1216", steps = 22, sampler = "k_euler_ancestral", scale = 5.5f,
        activePresetId = "st-scheme", positivePrompt = "unreviewed global positive",
        negativePrompt = "unreviewed global negative", userMessagePrefix = "unreviewed prefix"
    )

    private fun relayConfig() = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI, baseUrl = "https://api.cunzaijiang.cn", model = "nai-diffusion-4-5-full",
        size = "832x1216", steps = 22, sampler = "k_euler_ancestral", scale = 5.5f,
        activePresetId = "st-scheme", novelAiNativeProtocol = false,
        positivePrompt = "unreviewed global positive", negativePrompt = "unreviewed global negative"
    )

    private fun snapshotWith(images: List<StDirectorImage>) = StDirectorSnapshot(
        presetId = "st-multi-wire", presetName = "联动测试预设", images = images
    )

    private fun requestBody(request: Request): JsonObject {
        val raw = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
        return Json.parseToJsonElement(raw).jsonObject
    }

    private fun pngBytes(): ByteArray = ByteArrayOutputStream().also { output ->
        Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888).also { bitmap ->
            bitmap.eraseColor(Color.BLUE)
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
        }
    }.toByteArray()

    private fun syntheticZip(): ByteArray = ByteArrayOutputStream().also { output ->
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("image_0.png"))
            zip.write(pngBytes())
            zip.closeEntry()
        }
    }.toByteArray()

    private fun runScenario(
        config: ImageApiSettings,
        snapshot: StDirectorSnapshot,
        relay: Boolean,
        adopt: Boolean = false,
        verifyAnalyzed: (List<FrozenPrompt>) -> Unit = {},
        verifyRequest: (Request, JsonObject, Int, List<FrozenPrompt>) -> Unit,
        verifySavedAudit: (List<ImageRecipe>) -> Unit = {}
    ): List<FrozenPrompt> = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val databaseName = "st-wire-${System.nanoTime()}.db"
        var database = Room.databaseBuilder(context, MoReadDatabase::class.java, databaseName).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val generatedPaths = mutableSetOf<String>()
        try {
            val book = BookEntity(7, "ST Wire fixture", "", null, "", BookSourceType.TXT, 1,
                totalChapters = 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
            database.bookDao().insertBook(book)
            val library = mockk<LibraryRepository>()
            coEvery { library.getBook(7) } coAnswers { database.bookDao().getBook(7) }
            val reader = mockk<ReaderSettingsRepository>(relaxed = true)
            every { reader.settings } returns flowOf(ReaderSettings())
            val settings = mockk<ImageApiSettingsStore>()
            coEvery { settings.migrateCredentials(any()) } just Runs
            coEvery { settings.current() } returns config
            coEvery { settings.settingsForPreset("st-scheme") } returns config
            coEvery { settings.currentGenerationDispatchSettings() } returns ImageGenerationDispatchSettings()
            val keys = mockk<ApiKeyStore>()
            every { keys.get(config.apiKeyAlias) } returns "local-synthetic-key"
            every { keys.get(match { it.endsWith("#pool") }) } returns null
            val zip = syntheticZip()
            val pngBase64 = Base64.getEncoder().encodeToString(pngBytes())
            val relayJson = """{"created":1,"data":[{"b64_json":"$pngBase64"}]}"""
            var requestCount = 0
            val analyzedPrompts = mutableListOf<FrozenPrompt>()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                val payload = requestBody(request)
                verifyRequest(request, payload, requestCount, analyzedPrompts)
                requestCount++
                if (relay) {
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Synthetic relay")
                        .body(relayJson.toResponseBody("application/json".toMediaType())).build()
                } else {
                    assertEquals("image.novelai.net", request.url.host)
                    assertEquals("/ai/generate-image", request.url.encodedPath)
                    assertEquals("Bearer local-synthetic-key", request.header("Authorization"))
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Synthetic ZIP")
                        .body(zip.toResponseBody("application/zip".toMediaType())).build()
                }
            }.build()
            val clients = AiClientFactory(mockk(), mockk(), mockk(), settings, keys, http, mockk())
            assertTrue(clients.imageGeneration("st-scheme").client is NovelAiImageClient)
            val composer = mockk<ImagePromptComposer>()
            val consistency = ImageConsistencyRepository(database, library, mockk(), reader, clients, settings, composer, context)
            val illustrations = IllustrationRepository(context, database.illustrationDao(), reader)
            val storage = mockk<ImageStorageSettingsStore>()
            coEvery { storage.current() } returns ImageStorageSettings(ImageStorageQuality.PNG, writeParameters = true)
            val media = AiMediaGenerationService(
                context, clients, composer, illustrations, mockk(), consistency, storage, settings,
                IllustrationExecutionSettingsStore.inMemory(), scope
            )
            val planner = object : SessionPlanner {
                override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): DirectorPlan =
                    error("ST 路由不应调用单图导演")
            }
            val gateway = NovelAiSessionGateway(clients, media, illustrations, planner)
            val passages = snapshot.images.map { image ->
                SelectedPassage("st-img-${image.order}", 0, 0, body.length, body, anchor)
            }
            val input = GenerationSessionInput(7, 0, anchor, passages, fingerprint(body), setOf(0),
                mapOf(0 to body.length), emptyList(), LoreSnapshot.EMPTY, ImageRecipe(),
                "st-scheme", gateway.configurationFingerprint("st-scheme"),
                director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset()),
                stDirector = snapshot)
            val sessions = IllustrationSessionRepository(
                GenerationSessionStore(temporary.root.resolve("sessions-${System.nanoTime()}.json"))
            )
            val environment = SessionEnvironment {
                val liveBook = database.bookDao().getBook(7) ?: error("Book removed")
                val currentAnchor = ReaderTextAnchorCodec.encode(
                    ReaderTextAnchors.create(body, 0, body.length, ChineseConversionMode.OFF)
                )
                SessionValidity(input.copy(bodyHash = fingerprint(body),
                    authorizedEndOffsets = mapOf(0 to liveBook.maxReachedCharOffset),
                    configFingerprint = gateway.configurationFingerprint("st-scheme")),
                    currentAnchor == input.stableAnchor && body == input.passages.first().text)
            }
            val service = IllustrationSessionService(sessions, gateway, environment)
            val groups = snapshot.images.map { listOf("st-img-${it.order}") }
            val session = sessions.create(input, groups)
            val shotIds = session.shots.map { it.id }
            val frozenList = mutableListOf<FrozenPrompt>()
            shotIds.forEach { shotId ->
                val preview = service.analyze(session.id, shotId)
                frozenList += preview.frozenPrompt!!
            }
            assertEquals("分析阶段不应触发付费生图请求", 0, requestCount)
            analyzedPrompts += frozenList
            verifyAnalyzed(frozenList)
            val approved = service.approveAll(session.id)
            assertEquals(shotIds.size, approved.size)
            service.generateApproved(session.id, shotIds)
            if (adopt) {
                shotIds.forEach { shotId ->
                    val version = sessions.get(session.id).shots.first { it.id == shotId }.activeVersion()
                    assertEquals(version.error, ShotStatus.CANDIDATE, version.status)
                    generatedPaths += version.asset!!.path
                    val adopted = service.adopt(session.id, shotId, version.id)
                    generatedPaths += adopted.path
                    assertTrue(File(adopted.path).isFile)
                }
            } else {
                sessions.get(session.id).shots.forEach { shot ->
                    val version = shot.activeVersion()
                    assertEquals(version.error, ShotStatus.CANDIDATE, version.status)
                    version.candidateAssets().forEach { generatedPaths += it.path }
                }
            }
            assertEquals(shotIds.size, requestCount)
            frozenList.forEach { frozen ->
                val generation = frozen.recipe.generation
                assertTrue("冻结配方必须绑定生成参数", generation != null)
                assertTrue("冻结配方必须绑定生成渠道", frozen.recipe.generationChannelBound)
                assertEquals("st-scheme", frozen.recipe.generationChannelPresetId)
                assertEquals(input.configFingerprint, frozen.recipe.generationChannelConfigHash)
            }
            val savedRecipes = sessions.get(session.id).shots.flatMap { shot ->
                shot.activeVersion().candidateAssets().map { asset ->
                    val sidecar = File("${asset.path}.recipe.json")
                    assertTrue("应生成配方侧车 ${sidecar.name}", sidecar.isFile)
                    ImageRecipeCodec.decode(sidecar.readText(Charsets.UTF_8))
                        ?: error("无法解析侧车配方 ${sidecar.name}")
                }
            }
            verifySavedAudit(savedRecipes)
            frozenList
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
            scope.cancel()
            generatedPaths.forEach { path -> File(path).delete(); File("$path.recipe.json").delete() }
        }
    }

    @Test
    fun officialNovelAiV45FreezesParametersAndGeneratesWithAndWithoutCharacters() {
        val snapshot = snapshotWith(listOf(
            StDirectorImage(
                order = 0, regex = "雨停了", titleStyled = "江畔", size = "832x1216",
                sceneComposition = "2girls, outdoors, artist:misaka_12003-gou, 1.2::castle, moon::, night",
                characters = listOf(
                    StDirectorCharacter(1, "1.2::silver hair, blue eyes::, white dress", centers = "画面中央", uc = "路人屏蔽"),
                    StDirectorCharacter(2, "1.1::black hair::, red coat", centers = "左侧")
                )
            ),
            StDirectorImage(
                order = 1, regex = "他穿灰衣", size = "832x1216",
                sceneComposition = "empty room, moonlight, no humans, wide shot",
                characters = emptyList()
            )
        ))
        val seenCharacterCounts = mutableListOf<Int>()
        val prompts = runScenario(
            config = officialConfig("nai-diffusion-4-5-full"),
            snapshot = snapshot, relay = false, adopt = true,
            verifyAnalyzed = { frozenList ->
                assertEquals(2, frozenList.size)
                assertEquals(2, frozenList[0].character.size)
                assertTrue(frozenList[0].positive.contains("artist:misaka_12003-gou"))
                assertTrue(frozenList[1].character.isEmpty())
                assertEquals(emptyList<String>(), frozenList[1].recipe.frozenCharacterPrompts)
                frozenList.forEach { frozen ->
                    assertEquals("832x1216", frozen.recipe.size)
                    assertTrue(frozen.recipe.seed != null && frozen.recipe.seed in 0L..0xffffffffL)
                    assertTrue(frozen.recipe.backend.contains("NovelAI"))
                }
            },
            verifyRequest = { _, payload, index, frozenList ->
                assertEquals("nai-diffusion-4-5-full", payload["model"]!!.jsonPrimitive.content)
                val frozen = frozenList[index]
                assertEquals(frozen.positive, payload["input"]!!.jsonPrimitive.content)
                val parameters = payload["parameters"]!!.jsonObject
                assertEquals(frozen.recipe.seed, parameters["seed"]!!.jsonPrimitive.long)
                assertEquals(832, parameters["width"]!!.jsonPrimitive.int)
                assertEquals(1216, parameters["height"]!!.jsonPrimitive.int)
                val caption = parameters["v4_prompt"]!!.jsonObject["caption"]!!.jsonObject
                assertEquals(frozen.positive, caption["base_caption"]!!.jsonPrimitive.content)
                val charCaptions = caption["char_captions"]!!.jsonArray
                seenCharacterCounts += charCaptions.size
                assertEquals(frozen.character.size, charCaptions.size)
                charCaptions.forEachIndexed { charIndex, element ->
                    assertEquals(frozen.character[charIndex],
                        element.jsonObject["char_caption"]!!.jsonPrimitive.content)
                }
                val negative = parameters["v4_negative_prompt"]!!.jsonObject["caption"]!!.jsonObject
                assertEquals(frozen.negative, negative["base_caption"]!!.jsonPrimitive.content)
                assertFalse(frozen.negative.contains("路人屏蔽"))
            }
        )
        assertEquals(2, prompts.size)
        assertTrue(seenCharacterCounts.containsAll(listOf(2, 0)))
    }

    @Test
    fun relayFlattensCharacterPromptAndPassesReviewValidation() {
        val scene = StChatu8Compat.expandDollarPlaceholders(
            "2girls, castle, \$角色调用\$, night", mapOf("沈砚" to "black hair, brown eyes"), emptyMap()
        )
        assertEquals("2girls, castle, night", scene)
        val snapshot = snapshotWith(listOf(
            StDirectorImage(
                order = 0, regex = "雨停了", titleStyled = "江畔", size = "832x1216",
                sceneComposition = scene,
                characters = listOf(StDirectorCharacter(1, "1.2::silver hair, blue eyes::, white dress", uc = "多角色屏蔽"))
            )
        ))
        val prompts = runScenario(
            config = relayConfig(), snapshot = snapshot, relay = true,
            verifyAnalyzed = { frozenList ->
                val frozen = frozenList.single()
                assertTrue("中转应自动扁平合并角色提示词", frozen.character.isEmpty())
                assertTrue(frozen.positive.contains("1.2::silver hair, blue eyes::, white dress"))
                assertEquals(emptyList<String>(), frozen.recipe.frozenCharacterPrompts)
            },
            verifyRequest = { request, payload, _, _ ->
                assertEquals("api.cunzaijiang.cn", request.url.host)
                assertTrue(request.url.encodedPath.endsWith("/images/generations"))
                assertEquals("nai-diffusion-4-5-full", payload["model"]!!.jsonPrimitive.content)
                val prompt = payload["prompt"]!!.jsonPrimitive.content
                assertTrue(prompt.contains("silver hair"))
                assertTrue(prompt.contains("white dress"))
                assertTrue(prompt.contains("castle"))
                assertFalse(prompt.contains("$"))
                assertFalse(payload.containsKey("characterPrompts"))
                assertFalse(payload.containsKey("negativePrompt"))
                listOf("negative_prompt", "steps", "scale", "sampler", "seed", "v4_prompt", "v4_negative_prompt").forEach { key ->
                    assertTrue("relay 请求体应附带 $key", payload.containsKey(key))
                }
                val v4Prompt = payload.getValue("v4_prompt").jsonObject
                val caption = v4Prompt.getValue("caption").jsonObject
                assertEquals(prompt, caption.getValue("base_caption").jsonPrimitive.content)
                assertEquals(0, caption.getValue("char_captions").jsonArray.size)
            }
        )
        assertEquals(1, prompts.size)
    }

    @Test
    fun officialNovelAiV5AcceptsChineseNaturalLanguageAndLooseSizeTag() {
        val chinese = "夜色下的江面泛着微光，少女穿白色长裙站在石桥上，风吹起发梢，远处灯火温柔。".repeat(45)
        assertTrue(chinese.length in 1_400..2_000)
        val snapshot = snapshotWith(listOf(
            StDirectorImage(
                order = 0, regex = "雨停了", titleStyled = "江畔",
                size = "<size>832x1216, 竖图</size>",
                sceneComposition = chinese, characters = emptyList()
            )
        ))
        val prompts = runScenario(
            config = officialConfig("nai-diffusion-5-full"), snapshot = snapshot, relay = false,
            verifyAnalyzed = { frozenList ->
                val frozen = frozenList.single()
                assertTrue(frozen.positive.endsWith(chinese))
                assertEquals("832x1216", frozen.recipe.size)
                assertTrue(frozen.character.isEmpty())
                assertEquals(emptyList<String>(), frozen.recipe.frozenCharacterPrompts)
            },
            verifyRequest = { _, payload, _, _ ->
                assertEquals("nai-diffusion-5-full", payload["model"]!!.jsonPrimitive.content)
                val input = payload["input"]!!.jsonPrimitive.content
                assertTrue(input.contains("夜色下的江面泛着微光"))
                val parameters = payload["parameters"]!!.jsonObject
                assertEquals(832, parameters["width"]!!.jsonPrimitive.int)
                assertEquals(1216, parameters["height"]!!.jsonPrimitive.int)
            }
        )
        assertEquals(1, prompts.size)
    }

    @Test
    fun nativeAndRelaySavedAuditRecordWireFieldsAndCharacterTrack() {
        val snap = snapshotWith(listOf(StDirectorImage(0, "雨停了", size = "832x1216",
            sceneComposition = "2girls, outdoors, night",
            characters = listOf(
                StDirectorCharacter(1, "1.2::silver hair::, blue eyes", centers = "0.3, 0.4", uc = "hat"),
                StDirectorCharacter(2, "1.1::black hair::, red coat", centers = "0.7, 0.4", uc = "glasses")
            ))))
        runScenario(officialConfig("nai-diffusion-4-5-full"), snap, relay = false,
            verifyRequest = { _, _, _, _ -> },
            verifySavedAudit = { saved ->
                assertTrue(saved.isNotEmpty())
                saved.forEach { r ->
                    val audit = r.savedAudit ?: error("savedAudit 必须落盘")
                    listOf("parameters.steps", "parameters.scale", "parameters.sampler", "parameters.seed",
                        "parameters.negative_prompt", "parameters.v4_prompt.caption.base_caption",
                        "parameters.v4_negative_prompt.caption.base_caption").forEach { key ->
                        assertTrue("原生 wireFields 缺少 $key", audit.wireFields.containsKey(key))
                    }
                    assertTrue(audit.wireFields.keys.any { it.startsWith("parameters.v4_prompt.caption.char_captions[") })
                    assertEquals(true, audit.preparation?.characterTrackSupported)
                    assertEquals(2, audit.characterPrompts.size)
                }
            })
        runScenario(relayConfig(), snap, relay = true,
            verifyAnalyzed = { list ->
                assertTrue(list.single().warnings.any { it.contains("characterTrackSupported=false") })
                assertTrue(list.single().recipe.evidence.any { it.source == "characterTrackSupported" && it.value == "false" })
            },
            verifyRequest = { _, _, _, _ -> },
            verifySavedAudit = { saved ->
                assertTrue(saved.isNotEmpty())
                saved.forEach { r ->
                    val audit = r.savedAudit ?: error("relay savedAudit 必须落盘")
                    listOf("negative_prompt", "steps", "scale", "sampler", "seed", "prompt").forEach { key ->
                        assertTrue("relay wireFields 缺少 $key", audit.wireFields.containsKey(key))
                    }
                    assertTrue(audit.wireFields.getValue("prompt").none { it == '"' || it == '{' || it == '}' || it == '$' })
                    assertEquals(false, audit.preparation?.characterTrackSupported)
                    assertTrue(audit.characterPrompts.isEmpty())
                }
            })
    }

    @Test
    fun stJsonRoleMacroIsExpandedBeforeWireWithZeroResidue() {
        val snap = StDirectorSnapshot(
            presetId = "st-json", presetName = "JSON 宏测试", warnings = listOf("上游解析 warning 透传"),
            images = listOf(StDirectorImage(0, "雨停了", size = "832x1216",
                sceneComposition = """1girl, ${'$'}{"angle":"high angle","upperBody":"sapphire coat","extra":"secretjunk"}$""",
                characters = listOf(StDirectorCharacter(1, """${'$'}{"name":"沈砚","lower_body":"black skirt"}$, long hair"""))))
        )
        runScenario(officialConfig("nai-diffusion-4-5-full"), snap, relay = false,
            verifyAnalyzed = { list ->
                assertTrue(list.single().warnings.contains("上游解析 warning 透传"))
            },
            verifyRequest = { _, payload, _, _ ->
                val base = payload["input"]!!.jsonPrimitive.content
                val caption = payload.getValue("parameters").jsonObject.getValue("v4_prompt").jsonObject
                    .getValue("caption").jsonObject
                val charText = caption.getValue("char_captions").jsonArray.joinToString(",") { it.jsonObject.getValue("char_caption").jsonPrimitive.content }
                listOf(base, charText).forEach { text ->
                    assertTrue(text.none { it == '"' || it == '{' || it == '}' || it == '$' })
                    assertFalse(text.contains("secretjunk"))
                    assertFalse(text.contains("angle:"))
                    assertFalse(text.contains("extra"))
                }
                assertTrue(base.contains("high angle") && base.contains("sapphire coat"))
                assertTrue(charText.contains("black skirt") && charText.contains("long hair"))
            })
    }
}
