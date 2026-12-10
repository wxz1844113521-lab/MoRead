package com.mozhi.reader.feature.settings

import com.mozhi.reader.ai.provider.CatalogModel
import com.mozhi.reader.ai.provider.ImageModelCatalogFetcher
import com.mozhi.reader.ai.provider.ModelCatalogResult
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.media.ImageApiSettings
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ImageModelCatalogControllerTest {
    @Test fun loadingThenSelectionListIsBoundToTheSourcePreset() = runTest {
        val answer = CompletableDeferred<ModelCatalogResult>()
        val fetcher = mockk<ImageModelCatalogFetcher>()
        coEvery { fetcher.fetch(any(), any()) } coAnswers { answer.await() }
        val controller = ImageModelCatalogController(this, fetcher)
        val settings = ImageApiSettings(activePresetId = "first", baseUrl = "https://first.test/v1")
        controller.fetch(settings, "test-key")
        assertTrue(controller.state.value.loading)
        runCurrent()
        answer.complete(ModelCatalogResult.Success(listOf(CatalogModel("painter", AiModelType.IMAGE))))
        runCurrent()
        assertFalse(controller.state.value.loading)
        assertEquals(listOf("painter"), controller.state.value.models)
        assertTrue(controller.state.value.matches(settings))
        assertFalse(controller.state.value.matches(settings.copy(activePresetId = "second")))
        assertFalse(controller.state.value.matches(settings.copy(baseUrl = "https://second.test/v1")))
    }

    @Test fun closingOrReplacingRequestPreventsLateResults() = runTest {
        val first = CompletableDeferred<ModelCatalogResult>()
        val fetcher = mockk<ImageModelCatalogFetcher>()
        coEvery { fetcher.fetch(any(), "first") } coAnswers { first.await() }
        coEvery { fetcher.fetch(any(), "second") } returns ModelCatalogResult.Success(listOf(CatalogModel("new", AiModelType.IMAGE)))
        val controller = ImageModelCatalogController(this, fetcher)
        controller.fetch(ImageApiSettings(), "first")
        runCurrent()
        controller.fetch(ImageApiSettings(activePresetId = "second"), "second")
        runCurrent()
        first.complete(ModelCatalogResult.Success(listOf(CatalogModel("old", AiModelType.IMAGE))))
        runCurrent()
        assertEquals(listOf("new"), controller.state.value.models)
        controller.dismiss()
        assertFalse(controller.state.value.visible)
        assertTrue(controller.state.value.models.isEmpty())
    }

    @Test fun failureCanBeRetriedAndUnexpectedErrorIsSanitized() = runTest {
        val fetcher = mockk<ImageModelCatalogFetcher>()
        coEvery { fetcher.fetch(any(), any()) } throws IllegalStateException("test-secret")
        val controller = ImageModelCatalogController(this, fetcher)
        controller.fetch(ImageApiSettings(), "test-secret")
        runCurrent()
        assertEquals("", controller.state.value.error)
        assertFalse(controller.state.value.loading)
        coEvery { fetcher.fetch(any(), any()) } returns ModelCatalogResult.Success(listOf(CatalogModel("recovered", AiModelType.IMAGE)))
        controller.fetch(ImageApiSettings(), "test-secret")
        runCurrent()
        assertNull(controller.state.value.error)
        assertEquals(listOf("recovered"), controller.state.value.models)
    }
}
