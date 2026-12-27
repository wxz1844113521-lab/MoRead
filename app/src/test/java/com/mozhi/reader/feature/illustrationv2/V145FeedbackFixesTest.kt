package com.mozhi.reader.feature.illustrationv2

import androidx.lifecycle.ViewModelStore
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageChannelRotation
import com.mozhi.reader.ai.media.ImageDispatchExecutor
import com.mozhi.reader.ai.media.ImageGenerationChannelRequirements
import com.mozhi.reader.ai.media.ImageKeyPoolCoordinator
import com.mozhi.reader.ai.media.PerSchemePacingGate
import com.mozhi.reader.ai.media.analyzeRotationCompatibility
import com.mozhi.reader.ai.provider.CatalogModel
import com.mozhi.reader.ai.provider.ImageModelCatalogFetcher
import com.mozhi.reader.ai.provider.ModelCatalogResult
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.director.StDirectorPresetStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettings
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettingsStore
import com.mozhi.reader.core.illustration.automation.resolveEffectiveStChapterShotLimit
import com.mozhi.reader.core.illustration.automation.resolveStPresetShotLimit
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.illustrationv2.host.StDirectorFloorSupport
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.applyLinkedPresetsForScheme
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.security.ImageApiKeyPoolStore
import com.mozhi.reader.feature.illustrationautomation.collectHistoricalUnfinishedChapters
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class V145FeedbackFixesTest {

    @get:Rule val tempDir = TemporaryFolder()

    @Test
    fun multiSchemeRotationScalesConcurrencyAndRunsThreeSchemesConcurrentlyWithoutBlockingEachOther() = runTest {
        assertEquals(2, ImageDispatchExecutor.resolveEffectiveTotalConcurrency(2, 1))
        assertEquals(6, ImageDispatchExecutor.resolveEffectiveTotalConcurrency(2, 3))
        assertEquals(12, ImageDispatchExecutor.resolveEffectiveTotalConcurrency(4, 4))

        val presets = listOf("p1", "p2", "p3").map { id ->
            ImageApiPreset(
                id = id,
                name = "Relay-$id",
                provider = ImageApiProvider.OPENAI_IMAGES,
                profile = ImageProviderProfile(baseUrl = "https://$id.relay.test/v1", model = "gpt-image-1")
            )
        }
        val dispatch = ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("p1", "p2", "p3"))
        val compat = analyzeRotationCompatibility(
            activeSettings = ImageApiSettings(provider = ImageApiProvider.OPENAI_IMAGES, model = "gpt-image-1", activePresetId = "p1"),
            presets = presets,
            dispatch = dispatch
        )
        assertEquals(3, compat.compatibleCount)
        assertEquals(0, compat.incompatibleCount)

        val client = mockk<ImageGenerationClient>()
        every { client.capabilities } returns ImageCapabilities(tags = false)
        val resolvedById = presets.associate { p ->
            p.id to ResolvedImageGeneration(
                client = client,
                label = p.profile.model,
                presetId = p.id,
                settings = ImageApiSettings(
                    provider = p.provider,
                    baseUrl = p.profile.baseUrl,
                    model = p.profile.model,
                    activePresetId = p.id
                )
            )
        }
        val factory = mockk<AiClientFactory>(relaxed = true)
        coEvery { factory.imageGeneration() } returns resolvedById.getValue("p1")
        coEvery { factory.imageGeneration(any()) } answers { resolvedById.getValue(firstArg()) }
        coEvery { factory.resolveKeyPool(any()) } answers { listOf("key-${firstArg<String>()}") }
        coEvery {
            factory.imageGenerationWithKey(any(), any(), any(), any(), any(), any())
        } answers {
            resolvedById.getValue(firstArg<String>())
        }

        val settingsStore = mockk<ImageApiSettingsStore>(relaxed = true)
        every { settingsStore.presets } returns flowOf(presets)
        coEvery { settingsStore.current() } returns resolvedById.getValue("p1").settings!!

        val activeInFlight = AtomicInteger(0)
        val peakInFlight = AtomicInteger(0)
        val enteredAllThree = CompletableDeferred<Unit>()
        val releaseAll = CompletableDeferred<Unit>()
        val usedPresets = mutableSetOf<String>()
        val rotation = ImageChannelRotation()
        val keyPool = ImageKeyPoolCoordinator(clock = { 10_000L }, sleeper = {}, jitterMillis = { 0L })
        val pacingGate = PerSchemePacingGate(clock = { 10_000L }, sleeper = {})

        val jobs = (0 until 3).map {
            async {
                ImageDispatchExecutor.executeAcrossSchemePool(
                    clients = factory,
                    settingsStore = settingsStore,
                    dispatch = dispatch,
                    primaryPresetId = "p1",
                    primaryResolved = resolvedById.getValue("p1"),
                    requirements = ImageGenerationChannelRequirements(
                        backend = "gpt-image-1",
                        preferredPresetId = "p1",
                        automatic = true,
                        promptDialectTags = false
                    ),
                    globalConcurrency = 1,
                    rotation = rotation,
                    keyPoolCoordinator = keyPool,
                    perSchemeCooldownMillis = 1_500L,
                    pacingGate = pacingGate
                ) { channel, _, _ ->
                    synchronized(usedPresets) { usedPresets += channel.presetId.orEmpty() }
                    val now = activeInFlight.incrementAndGet()
                    peakInFlight.accumulateAndGet(now, ::maxOf)
                    if (now == 3) enteredAllThree.complete(Unit)
                    releaseAll.await()
                    activeInFlight.decrementAndGet()
                    channel.presetId
                }
            }
        }
        enteredAllThree.await()
        assertEquals(3, peakInFlight.get())
        assertEquals(setOf("p1", "p2", "p3"), usedPresets)
        releaseAll.complete(Unit)
        jobs.awaitAll()
    }

    @Test
    fun stPresetShotLimitCapsStrictlyAcrossMultipleFloors() {
        val stDoc = StPresetDocument(
            id = "st-cap",
            name = "张数封顶预设",
            entries = listOf(
                StPresetEntry(
                    identifier = "cfg",
                    name = "[#01·参数面板]",
                    role = "system",
                    enabled = true,
                    content = "{@setvar::默认单章张数::2@}\n{@setvar::彩蛋数量::0@}\n{@setvar::高潮页数量::1@}"
                )
            )
        )
        assertEquals(2, resolveStPresetShotLimit(stDoc))
        val overridden = stDoc.copy(variableOverrides = mapOf("默认单章张数" to "3"))
        assertEquals(3, resolveStPresetShotLimit(overridden))

        val policy = IllustrationAutomationPolicy(density = IllustrationDensity.RICH)
        // 全局不限（-1）时严格采用预设张数 2
        assertEquals(2, resolveEffectiveStChapterShotLimit(-1, 12_000, policy, stDoc))
        // 全局 5 × 预设 2 取严 -> 2
        assertEquals(2, resolveEffectiveStChapterShotLimit(5, 12_000, policy, stDoc))
        // 全局 1 × 预设 2 取严 -> 1
        assertEquals(1, resolveEffectiveStChapterShotLimit(1, 12_000, policy, stDoc))

        // 模拟长章节切 4 段，总预算 2 张，每段即使模型试图吐 3 张也绝不超过 2 张
        val totalCap = resolveEffectiveStChapterShotLimit(-1, 16_000, policy, stDoc)!!
        var emitted = 0
        val floorCount = 4
        for (floorIdx in 0 until floorCount) {
            val remaining = totalCap - emitted
            if (remaining <= 0) break
            val floorLimit = StDirectorFloorSupport.allocateFloorShotLimit(totalCap, floorCount, floorIdx, remaining)!!
            val modelTriedToEmit = 3
            emitted += minOf(modelTriedToEmit, floorLimit, remaining)
        }
        assertEquals(2, emitted)
    }

    @Test
    fun preGenRetryUnfinishedCollectsHistoricalFailedPausedPartialAndStyleLinkSyncs() = runTest {
        val store = IllustrationPreGenSettingsStore.inMemory()
        assertTrue(store.current().retryUnfinishedEnabled)
        store.setRetryUnfinishedEnabled(false)
        assertFalse(store.current().retryUnfinishedEnabled)

        fun task(ch: Int, status: IllustrationAutomationTask.Status, updatedAt: Long = 100L) =
            IllustrationAutomationTask(
                id = "t-$ch-$updatedAt",
                bookId = 7L,
                chapterIndex = ch,
                sourceFingerprint = "fp-$ch",
                mode = IllustrationAutomationMode.IMMERSIVE,
                origin = IllustrationAutomationTask.Origin.PREGENERATE,
                status = status,
                createdAt = updatedAt,
                updatedAt = updatedAt
            )

        val unfinished = collectHistoricalUnfinishedChapters(
            tasks = listOf(
                task(0, IllustrationAutomationTask.Status.COMPLETED),
                task(1, IllustrationAutomationTask.Status.FAILED),
                task(2, IllustrationAutomationTask.Status.PAUSED),
                task(3, IllustrationAutomationTask.Status.CANCELLED),
                task(4, IllustrationAutomationTask.Status.UNKNOWN_RESULT),
                task(5, IllustrationAutomationTask.Status.PLANNED),
                task(6, IllustrationAutomationTask.Status.GENERATING),
                task(7, IllustrationAutomationTask.Status.FAILED, updatedAt = 100L),
                task(7, IllustrationAutomationTask.Status.COMPLETED, updatedAt = 200L)
            ),
            totalChapters = 20
        )
        assertEquals(listOf(1, 2, 3, 4, 5), unfinished)

        // 画风持久化 + 切换绑定画风的生图方案后同步刷新
        val dir = tempDir.newFolder("pregen-style-link")
        val styleStore = StylePresetStore(File(dir, "style-presets-v1.json"))
        val customStyle = styleStore.savePreset(
            StylePreset(id = "style-ink", name = "古风墨韵", artistTags = "ink wash", styleTags = "traditional")
        )
        assertNull(styleStore.activeStyleForBook(bookId = 9L))
        styleStore.setBookStyle(9L, customStyle.id)
        assertEquals("style-ink", styleStore.activeStyleForBook(9L)?.id)

        val secondStyle = styleStore.savePreset(
            StylePreset(id = "style-anime", name = "剧场版赛璐璐", artistTags = "cel shading", styleTags = "anime")
        )
        val linkedScheme = ImageApiPreset(
            id = "scheme-nai",
            name = "NAI 主线",
            provider = ImageApiProvider.NOVELAI,
            profile = ImageProviderProfile(
                baseUrl = "https://image.novelai.net",
                model = "nai-diffusion-4-5-full",
                linkedStylePresetId = secondStyle.id
            )
        )
        val result = applyLinkedPresetsForScheme(
            preset = linkedScheme,
            styleStore = styleStore,
            stDirectorStore = StDirectorPresetStore(dir),
            directorStore = DirectorPresetStore(dir),
            bookId = 9L
        )
        assertEquals("剧场版赛璐璐", result.appliedStyleName)
        assertEquals("style-anime", styleStore.activeStyleForBook(9L)?.id)

        // 切回「无画风 / 默认」
        styleStore.clearBookStyle(9L)
        if (styleStore.globalStyleId() != null) styleStore.setGlobalStyle(null)
        assertNull(styleStore.activeStyleForBook(9L))
    }

    @Test
    fun unsavedDraftFetchModelCatalogUsesDraftBaseUrlAndDraftOrPoolKey() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val savedSettings = ImageApiSettings(
            activePresetId = "p1",
            provider = ImageApiProvider.OPENAI_IMAGES,
            baseUrl = "https://old-saved.test/v1",
            model = "old-model"
        )
        val store = mockk<ImageApiSettingsStore>(relaxed = true)
        coEvery { store.current() } returns savedSettings
        every { store.snapshot } returns flowOf(
            com.mozhi.reader.core.media.ImageApiSettingsSnapshot(savedSettings, emptyList(), emptyMap())
        )
        every { store.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())

        val keyMap = mutableMapOf<String, String>()
        val apiKeyStore = mockk<ApiKeyStore>(relaxed = true)
        every { apiKeyStore.get(any()) } answers { keyMap[firstArg()] }
        every { apiKeyStore.put(any(), any()) } answers { keyMap[firstArg()] = secondArg(); Unit }
        every { apiKeyStore.remove(any()) } answers { keyMap.remove(firstArg()); Unit }

        val fetcher = mockk<ImageModelCatalogFetcher>()
        coEvery { fetcher.fetch(any(), any()) } returns ModelCatalogResult.Success(
            listOf(
                CatalogModel("gpt-image-1", AiModelType.IMAGE),
                CatalogModel("flux-pro", AiModelType.IMAGE)
            )
        )

        val holder = ViewModelStore()
        val vm = ImageGenSettingsViewModel(
            context = mockk(relaxed = true),
            store = store,
            apiKeyStore = apiKeyStore,
            clientFactory = mockk(relaxed = true),
            mediaGeneration = mockk(relaxed = true),
            applicationScope = backgroundScope,
            catalogFetcher = fetcher
        )
        holder.put("img-draft", vm)
        try {
            // 1. 未保存的新接口地址 + 未保存的新 Key 直接点「选模型」
            val draft = savedSettings.copy(baseUrl = "https://unsaved-draft.test/v1")
            vm.fetchModelCatalogForDraft(draft, draftRawApiKey = "sk-unsaved-draft-key", presetId = "p1")
            runCurrent()
            coVerify(exactly = 1) {
                fetcher.fetch(match { it.baseUrl == "https://unsaved-draft.test/v1" }, "sk-unsaved-draft-key")
            }

            // 2. 输入框留空时自动回退方案密钥池首把 Key
            val poolAlias = ImageApiSettingsStore.presetApiKeyAlias("p1")
            ImageApiKeyPoolStore(apiKeyStore).saveKeys(poolAlias, listOf("sk-pool-first-key", "sk-pool-second-key"))
            vm.fetchModelCatalogForDraft(draft, draftRawApiKey = "", presetId = "p1")
            runCurrent()
            coVerify(exactly = 1) {
                fetcher.fetch(match { it.baseUrl == "https://unsaved-draft.test/v1" }, "sk-pool-first-key")
            }
        } finally {
            holder.clear()
            Dispatchers.resetMain()
        }
    }
}
