package com.mozhi.reader.feature.settings

import androidx.lifecycle.ViewModelStore
import com.mozhi.reader.ai.provider.ImageModelCatalogFetcher
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.isOfficialNovelAiHost
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ImageGenSettingsNativeProtocolTest {
    @Test fun setNovelAiNativeProtocolPersistsTrueFalseAndAuto() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = mockk<ImageApiSettingsStore>(relaxed = true)
        var config = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://relay.example/v1",
            model = "nai-diffusion-5-full"
        )
        coEvery { store.update(any()) } coAnswers {
            config = firstArg<(ImageApiSettings) -> ImageApiSettings>()(config)
        }
        val holder = ViewModelStore()
        val model = ImageGenSettingsViewModel(
            context = mockk(relaxed = true),
            store = store,
            apiKeyStore = mockk<ApiKeyStore>(relaxed = true),
            clientFactory = mockk(),
            mediaGeneration = mockk(),
            applicationScope = backgroundScope,
            catalogFetcher = mockk<ImageModelCatalogFetcher>(relaxed = true)
        )
        holder.put("image-settings", model)
        try {
            model.setNovelAiNativeProtocol(true)
            assertTrue(model.flushPendingWrites())
            assertEquals(true, config.novelAiNativeProtocol)

            model.setNovelAiNativeProtocol(false)
            assertTrue(model.flushPendingWrites())
            assertEquals(false, config.novelAiNativeProtocol)

            model.setNovelAiNativeProtocol(null)
            assertTrue(model.flushPendingWrites())
            assertNull(config.novelAiNativeProtocol)
        } finally {
            holder.clear()
            Dispatchers.resetMain()
        }
    }

    @Test fun officialHostDetectionOnlyMatchesNovelAiDomain() {
        assertTrue(isOfficialNovelAiHost("https://api.novelai.net"))
        assertTrue(isOfficialNovelAiHost("https://image.novelai.net/ai/generate-image"))
        assertFalse(isOfficialNovelAiHost("https://relay.example/v1"))
        assertFalse(isOfficialNovelAiHost(""))
    }
}