package com.mozhi.reader.feature.settings

import androidx.lifecycle.ViewModelStore
import com.mozhi.reader.ai.provider.ImageModelCatalogFetcher
import com.mozhi.reader.ai.provider.ModelCatalogResult
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ImageModelFetchIntentTest {
    @Test fun dismissWhileSavingPreventsTheDeferredFetch() = runTest {
        withPendingWrite { model, _, fetcher, release ->
            model.fetchModelCatalog("first", ImageApiProvider.OPENAI_IMAGES)
            model.dismissModelCatalog()
            release.complete(Unit)
            runCurrent()
            coVerify(exactly = 0) { fetcher.fetch(any(), any()) }
        }
    }

    @Test fun changingPresetWhileSavingDoesNotFetchTheNewPreset() = runTest {
        withPendingWrite { model, config, fetcher, release ->
            model.fetchModelCatalog("first", ImageApiProvider.OPENAI_IMAGES)
            config.value = config.value.copy(activePresetId = "second")
            release.complete(Unit)
            runCurrent()
            coVerify(exactly = 0) { fetcher.fetch(any(), any()) }
        }
    }

    @Test fun savedAddressAndKeyAreUsedByTheFetch() = runTest {
        withPendingWrite { model, _, fetcher, release ->
            model.saveApiKey("new-key")
            model.fetchModelCatalog("first", ImageApiProvider.OPENAI_IMAGES)
            release.complete(Unit)
            runCurrent()
            coVerify(exactly = 1) { fetcher.fetch(match { it.baseUrl == "https://new.test/v1" }, "new-key") }
        }
    }


    @Test fun capabilityUsesSavedSettingsWithoutCallingGeneration() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = mockk<ImageApiSettingsStore>(relaxed = true)
        val keys = mockk<ApiKeyStore>(relaxed = true)
        val config = ImageApiSettings(activePresetId = "first", provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net", model = "nai-diffusion-4-5-full")
        coEvery { store.current() } returns config
        every { keys.get(any()) } returns "local-test-key"
        val client = mockk<com.mozhi.reader.ai.client.ImageGenerationClient>()
        every { client.capabilities } returns com.mozhi.reader.ai.media.ImageCapabilities(imageToImage = true)
        val factory = mockk<com.mozhi.reader.ai.client.AiClientFactory>()
        coEvery { factory.imageGeneration() } returns com.mozhi.reader.ai.client.ResolvedImageGeneration(client, "NovelAI")
        val holder = ViewModelStore()
        val model = ImageGenSettingsViewModel(mockk(relaxed = true), store, keys, factory, mockk(), backgroundScope,
            mockk<ImageModelCatalogFetcher>(relaxed = true))
        holder.put("image-settings", model)
        try {
            org.junit.Assert.assertEquals(true, model.imageToImageCapability(config))
            coVerify(exactly = 0) { client.generateImages(any<String>(), any(), any()) }
            coVerify(exactly = 0) { client.generateImages(any<com.mozhi.reader.ai.client.ImageRequest>()) }
        } finally {
            holder.clear()
            Dispatchers.resetMain()
        }
    }

    private suspend fun TestScope.withPendingWrite(
        block: suspend TestScope.(ImageGenSettingsViewModel, Config, ImageModelCatalogFetcher, CompletableDeferred<Unit>) -> Unit
    ) {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = mockk<ImageApiSettingsStore>(relaxed = true)
        val keys = mockk<ApiKeyStore>(relaxed = true)
        val config = Config(ImageApiSettings(activePresetId = "first", baseUrl = "https://old.test/v1"))
        val release = CompletableDeferred<Unit>()
        var key = "old-key"
        coEvery { store.current() } answers { config.value }
        coEvery { store.update(any()) } coAnswers {
            release.await()
            config.value = firstArg<(ImageApiSettings) -> ImageApiSettings>()(config.value)
        }
        every { keys.get(any()) } answers { key }
        every { keys.put(any(), any()) } answers { key = secondArg(); Unit }
        val fetcher = mockk<ImageModelCatalogFetcher>()
        coEvery { fetcher.fetch(any(), any()) } returns ModelCatalogResult.Success(emptyList())
        val holder = ViewModelStore()
        val model = ImageGenSettingsViewModel(mockk(relaxed = true), store, keys, mockk(), mockk(), backgroundScope, fetcher)
        holder.put("image-settings", model)
        try {
            model.setBaseUrl("https://new.test/v1")
            block(model, config, fetcher, release)
        } finally {
            release.complete(Unit)
            holder.clear()
            Dispatchers.resetMain()
        }
    }

    private class Config(var value: ImageApiSettings)
}
