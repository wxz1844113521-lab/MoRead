package com.mozhi.reader.feature.settings

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.ui.theme.MoReadTheme
import io.mockk.mockk
import io.mockk.coEvery
import io.mockk.every
import kotlinx.coroutines.CompletableDeferred
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageModelPickerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun searchFiltersAndSelectionCommitsTheRealSettingsField() {
        val model = mockk<ImageGenSettingsViewModel>(relaxed = true)
        coEvery { model.flushPendingWrites(any()) } returns true
        every { model.setModel(any()) } returns CompletableDeferred(true)
        compose.setContent {
            MoReadTheme {
                ImageGenSettingsContent(ImageGenSettingsUiState(isLoaded = true,
                    settings = ImageApiSettings(model = "old"),
                    modelCatalog = ImageModelCatalogState(visible = true, models = listOf("gpt-image-1", "custom-painter"))), {}, model)
            }
        }
        compose.onNode(hasSetTextAction() and hasText(text(R.string.image_model_search))).performTextInput("custom")
        compose.onNodeWithText("gpt-image-1").assertDoesNotExist()
        compose.onNodeWithText("custom-painter").performClick()
        verify(exactly = 1) { model.setModel("custom-painter") }
        verify(exactly = 1) { model.dismissModelCatalog() }
        verify(exactly = 0) { model.testGenerate() }
    }

    @Test fun loadingErrorRetryAndDismissDoNotSelectAModel() {
        var retries = 0
        var dismissals = 0
        var selected = ""
        compose.setContent {
            MoReadTheme { ImageModelCatalogDialog(ImageModelCatalogState(visible = true, error = "HTTP 403"), "old",
                { selected = it }, { retries++ }, { dismissals++ }) }
        }
        compose.onNodeWithText("HTTP 403").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.image_model_retry)).performClick()
        compose.onNodeWithText(text(R.string.image_model_close)).performClick()
        assertEquals(1, retries)
        assertEquals(1, dismissals)
        assertEquals("", selected)
    }

    @Test fun fetchButtonStaysReachableInTheSettingsForm() {
        val model = mockk<ImageGenSettingsViewModel>(relaxed = true)
        coEvery { model.flushPendingWrites(any()) } returns true
        compose.setContent {
            MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(isLoaded = true), {}, model) }
        }
        compose.onNodeWithTag("image-service-model").performClick()
        compose.onNodeWithTag("image-fetch-models").assertIsDisplayed().performClick()
        compose.waitForIdle()
        verify(exactly = 1) { model.fetchModelCatalog(null, ImageApiProvider.OPENAI_IMAGES) }
        verify(exactly = 0) { model.testGenerate() }
    }

    @Test fun editedBaseUrlIsCommittedBeforeFetchWithPresetIdentity() {
        val model = mockk<ImageGenSettingsViewModel>(relaxed = true)
        coEvery { model.flushPendingWrites(any()) } returns true
        every { model.setBaseUrl(any()) } returns CompletableDeferred(true)
        compose.setContent {
            MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(isLoaded = true,
                settings = ImageApiSettings(activePresetId = "preset-first", baseUrl = "https://old.test/v1")), {}, model) }
        }
        compose.onNodeWithTag("image-service-advanced").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("Base URL")).performScrollTo()
            .performTextReplacement("https://new.test/v1")
        compose.onNodeWithTag("image-fetch-models").performScrollTo().performClick()
        compose.waitForIdle()
        verifyOrder {
            model.setBaseUrl("https://new.test/v1")
            model.fetchModelCatalog("preset-first", ImageApiProvider.OPENAI_IMAGES)
        }
        verify(exactly = 0) { model.testGenerate() }
    }

    @Test fun catalogErrorsResolveInTheCurrentInterfaceLanguage() {
        compose.setContent {
            MoReadTheme { ImageModelCatalogDialog(ImageModelCatalogState(visible = true, error = "legacy",
                localizedError = UiText.of(R.string.image_model_http_error, 403)), "", {}, {}, {}) }
        }
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.image_model_http_error, 403))
            .assertIsDisplayed()
        compose.onNodeWithText("legacy").assertDoesNotExist()
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)
}
