package com.mozhi.reader.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModelStore
import com.mozhi.reader.ai.provider.ImageModelCatalogFetcher
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ImageGenSettingsModelMemoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun switchingModelsRemembersOutgoingAndRestoresIncomingSamplingParameters() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = mockk<ImageApiSettingsStore>(relaxed = true)
        var config = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            model = "model-a",
            steps = 18,
            scale = 4.5f,
            sampler = "k_euler"
        )
        coEvery { store.update(any()) } coAnswers {
            config = firstArg<(ImageApiSettings) -> ImageApiSettings>()(config)
        }
        val context = mockk<Context>(relaxed = true)
        val filesDir = temporary.newFolder()
        every { context.filesDir } returns filesDir
        val holder = ViewModelStore()
        val model = ImageGenSettingsViewModel(
            context = context,
            store = store,
            apiKeyStore = mockk<ApiKeyStore>(relaxed = true),
            clientFactory = mockk(),
            mediaGeneration = mockk(),
            applicationScope = backgroundScope,
            catalogFetcher = mockk<ImageModelCatalogFetcher>(relaxed = true)
        )
        holder.put("image-settings", model)
        try {
            model.setModel("model-b")
            assertTrue(model.flushPendingWrites())
            assertEquals("model-b", config.model)
            assertEquals(18, config.steps)
            assertEquals(4.5f, config.scale, 0.001f)
            assertEquals("k_euler", config.sampler)

            model.setSteps(24)
            model.setScale(6.5f)
            model.setSampler("k_dpmpp_2m")
            assertTrue(model.flushPendingWrites())
            assertEquals(24, config.steps)
            assertEquals(6.5f, config.scale, 0.001f)
            assertEquals("k_dpmpp_2m", config.sampler)

            model.setModel("model-a")
            assertTrue(model.flushPendingWrites())
            assertEquals("model-a", config.model)
            assertEquals(18, config.steps)
            assertEquals(4.5f, config.scale, 0.001f)
            assertEquals("k_euler", config.sampler)

            model.setModel("MODEL-B")
            assertTrue(model.flushPendingWrites())
            assertEquals("MODEL-B", config.model)
            assertEquals(24, config.steps)
            assertEquals(6.5f, config.scale, 0.001f)
            assertEquals("k_dpmpp_2m", config.sampler)

            val memory = File(filesDir, "nai-vision/model-params-v1.json")
            assertTrue(memory.isFile)
        } finally {
            holder.clear()
            Dispatchers.resetMain()
        }
    }
}