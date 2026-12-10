package com.mozhi.reader.feature.settings

import com.mozhi.reader.R
import org.robolectric.RuntimeEnvironment
import android.app.Application
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import io.mockk.mockk
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageGenSettingsImeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun advancedPromptFieldsStayCollapsedUntilSelected() {
        val model = mockk<ImageGenSettingsViewModel>(relaxed = true)
        compose.setContent {
            MoReadTheme {
                ImageGenSettingsContent(
                    ImageGenSettingsUiState(
                        isLoaded = true,
                        settings = ImageApiSettings(provider = ImageApiProvider.OPENAI_CHAT)
                    ),
                    {},
                    model
                )
            }
        }

        compose.onNodeWithText(localized(R.string.image_gen_system_prompt_title)).assertDoesNotExist()
        compose.onNodeWithText(localized(R.string.image_gen_prompt_settings_title))
            .performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText(localized(R.string.image_gen_system_prompt_label))).assertDoesNotExist()
        compose.onNodeWithText(localized(R.string.image_gen_system_prompt_title))
            .performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText(localized(R.string.image_gen_system_prompt_label))).assertExists()
        compose.onNode(hasSetTextAction() and hasText(localized(R.string.image_gen_user_prefix_label))).assertDoesNotExist()
    }

    @Test fun novelAiOffersOptionalPromptsWithoutOpeningAllEditors() {
        val model = mockk<ImageGenSettingsViewModel>(relaxed = true)
        compose.setContent {
            MoReadTheme {
                ImageGenSettingsContent(
                    ImageGenSettingsUiState(
                        isLoaded = true,
                        settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI)
                    ), {}, model
                )
            }
        }

        compose.onNodeWithText(localized(R.string.image_gen_prompt_settings_title))
            .performScrollTo().performClick()
        compose.onNodeWithText(localized(R.string.image_gen_system_prompt_title)).assertExists()
        compose.onNodeWithText(localized(R.string.image_gen_user_prefix_title))
            .performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText(localized(R.string.image_gen_user_prefix_label)))
            .assertExists()
        compose.onNode(hasSetTextAction() and hasText(localized(R.string.image_gen_system_prompt_label)))
            .assertDoesNotExist()
    }

    @Test fun keyboardResizesTheFormOnceAndAllParametersRemainReachable() {
        lateinit var view: View
        val model = mockk<ImageGenSettingsViewModel>(relaxed = true)
        compose.setContent {
            val current = LocalView.current
            SideEffect { view = current }
            MoReadTheme {
                ImageGenSettingsContent(ImageGenSettingsUiState(isLoaded = true,
                    settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI)), {}, model)
            }
        }
        fun insets(keyboard: Int) {
            compose.runOnIdle {
                ViewCompat.dispatchApplyWindowInsets(view, WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 32, 0, 0))
                    .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 24))
                    .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
                    .setVisible(WindowInsetsCompat.Type.ime(), keyboard > 0).build())
            }
            compose.waitForIdle()
        }
        insets(0)
        val formBefore = compose.onNodeWithTag("image-settings-form").getUnclippedBoundsInRoot()
        compose.onNode(hasSetTextAction() and hasText("Base URL")).performScrollTo().performClick()
        insets(360)
        val formAfter = compose.onNodeWithTag("image-settings-form").getUnclippedBoundsInRoot()
        val footer = compose.onNodeWithTag("image-settings-save-bar").getUnclippedBoundsInRoot()
        assertEquals("IME space must be applied exactly once", 336f,
            ((formBefore.bottom - formBefore.top) - (formAfter.bottom - formAfter.top)).value, 2f)
        assertTrue("form lost too much space: $formBefore / $formAfter", (formAfter.bottom - formAfter.top).value > 350f)
        assertTrue("save bar behind keyboard: $footer", footer.bottom.value <= view.rootView.height - 360f + 1f)
        compose.onNode(hasSetTextAction() and hasText("当前方案 API Key")).performScrollTo().assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText(localized(R.string.image_model_label))).performScrollTo().assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("图片尺寸")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("保存当前方案").assertIsDisplayed()
    }
    private fun localized(resourceId: Int) = RuntimeEnvironment.getApplication().getString(resourceId)
}
