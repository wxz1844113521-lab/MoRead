package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.illustrationv2.FrozenPromptSource
import com.mozhi.reader.ai.illustrationv2.PromptSourceField
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.feature.illustrationv2.center.CenterStageRail
import com.mozhi.reader.feature.illustrationv2.center.CenterTabBar
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterSection
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterSetupWizard
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterShotDetail
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterState
import com.mozhi.reader.feature.reader.ReaderIllustrationQuickPanel
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.ui.theme.MoReadTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiRedesignPreviewTest {
    @get:Rule val compose = createComposeRule()

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/ui-redesign-preview/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun shot() = IllustrationShotUi(
        id = "shot-1", title = "镜头 1", anchorLabel = "原文位置 22–110",
        description = "李承轩轻握慕雪仪柔若无骨的纤手，剑光倏然亮起，两人化作一道相携的流光，划破渐沉的暮色。",
        status = ShotStatus.ADOPTED, review = ReviewStatus.STALE,
        versions = listOf(IllustrationVersionUi("v1", "候选 1", assetAvailable = false)),
        selectedVersionId = "v1",
        positive = "masterpiece, best quality, very aesthetic, absurdres, 1boy, 1girl, couple, hand in hand, flying",
        negative = "lowres, artistic error, film grain, scan artifacts, worst quality, bad quality, text, watermark",
        characterFields = listOf("李承轩" to "black hair, white robe"),
        recipeFingerprint = "d5f22f748e8a405f1234567890",
        candidates = listOf(IllustrationCandidateUi("v1", 0, "候选 1", null, false, selected = true, adopted = true)),
        promptSources = listOf(
            FrozenPromptSource("s1", PromptSourceKind.QUALITY_PREFIX, "masterpiece, best quality, very aesthetic, absurdres",
                PromptSourceField.POSITIVE, listOf("masterpiece", "best quality")),
            FrozenPromptSource("s2", PromptSourceKind.DIRECTOR_PRESET, "导演预设：Tag 词组风格",
                PromptSourceField.POSITIVE, listOf("1boy", "1girl", "couple")),
            FrozenPromptSource("s3", PromptSourceKind.LORE_CONSTANT, "电影大师 DNA · 精简视觉规则",
                PromptSourceField.CHARACTER, listOf("white robe"))
        ),
        directorPresetName = "Tag 词组风格",
        loreHits = listOf(
            com.mozhi.reader.ai.illustrationv2.FrozenLoreHit("s3", "电影大师 DNA · 精简视觉规则", true,
                contentPreview = "white robe, cinematic lighting"),
            com.mozhi.reader.ai.illustrationv2.FrozenLoreHit("s4", "雨夜触发", false, listOf("雨"),
                contentPreview = "rainy night")
        )
    )

    @Test fun navigationTabsAndStepper() {
        compose.setContent { MoReadTheme {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                CenterTabBar(IllustrationCenterSection.CREATE) {}
                CenterStageRail(2, hasSession = true, hasSplit = false) {}
                CenterStageRail(0, hasSession = false, hasSplit = false) {}
            }
        } }
        screenshot("01-tabs-stepper")
    }

    @Test fun setupWizardFitsWithoutClipping() {
        val center = IllustrationCenterState(
            ready = true, bookId = 1L, chapterIndex = 2, bookTitle = "仙子破道曲",
            chapterTitle = "第2章 魔炎暗侵，仙乳初现（修）", visionSetupDone = false,
            automationPolicy = IllustrationAutomationPolicy(density = IllustrationDensity.CUSTOM, preGenerateChapters = 1),
            directorPresets = listOf("p1" to "Tag 词组风格", "p2" to "自然语言长句风格", "p3" to "电影大师文生图导演 · 精简版"),
            activeDirectorPresetId = "p3", directorFollowModel = false, loreActiveCount = 1, lockedCharacterCount = 2
        )
        compose.setContent { MoReadTheme {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                IllustrationCenterSetupWizard(center, onConfirm = { _, _, _ -> }, onDismiss = {}, onOpenSection = {})
            }
        } }
        compose.waitForIdle()
        screenshot("02-setup-wizard")
    }

    @Test fun shotDetailPromptSources() {
        compose.setContent { MoReadTheme {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                IllustrationCenterShotDetail(
                    shot = shot(), busy = false, onBack = {}, onSelectVersion = {}, onCandidateSelected = { _, _ -> },
                    onAnalyze = {}, onRedraw = {}, onApprove = {}, onEditPrompt = {}, onGenerate = {}, onAdopt = { _, _ -> },
                    onRetryUnknown = {}, onResolvePending = {})
            }
        } }
        screenshot("03-shot-detail")
    }

    @Test fun readerQuickPanelAndSelection() {
        compose.setContent { MoReadTheme {
            ReaderIllustrationQuickPanel(
                chapterTitle = "第2章 魔炎暗侵，仙乳初现（修）", artEmbedded = true,
                onDismiss = {}, onSelectPassage = {}, onIllustrateChapter = {}, onOpenStudio = {}, onArtEmbeddedChange = {},
                policy = IllustrationAutomationPolicy(density = IllustrationDensity.CUSTOM, customImageCount = 4, preGenerateChapters = 1)
            )
        } }
        compose.waitForIdle()
        screenshot("04-quick-panel")
    }
}