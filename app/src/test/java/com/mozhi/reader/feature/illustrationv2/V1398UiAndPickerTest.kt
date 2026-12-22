package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.feature.illustrationv2.center.ModelCatalogSheet
import com.mozhi.reader.feature.illustrationv2.center.filterModelCatalog
import com.mozhi.reader.feature.illustrationv2.center.isLikelyImageModel
import com.mozhi.reader.feature.reader.QuickPanelActiveTasksStrip
import com.mozhi.reader.feature.reader.ReaderDirectorPickerSheet
import com.mozhi.reader.feature.reader.ReaderIllustrationStatusStripHost
import com.mozhi.reader.feature.reader.ReaderRecipePickerSnapshot
import com.mozhi.reader.feature.reader.ReaderSchemePickerSheet
import com.mozhi.reader.feature.reader.engine.ArtPlaceholderState
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.feature.reader.handleArtPlaceholderTap
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.feature.settings.ImageGenPromptModelSection
import com.mozhi.reader.feature.settings.ImageModelCatalogState
import com.mozhi.reader.feature.settings.PromptModelOption
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class V1398UiAndPickerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun modelCatalogClassifierAndFilterWork() {
        assertTrue(isLikelyImageModel("nai-diffusion-4-5-full"))
        assertTrue(isLikelyImageModel("gpt-image-1"))
        assertTrue(isLikelyImageModel("flux-dev"))
        assertFalse(isLikelyImageModel("claude-sonnet-4"))
        assertFalse(isLikelyImageModel("deepseek-chat"))
        val models = listOf("claude-sonnet-4", "gpt-image-1", "nai-diffusion-4-5-full")
        assertEquals(listOf("gpt-image-1", "nai-diffusion-4-5-full"), filterModelCatalog(models, "", imageOnly = true))
        assertEquals(listOf("nai-diffusion-4-5-full"), filterModelCatalog(models, "nai", imageOnly = true))
        assertEquals(listOf("claude-sonnet-4"), filterModelCatalog(models, "claude", imageOnly = false))
    }

    @Test fun modelCatalogSheetSearchesAndFiltersModels() {
        var picked = ""
        val catalog = ImageModelCatalogState(
            visible = true,
            models = listOf("deepseek-chat", "gpt-image-1", "nai-diffusion-4-5-full")
        )
        compose.setContent {
            MoReadTheme {
                ModelCatalogSheet(catalog = catalog, selectedModel = "gpt-image-1", onSelect = { picked = it }, onDismiss = {})
            }
        }
        // Defaults to "image models only" when image models are detected.
        compose.onNodeWithTag("center-model-option-gpt-image-1").assertIsDisplayed()
        compose.onNodeWithTag("center-model-selected-gpt-image-1", useUnmergedTree = true).assertExists()
        assertTrue(compose.onAllNodesWithTag("center-model-option-deepseek-chat").fetchSemanticsNodes().isEmpty())

        compose.onNodeWithTag("model-catalog-filter-all").performClick()
        compose.onNodeWithTag("center-model-option-deepseek-chat").assertIsDisplayed()

        compose.onNodeWithTag("model-catalog-search").performTextInput("nai")
        compose.onNodeWithTag("center-model-option-nai-diffusion-4-5-full").assertIsDisplayed().performClick()
        assertEquals("nai-diffusion-4-5-full", picked)
    }

    @Test fun readerSchemeSheetSwitchesInPlaceAndHasManageEntry() {
        var selectedScheme = ""
        var managed = false
        val schemes = listOf(
            ImageApiPreset("p1", "NovelAI4.5", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-4.5")),
            ImageApiPreset("p2", "GPT Image", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "gpt-image-1"))
        )
        compose.setContent {
            val palette = readerPalette(ReaderTheme.PAPER, systemDark = false)
            MoReadTheme {
                ReaderSchemePickerSheet(
                    schemes = schemes,
                    activeSchemeId = "p1",
                    palette = palette,
                    onDismiss = {},
                    onSelectScheme = { selectedScheme = it.id },
                    onManageSchemes = { managed = true }
                )
            }
        }
        compose.onNodeWithTag("reader-scheme-option-p2").performClick()
        compose.onNodeWithTag("reader-scheme-manage").performClick()
        assertEquals("p2", selectedScheme)
        assertTrue(managed)
    }

    @Test fun readerDirectorSheetSwitchesStAndSingleDirectorInPlace() {
        var selectedSt: String? = "unset"
        var selectedSingle: Pair<String?, Boolean>? = null
        val snapshot = ReaderRecipePickerSnapshot(
            stPresets = listOf(StPresetDocument(id = "st1", name = "仙侠多镜")),
            activeStPresetId = null,
            directorPresets = listOf(DirectorPreset(id = "d1", name = "Tag 风格", systemPrompt = "p")),
            activeDirectorPresetId = "d1",
            directorFollowModel = false
        )
        compose.setContent {
            val palette = readerPalette(ReaderTheme.PAPER, systemDark = false)
            MoReadTheme {
                ReaderDirectorPickerSheet(
                    snapshot = snapshot,
                    palette = palette,
                    onDismiss = {},
                    onSelectStPreset = { selectedSt = it },
                    onSelectSingleDirector = { id, follow -> selectedSingle = id to follow }
                )
            }
        }
        compose.onNodeWithTag("reader-director-st-st1").performClick()
        compose.onNodeWithTag("reader-director-single-follow").performClick()
        assertEquals("st1", selectedSt)
        assertEquals(null to true, selectedSingle)
    }

    @Test fun regularPromptModelOpensInPlacePicker() {
        var picked: Triple<Long?, Long?, String>? = null
        compose.setContent {
            MoReadTheme {
                ImageGenPromptModelSection(
                    regularModelLabel = "DeepSeek · deepseek-chat",
                    uncensoredSettings = UncensoredPromptSettings(),
                    availableModels = listOf(
                        PromptModelOption(1L, "DeepSeek", "deepseek-chat", modelId = 10L),
                        PromptModelOption(2L, "OpenAI", "gpt-4.1", modelId = 20L)
                    ),
                    directorFile = DirectorPresetFile(),
                    onSelectUncensoredModel = { _, _ -> },
                    onToggleAutoFallback = {},
                    onSelectNsfwDirectorPreset = {},
                    regularProviderId = 1L,
                    regularModelName = "deepseek-chat",
                    onSelectRegularModel = { id, pid, name -> picked = Triple(id, pid, name) }
                )
            }
        }
        compose.onNodeWithTag("settings-regular-prompt-model-row").performClick()
        compose.onNodeWithTag("settings-regular-model-option-gpt-4.1").assertIsDisplayed().performClick()
        assertEquals(Triple(20L, 2L, "gpt-4.1"), picked)
    }

    @Test fun liveProgressShowsInStatusStrip() {
        val live = ChapterIllustrationLiveProgress(
            bookId = 1L,
            chapterIndex = 2,
            stage = ChapterLiveStage.PLANNING,
            floorCurrent = 1,
            floorTotal = 2,
            nsfwRouted = false,
            stageStartedAtMs = 1_000L,
            updatedAtMs = 15_000L
        )
        val task = IllustrationAutomationTask(
            id = "t1", bookId = 1L, chapterIndex = 2, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.ANALYZING, createdAt = 1L, updatedAt = 2L
        )
        compose.setContent {
            val palette = readerPalette(ReaderTheme.PAPER, systemDark = false)
            MoReadTheme {
                ReaderIllustrationStatusStripHost(
                    tasks = listOf(task),
                    currentChapterIndex = 2,
                    visible = true,
                    palette = palette,
                    inPlaceRedrawing = false,
                    onRetryChapter = {},
                    onCancelTask = {},
                    onStopAll = {},
                    liveProgress = live,
                    nowMsOverride = 19_000L
                )
            }
        }
        compose.onNodeWithText("规划 1/2段 · 18s").assertIsDisplayed()
    }

    @Test fun liveProgressShowsInQuickPanelTaskCard() {
        val live = ChapterIllustrationLiveProgress(
            bookId = 1L,
            chapterIndex = 2,
            stage = ChapterLiveStage.PLANNING,
            floorCurrent = 1,
            floorTotal = 2,
            nsfwRouted = true,
            stageStartedAtMs = 1_000L,
            updatedAtMs = 15_000L
        )
        val task = IllustrationAutomationTask(
            id = "t1", bookId = 1L, chapterIndex = 2, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.ANALYZING, createdAt = 1L, updatedAt = 2L
        )
        compose.setContent {
            val palette = readerPalette(ReaderTheme.PAPER, systemDark = false)
            MoReadTheme {
                QuickPanelActiveTasksStrip(
                    tasks = listOf(task),
                    ink = palette.onBackground,
                    muted = palette.muted,
                    accent = palette.accent,
                    surfaceColor = palette.glassStrong,
                    hairline = palette.glassBorder,
                    onCancelTask = {},
                    chapterTitles = mapOf(2 to "第三章 初见"),
                    bookId = 1L,
                    liveProgressMap = mapOf((1L to 2) to live),
                    nowMsOverride = 15_000L
                )
            }
        }
        compose.onNodeWithText("第三章 初见").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-task-nsfw-t1").assertIsDisplayed()
        compose.onNodeWithText("正在规划分镜（第 1/2 段）· 已等待 14s").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-task-progress-t1").assertIsDisplayed()
    }

    @Test fun placeholderTapOpensQuickPanelInsteadOfStudioForInProgress() {
        var retried = -1
        var openedPanel = false
        handleArtPlaceholderTap(
            ReaderPageImage("", 2, 10, placeholderKind = ArtPlaceholderState.PLANNING.wireKey),
            bookId = 1L,
            onRetryChapter = { retried = it },
            onOpenQueue = { _, _ -> openedPanel = true }
        )
        assertEquals(-1, retried)
        assertTrue(openedPanel)
    }
}
