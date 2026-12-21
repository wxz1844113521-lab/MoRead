package com.mozhi.reader.feature.settings

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.feature.illustrationv2.center.ApiSettingsCard
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class ImageGenSettingsApiCardTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun state(hasKey: Boolean = true) = ImageGenSettingsUiState(
        isLoaded = true,
        settings = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://api.novelai.net",
            model = "nai-diffusion-4-5-full",
            size = "832x1216",
            activePresetId = "p1"
        ),
        presets = listOf(
            ImageApiPreset("p1", "墨色方案", ImageApiProvider.NOVELAI,
                ImageProviderProfile(model = "nai-diffusion-4-5-full")),
            ImageApiPreset("p2", "水彩方案", ImageApiProvider.NOVELAI,
                ImageProviderProfile(model = "nai-diffusion-4-5-full")),
            ImageApiPreset("p3", "电影镜头长名称方案", ImageApiProvider.OPENAI_IMAGES,
                ImageProviderProfile(model = "gpt-image-1"))
        ),
        hasApiKey = hasKey
    )

    private fun vm() = mockk<ImageGenSettingsViewModel>(relaxed = true).also {
        every { it.clearApiKey() } returns CompletableDeferred(true)
        every { it.saveApiKey(any()) } returns CompletableDeferred(true)
    }

    private fun setContent(viewModel: ImageGenSettingsViewModel = vm(), hasKey: Boolean = true) {
        val uiState = state(hasKey)
        compose.setContent {
            MaterialTheme {
                Surface { ApiSettingsCard(uiState, viewModel) }
            }
        }
    }

    @Test fun schemesAndProvidersHaveDistinctSelectionSurfaces() {
        val viewModel = vm()
        setContent(viewModel)

        compose.onNodeWithTag("center-preset-row").assertIsDisplayed()
        compose.onNodeWithTag("center-preset-p1").assertIsSelected()
        compose.onNodeWithTag("center-preset-p2").assertIsNotSelected().performClick()
        verify(exactly = 1) { viewModel.applyPreset("p2") }

        compose.onNodeWithTag("center-provider-row").assertIsDisplayed().performClick()
        compose.onNodeWithTag("center-provider-novelai").assertIsSelected()
        compose.onNodeWithTag("center-provider-openai_images").assertIsNotSelected().performClick()
        verify(exactly = 1) { viewModel.setProvider(ImageApiProvider.OPENAI_IMAGES) }
        compose.onNodeWithText(context.getString(R.string.v133_image_gen_section_provider)).assertIsDisplayed()
    }

    @Test fun connectionSummaryUsesTwoNonTruncatedKeyValueRows() {
        setContent()

        compose.onNodeWithTag("center-settings-summary-host", useUnmergedTree = true)
            .assertTextEquals("https://api.novelai.net")
        compose.onNodeWithTag("center-settings-summary-model", useUnmergedTree = true)
            .assertTextEquals("nai-diffusion-4-5-full · 832x1216")
        compose.onNodeWithTag("center-settings-base-url").assertDoesNotExist()
        compose.onNodeWithTag("center-settings-connection").performClick()
        compose.onNodeWithTag("center-settings-base-url").assertIsDisplayed()
    }

    @Test fun deletingKeyAsksForConfirmationBeforeClearing() {
        val viewModel = vm()
        setContent(viewModel)

        compose.onNodeWithTag("center-settings-key-delete").assertIsDisplayed().performClick()
        compose.onNodeWithText(context.getString(R.string.v133_image_gen_delete_key_title)).assertIsDisplayed()
        verify(exactly = 0) { viewModel.clearApiKey() }

        compose.onNodeWithTag("center-settings-key-delete-cancel").performClick()
        compose.onNodeWithTag("center-settings-key-delete-confirm").assertDoesNotExist()
        verify(exactly = 0) { viewModel.clearApiKey() }

        compose.onNodeWithTag("center-settings-key-delete").performClick()
        compose.onNodeWithTag("center-settings-key-delete-confirm").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { viewModel.clearApiKey() }
    }
}