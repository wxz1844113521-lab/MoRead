package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.ai.illustrationv2.FrozenPromptSource
import com.mozhi.reader.ai.illustrationv2.PromptSourceField
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.ColorSchemePreset
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IllustrationV2VisualTest {
    @get:Rule val compose = createComposeRule()
    private val actions = IllustrationV2TestActions()

    private fun appearance(dark: Boolean = false) = AppearanceSettings(themeMode =
        if (dark) ThemeMode.DARK else ThemeMode.LIGHT, colorScheme = ColorSchemePreset.PAPER)

    private fun shot(status: ShotStatus = ShotStatus.CANDIDATE, review: ReviewStatus = ReviewStatus.CURRENT) =
        IllustrationShotUi(id = "shot-1", title = "拆开旧信", anchorLabel = "第 8 段后",
            description = "沈棠低头拆信，镜头靠近手部。", status = status, review = review,
            versions = listOf(IllustrationVersionUi("v1", "版本 1", assetAvailable = false),
                IllustrationVersionUi("v2", "版本 2", assetAvailable = false)),
            selectedVersionId = "v2", positive = "warm paper, ink illustration, opening an old letter",
            negative = "extra people, text, watermark", characterFields = listOf("沈棠" to "long dark hair, brown eyes"),
            recipeFingerprint = "sha256:7c2d…", canReview = true, generationAllowed = true, adoptionAllowed = true)

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/nai-c-visual/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun lightReaderSheetShowsAuthorizedExcerptsAndDoesNotGenerate() {
        val generated = mutableStateOf(0)
        val recording = object : IllustrationV2TestActions() {
            override fun onAnalyze() { generated.value++ }
        }
        compose.setContent { MoReadTheme(appearance()) {
            Surface(color = MaterialTheme.colorScheme.background) {
                IllustrationReaderPanel(IllustrationReaderState(
                    sourceExcerpts = listOf("雨落在旧书店的屋檐上。", "沈棠认出三年前的字迹。"),
                    castSummary = "沈棠 · 深灰外套", instruction = "保留原文情节，不增加人物。",
                    rules = IllustrationRulesSummary("墨色人物词条", "已挂载 8 条规则"),
                    settings = GenerationSettingsSummary("雨夜绘本", "NovelAI Diffusion V4.5", "832 × 1216", 1,
                        configured = true), analysisAllowed = true), recording)
            }
        } }
        compose.onNodeWithText("AI 拆分分镜 · 可能产生文本模型费用").assertIsEnabled()
        compose.onNodeWithText("雨落在旧书店的屋檐上。", substring = true).assertIsDisplayed()
        assert(generated.value == 0)
        screenshot("reading-panel-light")
    }

    @Test fun storyboardDisplaysOrderedStatusesAndEmptyState() {
        compose.setContent { MoReadTheme(appearance()) {
            IllustrationStoryboardPage(IllustrationStoryboardState(chapterTitle = "第十二章 雨夜来信",
                shots = listOf(shot(ShotStatus.ADOPTED), shot(ShotStatus.NOT_STARTED).copy(id = "shot-2", title = "窗边回望")),
                castSummary = "沈棠 · 深灰外套", settings = GenerationSettingsSummary("当前画风", "NovelAI", "832 × 1216", configured = true)), actions)
        } }
        compose.onNodeWithText("拆开旧信").assertIsDisplayed()
        screenshot("storyboard-light")
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("窗边回望"))
        compose.onNodeWithText("窗边回望").assertIsDisplayed()
        screenshot("storyboard-second-shot")
    }

    @Test fun shotDetailShowsStructuredFrozenPromptSourceAndTags() {
        val source = FrozenPromptSource("lore:style-7", PromptSourceKind.LORE_TRIGGERED,
            "雨夜画风设定", PromptSourceField.POSITIVE, listOf("muted colors", "paper texture"))
        compose.setContent { MoReadTheme(appearance()) {
            Surface(color = MaterialTheme.colorScheme.background) {
                IllustrationShotPage(shot().copy(promptSources = listOf(source)), actions)
            }
        } }
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("关键词触发设定"))
        compose.onNodeWithText("冻结提示词来源").assertIsDisplayed()
        compose.onNodeWithText("关键词触发设定").assertIsDisplayed()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("来源 ID：lore:style-7"))
        compose.onNodeWithText("来源 ID：lore:style-7").assertIsDisplayed()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("muted colors, paper texture"))
        compose.onNodeWithText("muted colors, paper texture").assertIsDisplayed()
    }

    @Test fun shotDetailShowsVersionsAndDisablesStaleReviewAndUnknownGeneration() {
        compose.setContent { MoReadTheme(appearance()) {
            IllustrationShotPage(shot(review = ReviewStatus.STALE), actions)
        } }
        compose.onNodeWithText("版本 1").performScrollTo().assertIsDisplayed()
        screenshot("shot-versions-light")
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(
            hasText("审核已失效，请先重新分析并审核。"))
        compose.onNodeWithText("审核已失效，请先重新分析并审核。").assertIsDisplayed()
        compose.onNodeWithTag("iv2-generate").assertIsNotEnabled()
        compose.onNodeWithTag("iv2-adopt").assertIsNotEnabled()
        screenshot("shot-stale-review")
    }

    @Test fun characterOutfitAndUnknownResultHaveActualRenderedStates() {
        var libraryOpened = false
        val recording = object : IllustrationV2TestActions() {
            override fun onManageCharacterLibrary() { libraryOpened = true }
        }
        compose.setContent { MoReadTheme(appearance(dark = true)) {
            IllustrationCharactersPage(IllustrationCharactersState(chapterTitle = "第十二章 雨夜来信",
                characters = listOf(IllustrationCharacterUi("shen", "沈棠", selected = true,
                    appearances = listOf(CharacterAppearanceUi("fixed", "固定外貌", "深棕色長发、琥珀色眼睛", true),
                        CharacterAppearanceUi("unlocked", "备用外貌", "青灰长衫", false)), selectedAppearanceId = "fixed",
                    outfits = listOf(CharacterOutfitUi("coat", "深灰外套", "米白衬衫 · 深灰长外套"),
                        CharacterOutfitUi("robe", "青灰长衫", "墨色腰带")), currentOutfitId = "coat")),
                editable = true), recording)
        } }
        compose.onNodeWithTag("iv2-manage-character-library").performClick()
        org.junit.Assert.assertTrue(libraryOpened)
        compose.onNodeWithText("深灰外套").performScrollTo().assertIsDisplayed()
        screenshot("character-outfit-dark")
    }

    @Test fun unknownResultOffersExplicitNewVersionRetry() {
        var retried = ""
        val retryActions = object : IllustrationV2TestActions() {
            override fun onRetryUnknown(shotId: String) { retried = shotId }
        }
        compose.setContent { MoReadTheme(appearance()) {
            IllustrationShotPage(shot(status = ShotStatus.UNKNOWN), retryActions)
        } }
        compose.onNodeWithText("上次请求结果未知。重试会创建新版本，旧版本仍会保留；采用中断请先核对图库与正文引用。")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("iv2-retry-unknown-new-version").performScrollTo().performClick()
        assert(retried == "shot-1")
        screenshot("shot-unknown-result")
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h640dp-mdpi")
    fun narrowEmptyStoryboardShowsErrorWithoutInventingShots() {
        compose.setContent { MoReadTheme(appearance(dark = true)) {
            IllustrationStoryboardPage(IllustrationStoryboardState(
                notices = listOf(IllustrationNotice("读取会话失败，请返回后重新加载。"))), actions)
        } }
        compose.onNodeWithText("读取会话失败，请返回后重新加载。").assertIsDisplayed()
        compose.onNodeWithText("尚无分镜。手选正文并分析后，在这里逐镜头审核。")
            .performScrollTo().assertIsDisplayed()
        screenshot("storyboard-empty-error-narrow-dark")
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h640dp-mdpi")
    fun narrowEmptyReaderDisablesAnalysis() {
        compose.setContent { MoReadTheme(appearance()) {
            Surface(color = MaterialTheme.colorScheme.background) {
                IllustrationReaderPanel(IllustrationReaderState(), actions)
            }
        } }
        compose.onNodeWithTag("iv2-analyze").performScrollTo().assertIsNotEnabled()
        screenshot("reading-empty-disabled-narrow")
    }

    @Test fun settingsKeepAdvancedCollapsedAndShowBlockingWarnings() {
        compose.setContent { MoReadTheme(appearance()) {
            IllustrationSettingsPage(GenerationSettingsSummary("雨夜绘本", "NovelAI V4.5", "832 × 1216",
                configured = false), IllustrationRulesSummary(warnings = listOf(IllustrationNotice("必需变量尚未绑定"))),
                listOf(IllustrationNotice("服务尚未配置")), actions)
        } }
        compose.onNodeWithText("展开高级参数").assertIsDisplayed()
        compose.onNodeWithText("必需变量尚未绑定").assertIsDisplayed()
        screenshot("settings-warning-light")
    }
}
