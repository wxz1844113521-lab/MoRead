package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class BookIllustrationSettingsSheetTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun center() = IllustrationCenterState(
        ready = true,
        bookId = 7L,
        chapterIndex = 2,
        bookTitle = "山河故人",
        chapterTitle = "第三章",
        automationPolicy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.SMART_ASSISTED,
            density = IllustrationDensity.STANDARD,
            preGenerateChapters = 2
        ),
        newBookDefaultPolicy = IllustrationAutomationPolicy()
    )

    private fun settings() = ImageGenSettingsUiState(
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
                ImageProviderProfile(model = "nai-diffusion-4-5-full"))
        )
    )

    private fun setSheet(
        characterState: ReaderCharacterLibraryState = ReaderCharacterLibraryState(
            ready = true,
            settings = com.mozhi.reader.core.characteranalysis.AutoAnalysisSettings(),
            bookOverride = null
        ),
        onApplyPreset: (String) -> Unit = {},
        onSetOverride: (Boolean, Boolean) -> Unit = { _, _ -> },
        onDismiss: () -> Unit = {},
        onOpenGlobalSettings: () -> Unit = {},
        onReconfigure: () -> Unit = {},
        onSaveAsDefault: () -> Unit = {},
        styleStore: StylePresetStore? = null
    ) {
        compose.setContent {
            MaterialTheme {
                Surface {
                    BookIllustrationSettingsContent(
                        center = center(),
                        settings = settings(),
                        characterState = characterState,
                        onApplyPreset = onApplyPreset,
                        onSetBookAnalysisOverride = onSetOverride,
                        onDismiss = onDismiss,
                        onOpenGlobalSettings = onOpenGlobalSettings,
                        onReconfigure = onReconfigure,
                        onSaveAsDefault = onSaveAsDefault,
                        styleStore = styleStore
                    )
                }
            }
        }
    }

    @Test fun sheetKeepsBookOverridesAndNoCredentialForm() {
        setSheet()

        compose.onNodeWithTag("book-illustration-settings").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v132_book_settings_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v134_book_settings_global_title)).assertIsDisplayed()
        compose.onNodeWithTag("book-settings-open-global").assertIsDisplayed()
        compose.onNodeWithTag("book-settings-reconfigure").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("book-settings-save-default").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings-advanced-fold").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("book-settings-auto-summary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("智能辅助 · 标准 · 提前 2 章").performScrollTo().assertIsDisplayed()
        // URL / 模型 / Key 表单与诊断导出都已迁到外部独立设置页。
        compose.onNodeWithTag("center-settings-base-url").assertDoesNotExist()
        compose.onNodeWithTag("center-settings-model").assertDoesNotExist()
        compose.onNodeWithTag("center-settings-key").assertDoesNotExist()
        compose.onNodeWithTag("settings-diag-fold").assertDoesNotExist()
    }

    @Test fun activeSchemeSummaryAndOneTapPresetSwitch() {
        var applied: String? = null
        setSheet(onApplyPreset = { applied = it })

        compose.onNodeWithText("墨色方案 · nai-diffusion-4-5-full · 832x1216").assertIsDisplayed()
        compose.onNodeWithTag("book-settings-preset-p2").performClick()
        assertEquals("p2", applied)
    }

    @Test fun manageSchemesJumpsToTheStandaloneSettingsPage() {
        var opened = false
        setSheet(onOpenGlobalSettings = { opened = true })

        compose.onNodeWithTag("book-settings-open-global").performClick()
        assertTrue(opened)
    }

    @Test fun bookAnalysisOverrideStartsOffAndWritesThrough() {
        var last: Pair<Boolean, Boolean>? = null
        setSheet(onSetOverride = { use, enabled -> last = use to enabled })

        compose.onNodeWithTag("nai-analysis-book-enabled").assertDoesNotExist()
        compose.onNodeWithTag("nai-analysis-book-override").performScrollTo().performClick()
        assertEquals(true to true, last)
        compose.onNodeWithTag("nai-analysis-book-enabled").assertIsDisplayed()
    }

    @Test fun bookStyleSwitchesBetweenFollowGlobalAndBookSpecific() {
        val store = StylePresetStore(File(temporary.root, "style-presets-v1.json"))
        store.savePreset(StylePreset(id = "custom-rain", name = "雨夜水墨", artistTags = "ink wash"))
        store.setGlobalStyle("custom-rain")
        setSheet(styleStore = store)

        compose.onNodeWithTag("book-settings-style-summary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("雨夜水墨 · 跟随全局").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("book-settings-style-book").performScrollTo().performClick()
        compose.waitUntil(5_000) { store.bookStyleId(7L) == "custom-rain" }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTextCount("雨夜水墨 · 本书专用") > 0
        }
        compose.onNodeWithTag("book-settings-style-custom-rain").performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag("book-settings-style-follow").performScrollTo().performClick()
        compose.waitUntil(5_000) { store.bookStyleId(7L) == null }
        assertNull(store.bookStyleId(7L))
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTextCount("雨夜水墨 · 跟随全局") > 0
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}