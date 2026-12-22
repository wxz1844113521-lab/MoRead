package com.mozhi.reader.ai.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.security.ImageApiKeyPoolStore
import io.mockk.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOf
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CrossSchemeRotationIntegrationTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private lateinit var db: MoReadDatabase
    private lateinit var scope: CoroutineScope
    private val hitHosts = CopyOnWriteArrayList<String>()
    private val hitAuths = CopyOnWriteArrayList<String>()
    private val failingHosts = mutableSetOf<String>()
    private val keyMap = LinkedHashMap<String, String>()
    private var dispatch = ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("scheme-a", "scheme-b"))
    private val body = "夜雨停了。她站在石桥上，抬头望着远处灯火。"
    private val anchor by lazy {
        ReaderTextAnchorCodec.encode(ReaderTextAnchors.create(body, 0, body.length, ChineseConversionMode.OFF))
    }

    private val schemeA = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI, baseUrl = "https://relay-a.example",
        model = "nai-diffusion-4-5-full", size = "832x1216", steps = 20,
        sampler = "k_euler_ancestral", scale = 5f, activePresetId = "scheme-a",
        novelAiNativeProtocol = true
    )
    private val schemeB = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI, baseUrl = "https://relay-b.example",
        model = "nai-diffusion-4-5-full", size = "832x1216", steps = 20,
        sampler = "k_euler_ancestral", scale = 5f, activePresetId = "scheme-b",
        novelAiNativeProtocol = true
    )
    private val schemeSfw = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI, baseUrl = "https://relay-sfw.example",
        model = "nai-diffusion-4-5-full", size = "832x1216", steps = 20,
        sampler = "k_euler_ancestral", scale = 5f, activePresetId = "scheme-sfw",
        sfwOnly = true, novelAiNativeProtocol = true
    )

    private lateinit var gateway: NovelAiSessionGateway
    private lateinit var settingsStore: ImageApiSettingsStore

    @Before
    fun setup() = runBlocking {
        SharedImageKeyPoolCoordinator.instance.resetForTests()
        ImageGenerationLanes.resetForTests()
        hitHosts.clear(); hitAuths.clear(); failingHosts.clear(); keyMap.clear()
        dispatch = ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("scheme-a", "scheme-b"))

        db = Room.inMemoryDatabaseBuilder(context, MoReadDatabase::class.java).build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        db.bookDao().insertBook(
            BookEntity(9, "Rotation Fixture", "", null, "", BookSourceType.TXT, 1,
                totalChapters = 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
        )
        val library = mockk<LibraryRepository>()
        coEvery { library.getBook(9) } coAnswers { db.bookDao().getBook(9) }
        val reader = mockk<ReaderSettingsRepository>(relaxed = true)
        every { reader.settings } returns flowOf(ReaderSettings())

        val poolStore = ImageApiKeyPoolStore(
            getter = { keyMap[it] },
            putter = { k, v -> keyMap[k] = v },
            remover = { keyMap.remove(it) }
        )
        poolStore.saveKeys(schemeA.apiKeyAlias, listOf("pst-alpha-1111", "pst-alpha-2222"))
        poolStore.saveKeys(schemeB.apiKeyAlias, listOf("pst-beta-3333"))
        poolStore.saveKeys(schemeSfw.apiKeyAlias, listOf("pst-sfw-4444"))

        val keys = mockk<ApiKeyStore>()
        every { keys.get(any()) } answers { keyMap[firstArg<String>()] }

        val configs = listOf(schemeA, schemeB, schemeSfw)
        settingsStore = mockk()
        coEvery { settingsStore.migrateCredentials(any()) } just Runs
        coEvery { settingsStore.current() } returns schemeA
        coEvery { settingsStore.settingsForPreset(any()) } answers {
            configs.firstOrNull { it.activePresetId == firstArg<String>() }
        }
        every { settingsStore.presets } returns flowOf(
            configs.map { cfg ->
                ImageApiPreset(
                    cfg.activePresetId!!, cfg.activePresetId!!, cfg.provider,
                    ImageProviderProfile(baseUrl = cfg.baseUrl, model = cfg.model, size = cfg.size, sfwOnly = cfg.sfwOnly)
                )
            }
        )
        coEvery { settingsStore.currentGenerationDispatchSettings() } answers { dispatch }

        val zip = syntheticZip()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val host = req.url.host
            hitHosts += host
            hitAuths += req.header("Authorization").orEmpty()
            if (host in failingHosts) {
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                    .code(429).message("Too Many Requests")
                    .body("""{"message":"rate limited"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            } else {
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK")
                    .body(zip.toResponseBody("application/zip".toMediaType()))
                    .build()
            }
        }.build()

        val clients = AiClientFactory(mockk(), mockk(), mockk(), settingsStore, keys, http, mockk())
        val composer = mockk<ImagePromptComposer>()
        val consistency = ImageConsistencyRepository(db, library, mockk(), reader, clients, settingsStore, composer, context)
        val illustrations = IllustrationRepository(context, db.illustrationDao(), reader)
        val storage = mockk<ImageStorageSettingsStore>()
        coEvery { storage.current() } returns ImageStorageSettings(ImageStorageQuality.PNG)
        val media = AiMediaGenerationService(
            context, clients, composer, illustrations, mockk(), consistency, storage, settingsStore,
            IllustrationExecutionSettingsStore.inMemory(), scope
        )
        val planner = object : SessionPlanner {
            override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): DirectorPlan =
                DirectorPlan(
                    input.recipe.copy(
                        style = input.recipe.style.copy(tags = "", natural = "", fixedPositive = "", negative = ""),
                        cast = emptyList(), shot = ShotSpec(), promptOverride = "", exactRequest = false,
                        savedAudit = null, automaticRouting = false, seed = 100L
                    ),
                    "solo, bridge at night, warm lanterns",
                    com.mozhi.reader.ai.lorebook.LoreHits()
                )
        }
        gateway = NovelAiSessionGateway(clients, media, illustrations, planner)
        Unit
    }

    @After
    fun tearDown() {
        File(context.filesDir, "illustrations/9").deleteRecursively()
        db.close()
        scope.cancel()
    }

    private suspend fun sessionInput(nsfw: Boolean = false): GenerationSessionInput {
        val fp = gateway.configurationFingerprint("scheme-a")
        return GenerationSessionInput(
            bookId = 9, chapterIndex = 0, stableAnchor = anchor,
            passages = listOf(SelectedPassage("p1", 0, 0, body.length, body, anchor)),
            bodyHash = fingerprint(body),
            authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to body.length),
            characterSnapshot = emptyList(),
            lore = LoreSnapshot(9, 1, "rot-lore", emptyList()),
            recipe = ImageRecipe(
                size = "832x1216", nsfw = nsfw, automaticRouting = false,
                generationChannelPresetId = "scheme-a", generationChannelConfigHash = fp
            ),
            schemeId = "scheme-a", configFingerprint = fp,
            director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
        )
    }

    @Test
    fun gatewayRotatesAcrossTwoCompatibleSchemesForFourConsecutiveImages() = runBlocking {
        val input = sessionInput()
        val shot = PlannedShot("s1", 0, listOf("p1"), "bridge")
        repeat(4) {
            val frozen = gateway.analyze(input, shot)
            val asset = gateway.generate(input, shot, frozen, beforeSend = {}, onSending = {})
            assertTrue(asset.path.isNotBlank())
        }
        assertEquals(4, hitHosts.size)
        assertTrue("Both scheme-a and scheme-b must receive traffic: $hitHosts",
            hitHosts.count { it == "relay-a.example" } == 2 && hitHosts.count { it == "relay-b.example" } == 2)
    }

    @Test
    fun schemeAExhaustingAllKeysFailsOverToSchemeB() = runBlocking {
        failingHosts += "relay-a.example"
        val input = sessionInput()
        val shot = PlannedShot("s2", 0, listOf("p1"), "bridge")
        val frozen = gateway.analyze(input, shot)
        val asset = gateway.generate(input, shot, frozen, beforeSend = {}, onSending = {})
        assertTrue(asset.path.isNotBlank())
        assertTrue("Scheme B must succeed on failover: $hitHosts", hitHosts.contains("relay-b.example"))
    }

    @Test
    fun nsfwRequestStrictlySkipsSfwOnlyScheme() = runBlocking {
        dispatch = ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("scheme-a", "scheme-sfw"))
        val input = sessionInput(nsfw = true)
        val shot = PlannedShot("s3", 0, listOf("p1"), "bridge")
        repeat(3) {
            val frozen = gateway.analyze(input, shot)
            gateway.generate(input, shot, frozen, beforeSend = {}, onSending = {})
        }
        assertFalse("SFW-only scheme must never receive NSFW traffic: $hitHosts", hitHosts.contains("relay-sfw.example"))
        assertTrue(hitHosts.all { it == "relay-a.example" })
    }

    @Test
    fun disabledRotationLocksToActiveSchemeWhileRotatingItsKeyPool() = runBlocking {
        dispatch = ImageGenerationDispatchSettings(enabled = false, presetIds = setOf("scheme-a", "scheme-b"))
        val input = sessionInput()
        val shot = PlannedShot("s4", 0, listOf("p1"), "bridge")
        repeat(2) {
            val frozen = gateway.analyze(input, shot)
            gateway.generate(input, shot, frozen, beforeSend = {}, onSending = {})
        }
        assertTrue("Must never hit scheme-b when rotation disabled: $hitHosts", hitHosts.all { it == "relay-a.example" })
        assertEquals("Both keys inside scheme-a pool must rotate",
            setOf("Bearer pst-alpha-1111", "Bearer pst-alpha-2222"), hitAuths.toSet())
    }

    private fun syntheticZip(): ByteArray {
        val png = ByteArrayOutputStream().also { out ->
            Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(60, 80, 120))
                compress(Bitmap.CompressFormat.PNG, 100, out)
                recycle()
            }
        }.toByteArray()
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("image_0.png"))
                zip.write(png)
                zip.closeEntry()
            }
        }.toByteArray()
    }
}
