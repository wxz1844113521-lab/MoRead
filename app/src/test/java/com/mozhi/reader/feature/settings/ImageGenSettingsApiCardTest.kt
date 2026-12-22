package com.mozhi.reader.feature.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.KeyHealthSnapshot
import com.mozhi.reader.ai.media.KeyHealthState
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.LinkedDirectorModes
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

    private fun state(
        hasKey: Boolean = true,
        dispatch: ImageGenerationDispatchSettings = ImageGenerationDispatchSettings(),
        keyCounts: Map<String, Int> = emptyMap(),
        keyPools: Map<String, List<KeyHealthSnapshot>> = emptyMap()
    ) = ImageGenSettingsUiState(
        isLoaded = true,
        settings = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://api.novelai.net",
            model = "nai-diffusion-4-5-full",
            size = "832x1216",
            activePresetId = "p1"
        ),
        presets = listOf(
            ImageApiPreset(
                "p1", "墨色方案", ImageApiProvider.NOVELAI,
                ImageProviderProfile(
                    model = "nai-diffusion-4-5-full",
                    size = "832x1216",
                    linkedStylePresetId = "s1",
                    linkedDirectorMode = LinkedDirectorModes.BUILTIN
                )
            ),
            ImageApiPreset(
                "p2", "水彩方案", ImageApiProvider.NOVELAI,
                ImageProviderProfile(model = "nai-diffusion-4-5-full", size = "1024x1024")
            )
        ),
        dispatchSettings = dispatch,
        hasApiKey = hasKey,
        keyCountsByPresetId = keyCounts,
        keyPoolByPresetId = keyPools
    )

    private fun vm() = mockk<ImageGenSettingsViewModel>(relaxed = true).also {
        every { it.clearApiKey() } returns CompletableDeferred(true)
        every { it.saveApiKey(any()) } returns CompletableDeferred(true)
    }

    private fun setContent(
        viewModel: ImageGenSettingsViewModel = vm(),
        hasKey: Boolean = true,
        dispatch: ImageGenerationDispatchSettings = ImageGenerationDispatchSettings(),
        keyCounts: Map<String, Int> = emptyMap(),
        keyPools: Map<String, List<KeyHealthSnapshot>> = emptyMap()
    ) {
        val uiState = state(hasKey, dispatch, keyCounts, keyPools)
        compose.setContent {
            MaterialTheme {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        ApiSettingsCard(
                            state = uiState,
                            viewModel = viewModel,
                            stylePresets = listOf(StylePreset(id = "s1", name = "雨夜水墨"))
                        )
                    }
                }
            }
        }
    }

    @Test fun schemeListShowsActiveBadgeLinksAndSwitchesOnTap() {
        val viewModel = vm()
        setContent(viewModel)

        compose.onNodeWithTag("scheme-list-screen").assertIsDisplayed()
        compose.onNodeWithTag("center-preset-active-badge-p1", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("center-preset-link-p1", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("center-preset-p2").performClick()
        verify(exactly = 1) { viewModel.applyPreset("p2") }
    }

    @Test fun editButtonOpensCohesiveEditorWithStickySaveAndKeyToggle() {
        val viewModel = vm()
        setContent(viewModel)

        compose.onNodeWithTag("center-preset-edit-p1").performClick()
        compose.onNodeWithTag("scheme-editor-screen").assertIsDisplayed()
        compose.onNodeWithTag("center-settings-base-url").assertIsDisplayed()
        compose.onNodeWithTag("center-settings-fetch-models").assertIsDisplayed()
        compose.onNodeWithTag("scheme-editor-key-toggle").assertIsDisplayed()
        compose.onNodeWithTag("scheme-editor-action-bar").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("center-settings-save").performScrollTo().performClick()
        verify(exactly = 1) { viewModel.saveSchemeDraft("p1", "墨色方案", any(), null, false) }
    }

    @Test fun deletingKeyInEditorAsksForConfirmationBeforeClearing() {
        val viewModel = vm()
        setContent(viewModel)

        compose.onNodeWithTag("center-preset-edit-p1").performClick()
        compose.onNodeWithTag("center-settings-key-delete").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.v133_image_gen_delete_key_title)).assertIsDisplayed()
        verify(exactly = 0) { viewModel.clearApiKey() }

        compose.onNodeWithTag("center-settings-key-delete-cancel").performClick()
        compose.onNodeWithTag("center-settings-key-delete-confirm").assertDoesNotExist()
        verify(exactly = 0) { viewModel.clearApiKey() }

        compose.onNodeWithTag("center-settings-key-delete").performScrollTo().performClick()
        compose.onNodeWithTag("center-settings-key-delete-confirm").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { viewModel.clearApiKey() }
    }

    @Test fun overflowMenuSupportsDuplicateAndDeleteConfirm() {
        val viewModel = vm()
        setContent(viewModel)

        compose.onNodeWithTag("center-preset-more-p2").performClick()
        compose.onNodeWithTag("center-preset-duplicate-p2").performClick()
        verify(exactly = 1) { viewModel.duplicatePreset("p2") }

        compose.onNodeWithTag("center-preset-more-p2").performClick()
        compose.onNodeWithTag("center-preset-delete-p2").performClick()
        compose.onNodeWithTag("center-preset-delete-confirm").performClick()
        verify(exactly = 1) { viewModel.deletePreset("p2") }
    }

    @Test fun keyPoolShowsMaskedRowsBadgeAndSupportsBatchAddAndSingleDelete() {
        val viewModel = vm()
        val pools = mapOf(
            "p1" to listOf(
                KeyHealthSnapshot("h1", "pst-***1111", KeyHealthState.READY),
                KeyHealthSnapshot("h2", "pst-***2222", KeyHealthState.COOLDOWN, remainingCooldownSeconds = 30)
            )
        )
        setContent(viewModel = viewModel, keyCounts = mapOf("p1" to 2), keyPools = pools)

        compose.onNodeWithText("2 把密钥", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("center-preset-edit-p1").performClick()
        compose.onNodeWithTag("scheme-editor-keypool-list").assertIsDisplayed()
        compose.onNodeWithText("pst-***1111").assertIsDisplayed()
        compose.onNodeWithText("pst-***2222").assertIsDisplayed()

        compose.onNodeWithTag("scheme-editor-keypool-remove-h2").performClick()
        verify(exactly = 1) { viewModel.removeKeyFromPool("h2", "p1") }

        compose.onNodeWithTag("center-settings-key").performTextInput("pst-new-3333\npst-new-4444")
        compose.onNodeWithTag("scheme-editor-keypool-add").performClick()
        verify(exactly = 1) { viewModel.addKeysToPool("pst-new-3333\npst-new-4444", "p1") }
    }

    @Test fun multiSchemeRotationCardTogglesDispatchAndChecksPresets() {
        val viewModel = vm()
        setContent(
            viewModel = viewModel,
            dispatch = ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("p1"))
        )

        compose.onNodeWithTag("scheme-rotation-card").assertIsDisplayed()
        compose.onNodeWithTag("scheme-rotation-preset-p2").performClick()
        verify(exactly = 1) { viewModel.toggleDispatchPreset("p2") }

        compose.onNodeWithTag("scheme-rotation-switch").performClick()
        verify(exactly = 1) { viewModel.setDispatchEnabled(false) }
    }
}
