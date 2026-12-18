package com.mozhi.reader.feature.settings

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class ImageGenSettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun setContent(
        global: ImageGenGlobalState = ImageGenGlobalState(loaded = true),
        loaded: Boolean = true,
        onSaveDefault: (IllustrationAutomationPolicy) -> Unit = {},
        onAnalysisEnabled: (Boolean) -> Unit = {}
    ) {
        compose.setContent {
            MaterialTheme {
                Surface {
                    ImageGenSettingsContent(
                        global = global,
                        loaded = loaded,
                        onBack = {},
                        apiSection = { Text("api-card") },
                        onSaveDefault = onSaveDefault,
                        onAnalysisEnabled = onAnalysisEnabled
                    )
                }
            }
        }
    }

    @Test fun standalonePageShowsApiDefaultsAnalysisAndDiagnostics() {
        setContent()

        compose.onNodeWithText(context.getString(R.string.v132_image_gen_settings_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v132_image_gen_defaults_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v132_image_gen_defaults_unset)).assertIsDisplayed()
        compose.onNodeWithTag("image-gen-defaults-save").assertIsDisplayed()
        compose.onNodeWithTag("image-gen-analysis-enabled").assertIsDisplayed()
        compose.onNodeWithTag("settings-diag-fold").assertIsDisplayed()
    }

    @Test fun savingDefaultsCarriesTheChosenModeAndDensity() {
        var saved: IllustrationAutomationPolicy? = null
        setContent(onSaveDefault = { saved = it })

        compose.onNodeWithTag("image-gen-defaults-mode-auto_illustration").performClick()
        compose.onNodeWithTag("image-gen-defaults-density-rich").performClick()
        compose.onNodeWithTag("image-gen-defaults-pregen-3").performClick()
        compose.onNodeWithTag("image-gen-defaults-save").performClick()

        val actual = checkNotNull(saved)
        assertEquals(IllustrationAutomationMode.AUTO_ILLUSTRATION, actual.mode)
        assertEquals(IllustrationDensity.RICH, actual.density)
        assertEquals(3, actual.preGenerateChapters)
    }

    @Test fun configuredDefaultPolicyIsSummarizedInTheCardSubtitle() {
        setContent(
            global = ImageGenGlobalState(
                loaded = true,
                configuredPolicy = IllustrationAutomationPolicy(
                    mode = IllustrationAutomationMode.SMART_ASSISTED,
                    density = IllustrationDensity.RICH,
                    preGenerateChapters = 3
                )
            )
        )

        val expected = context.getString(
            R.string.v132_image_gen_defaults_current,
            context.getString(R.string.illustration_automation_mode_smart),
            context.getString(R.string.illustration_automation_density_rich),
            3
        )
        compose.onNodeWithText(expected).assertIsDisplayed()
    }

    @Test fun immersiveDefaultNeedsExplicitAuthorizationBeforeSaving() {
        setContent()

        compose.onNodeWithTag("image-gen-defaults-mode-immersive").performClick()
        compose.onNodeWithTag("image-gen-defaults-immersive-auth").assertIsDisplayed()
        compose.onNodeWithTag("image-gen-defaults-save").assertIsNotEnabled()
        compose.onNodeWithTag("image-gen-defaults-immersive-auth").performClick()
        compose.onNodeWithTag("image-gen-defaults-save").assertIsEnabled()
    }

    @Test fun analysisSwitchReportsTheInvertedValue() {
        var enabled: Boolean? = null
        setContent(global = ImageGenGlobalState(loaded = true), onAnalysisEnabled = { enabled = it })

        compose.onNodeWithTag("image-gen-analysis-enabled").performClick()

        assertFalse(checkNotNull(enabled))
    }

    @Test fun loadingStateSkipsTheList() {
        setContent(loaded = false)
        compose.onNodeWithTag("image-gen-settings-screen").assertDoesNotExist()
    }
}