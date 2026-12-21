package com.mozhi.reader.feature.settings

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.StDirectorPresetFile
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.ui.theme.MoReadTheme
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

    private fun globalFixture() = ImageGenGlobalState(
        loaded = true,
        configuredPolicy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.SMART_ASSISTED,
            density = IllustrationDensity.RICH,
            preGenerateChapters = 3
        ),
        styles = StylePresetState(
            presets = listOf(
                StylePreset(
                    id = "s1",
                    name = "雨夜水墨",
                    artistTags = "ink wash",
                    boundSize = "832x1216",
                    builtIn = true
                )
            ),
            globalStyleId = "s1"
        ),
        directorFile = DirectorPresetFile(
            presets = listOf(
                DirectorPreset(
                    id = "d1",
                    name = "大乘初期·正文文生图导演蒸馏版（单图Tag）",
                    targetModelType = DirectorModelType.TAG,
                    systemPrompt = "direct the scene"
                )
            ),
            activePresetId = "d1",
            followModelType = false
        ),
        stFile = StDirectorPresetFile(
            presets = listOf(StPresetDocument(id = "st1", name = "仙侠整章多图模板")),
            activePresetId = "st1"
        ),
        globalLore = listOf(
            LoreEntry(id = "l1", title = "全局设定一", scope = LoreScope.GLOBAL, enabled = true, content = "content"),
            LoreEntry(id = "l2", title = "全局设定二", scope = LoreScope.GLOBAL, enabled = false, content = "content")
        )
    )

    private fun setContent(
        global: ImageGenGlobalState = ImageGenGlobalState(loaded = true),
        loaded: Boolean = true,
        schemeSummary: String = "墨色方案 · nai-diffusion-4-5-full · 832x1216",
        onAnalysisEnabled: (Boolean) -> Unit = {},
        onImageConcurrencyChange: (Int) -> Unit = {},
        onMaxShotsPerChapterChange: (Int) -> Unit = {},
        stylePage: @Composable () -> Unit = { Text("style-page-marker") },
        directorPage: @Composable () -> Unit = { Text("director-page-marker") },
        lorePage: @Composable () -> Unit = { Text("lore-page-marker") }
    ) {
        compose.setContent {
            MoReadTheme {
                Surface {
                    ImageGenSettingsContent(
                        global = global,
                        loaded = loaded,
                        onBack = {},
                        apiSection = { Text("api-card") },
                        onAnalysisEnabled = onAnalysisEnabled,
                        onImageConcurrencyChange = onImageConcurrencyChange,
                        onMaxShotsPerChapterChange = onMaxShotsPerChapterChange,
                        schemeSummary = schemeSummary,
                        stylePage = stylePage,
                        directorPage = directorPage,
                        lorePage = lorePage
                    )
                }
            }
        }
    }

    @Test fun homeShowsThreePaperInkGroupsAndCompactSummaries() {
        setContent(global = globalFixture())

        compose.onNodeWithText(context.getString(R.string.v134_settings_section_api_defaults)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v134_settings_section_creation_presets)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v134_settings_section_diagnostics)).assertIsDisplayed()

        compose.onNodeWithTag("image-gen-settings-scheme").assertIsDisplayed()
        compose.onNodeWithText("墨色方案 · nai-diffusion-4-5-full · 832x1216").assertIsDisplayed()
        compose.onNodeWithTag("image-gen-analysis-enabled").assertIsDisplayed()
        compose.onNodeWithTag("image-gen-execution-card").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v139_exec_card_title)).assertIsDisplayed()
        compose.onNodeWithTag("image-gen-settings-policy").assertDoesNotExist()

        compose.onNodeWithTag("image-gen-settings-style").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("雨夜水墨 · 832×1216").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("image-gen-settings-director").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(
            "单图：大乘初期·正文文生图导演蒸馏版（单图Tag） · 整章：仙侠整章多图模板"
        ).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("image-gen-settings-lore").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("已启用 1 条 · 共 2 条").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("image-gen-settings-diag").performScrollTo().assertIsDisplayed()

        // 新书默认策略页已彻底移除，主页只保留即点即存的「生图速度与数量」。
        compose.onNodeWithTag("image-gen-policy-sheet").assertDoesNotExist()
        compose.onNodeWithTag("image-gen-defaults-save").assertDoesNotExist()
    }

    @Test fun emptyGlobalPresetsFallBackToConciseSummaries() {
        setContent(global = ImageGenGlobalState(loaded = true))

        compose.onNodeWithText(context.getString(R.string.v134_settings_style_summary_unset))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("已启用 0 条 · 共 0 条").performScrollTo().assertIsDisplayed()
    }

    @Test fun homeRowsNavigateIntoPaperSubpagesAndBackReturnsHome() {
        setContent(global = globalFixture())

        compose.onNodeWithTag("image-gen-settings-scheme").performScrollTo().performClick()
        compose.onNodeWithTag("image-gen-scheme-page").assertIsDisplayed()
        compose.onNodeWithText("api-card").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithTag("image-gen-settings-screen").assertIsDisplayed()

        compose.onNodeWithTag("image-gen-settings-style").performScrollTo().performClick()
        compose.onNodeWithTag("image-gen-style-page").assertIsDisplayed()
        compose.onNodeWithText("style-page-marker").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithTag("image-gen-settings-screen").assertIsDisplayed()

        compose.onNodeWithTag("image-gen-settings-director").performScrollTo().performClick()
        compose.onNodeWithTag("image-gen-director-page").assertIsDisplayed()
        compose.onNodeWithText("director-page-marker").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithTag("image-gen-settings-screen").assertIsDisplayed()

        compose.onNodeWithTag("image-gen-settings-lore").performScrollTo().performClick()
        compose.onNodeWithTag("image-gen-lore-page").assertIsDisplayed()
        compose.onNodeWithText("lore-page-marker").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithTag("image-gen-settings-screen").assertIsDisplayed()
    }

    @Test fun executionCardOpensWheelPickersAndAppliesCustomShotLimitImmediately() {
        var concurrency: Int? = null
        var shotLimit: Int? = null
        setContent(
            global = ImageGenGlobalState(loaded = true, imageConcurrency = 2, maxShotsPerChapter = 4),
            onImageConcurrencyChange = { concurrency = it },
            onMaxShotsPerChapterChange = { shotLimit = it }
        )

        compose.onNodeWithTag("image-gen-execution-card").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("image-gen-concurrency-row").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("wheel-picker-sheet").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("wheel-picker-item-3").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("wheel-picker-confirm").performClick()

        compose.runOnIdle { assertEquals(3, concurrency) }

        compose.onNodeWithTag("image-gen-shot-limit-row").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("wheel-picker-sheet").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("wheel-picker-list").performScrollToNode(hasTestTag("wheel-picker-item-7"))
        compose.onNodeWithTag("wheel-picker-item-7").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("wheel-picker-confirm").performClick()

        compose.runOnIdle { assertEquals(7, shotLimit) }
    }

    @Test fun analysisSwitchReportsTheInvertedValue() {
        var enabled: Boolean? = null
        setContent(global = ImageGenGlobalState(loaded = true), onAnalysisEnabled = { enabled = it })

        compose.onNodeWithTag("image-gen-analysis-enabled").performScrollTo().performClick()

        assertFalse(checkNotNull(enabled))
    }

    @Test fun loadingStateSkipsTheList() {
        setContent(loaded = false)
        compose.onNodeWithTag("image-gen-settings-screen").assertDoesNotExist()
    }

    @Test fun diagnosticsRowOpensPaperDiagnosticsBottomSheet() {
        setContent()

        compose.onNodeWithTag("image-gen-settings-diag").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("image-gen-diag-sheet").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("image-gen-diag-sheet").assertIsDisplayed()
    }
}
