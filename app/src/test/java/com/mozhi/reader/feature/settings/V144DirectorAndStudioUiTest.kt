package com.mozhi.reader.feature.settings

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.imports.StPresetImportKind
import com.mozhi.reader.ai.imports.StPresetImportResult
import com.mozhi.reader.ai.imports.StPresetImportRouter
import com.mozhi.reader.ai.imports.StPresetImportSuggestion
import com.mozhi.reader.ai.imports.StPresetSourceShape
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.director.StDirectorPresetFile
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.HostScheme
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.lorebook.LoreRepository
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import com.mozhi.reader.ai.illustrationv2.SessionFixture
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.feature.illustrationv2.center.IllustrationStoryboardFeed
import com.mozhi.reader.feature.illustrationv2.center.PresetImportConfirmDialog
import com.mozhi.reader.feature.illustrationv2.center.StoryboardPrimaryAction
import com.mozhi.reader.feature.illustrationv2.center.StoryboardPrimaryActionKind
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import com.mozhi.reader.feature.illustrationv2.host.pickChapterWithGlobalLimit
import com.mozhi.reader.ui.theme.MoReadTheme
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w390dp-h1200dp-mdpi")
class V144DirectorAndStudioUiTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private val multiImageJson = """
        {
          "多图模板甲": {
            "entries": [
              {"id": "sys", "name": "系统", "role": "system", "enabled": true, "content": "输出 <images><image anchor=\"a1\"></image></images>"},
              {"id": "usr", "name": "正文", "role": "user", "enabled": true, "content": "正文：{{正文}}"},
              {"id": "off", "name": "关闭", "role": "system", "enabled": false, "content": "禁用项"}
            ]
          }
        }
    """.trimIndent()

    private val entriesMapJson = """
        {
          "name": "对象映射模板",
          "entries": {
            "a": {"id": "a", "role": "system", "enabled": true, "content": "输出 <images></images>"},
            "b": {"id": "b", "role": "user", "enabled": true, "content": "根据 {{正文}} 规划"}
          }
        }
    """.trimIndent()

    private val lightweightPromptsJson = """
        {
          "name": "轻量提示词预设",
          "prompts": [
            {"identifier": "p1", "name": "主指令", "role": "system", "enabled": true, "content": "只输出英文标签"},
            {"identifier": "p2", "name": "补充", "role": "user", "enabled": false, "content": "忽略我"}
          ],
          "prompt_order": [{"character_id": 1, "order": [{"identifier": "p1", "enabled": true}]}],
          "temperature": 0.7
        }
    """.trimIndent()

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test fun importRouterSuggestsPreviewAndOverridesKindBothWays() {
        val multiPreview = StPresetImportRouter.suggestImportPreview(multiImageJson)
        assertEquals("多图模板甲", multiPreview.suggestedName)
        assertEquals(StPresetImportKind.MULTI_IMAGE_TEMPLATE, multiPreview.suggestedKind)
        assertEquals(3, multiPreview.totalCount)
        assertEquals(2, multiPreview.enabledCount)
        assertEquals(StPresetSourceShape.ENTRIES, multiPreview.sourceShape)

        val forcedLight = StPresetImportRouter.parseAs(
            multiImageJson,
            StPresetImportKind.LIGHTWEIGHT_DIRECTOR
        )
        assertTrue(forcedLight is StPresetImportResult.LightweightDirector)
        val lightPreset = (forcedLight as StPresetImportResult.LightweightDirector).preview.preset
        assertEquals("多图模板甲", lightPreset.name)
        assertTrue(lightPreset.systemPrompt.contains("<images>"))
        assertFalse(lightPreset.systemPrompt.contains("禁用项"))

        val mapForcedLight = StPresetImportRouter.parseAs(
            entriesMapJson,
            StPresetImportKind.LIGHTWEIGHT_DIRECTOR
        )
        assertTrue(mapForcedLight is StPresetImportResult.LightweightDirector)
        val mapPreset = (mapForcedLight as StPresetImportResult.LightweightDirector).preview.preset
        assertEquals("对象映射模板", mapPreset.name)
        assertTrue(mapPreset.systemPrompt.contains("[不支持的 SillyTavern 宏]"))

        val lightPreview = StPresetImportRouter.suggestImportPreview(lightweightPromptsJson)
        assertEquals("轻量提示词预设", lightPreview.suggestedName)
        assertEquals(StPresetImportKind.LIGHTWEIGHT_DIRECTOR, lightPreview.suggestedKind)
        assertEquals(2, lightPreview.totalCount)
        assertEquals(1, lightPreview.enabledCount)
        assertEquals(StPresetSourceShape.PROMPTS, lightPreview.sourceShape)

        val forcedMulti = StPresetImportRouter.parseAs(
            lightweightPromptsJson,
            StPresetImportKind.MULTI_IMAGE_TEMPLATE
        )
        assertTrue(forcedMulti is StPresetImportResult.MultiImageTemplate)
        val doc = (forcedMulti as StPresetImportResult.MultiImageTemplate).document
        assertEquals("轻量提示词预设", doc.name)
        assertEquals(2, doc.entries.size)
        assertEquals(1, doc.enabledEntries.size)
        assertEquals("只输出英文标签", doc.entries.first().content)
    }

    @Test fun importConfirmDialogShowsRecommendationAndReturnsUserOverride() {
        var confirmed: StPresetImportKind? = null
        val suggestion = StPresetImportSuggestion(
            suggestedName = "测试预设",
            suggestedKind = StPresetImportKind.LIGHTWEIGHT_DIRECTOR,
            totalCount = 4,
            enabledCount = 3,
            sourceShape = StPresetSourceShape.ENTRIES
        )
        compose.setContent {
            MoReadTheme {
                Surface {
                    PresetImportConfirmDialog(
                        suggestion = suggestion,
                        onDismiss = {},
                        onConfirm = { confirmed = it }
                    )
                }
            }
        }
        compose.onNodeWithTag("import-kind-option-single-recommended", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(
            compose.onAllNodesWithTag("import-kind-option-st-recommended", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        compose.onNodeWithTag("import-kind-option-st").performClick()
        compose.onNodeWithTag("import-kind-confirm").performClick()
        compose.runOnIdle { assertEquals(StPresetImportKind.MULTI_IMAGE_TEMPLATE, confirmed) }
    }

    @Test fun directorPageSwitchesBetweenSingleAndFlatStList() {
        var selectedSt: String? = "unset"
        val directorFile = DirectorPresetFile(
            presets = listOf(DirectorPreset("d1", "单图润色", DirectorModelType.TAG, "direct")),
            activePresetId = "d1",
            followModelType = false
        )
        val stDoc = StPresetDocument(
            id = "st1",
            name = "仙侠整章多图",
            entries = listOf(
                StPresetEntry("e1", "规则", "system", true, "a", 0),
                StPresetEntry("e2", "停用", "system", false, "b", 1)
            )
        )
        val stFile = StDirectorPresetFile(presets = listOf(stDoc), activePresetId = "st1")

        compose.setContent {
            MoReadTheme {
                Surface {
                    GlobalDirectorPresetPageContent(
                        directorFile = directorFile,
                        stFile = stFile,
                        busy = false,
                        notice = null,
                        noticeIsError = false,
                        onFollowModel = {},
                        onSelectDirector = {},
                        onSaveDirector = {},
                        onImportDirector = {},
                        onDuplicateDirector = {},
                        onDeleteDirector = {},
                        onSelectSt = { selectedSt = it },
                        onSaveSt = {},
                        onImportSt = {},
                        onDeleteSt = {},
                        onRenameSt = { _, _ -> }
                    )
                }
            }
        }

        compose.onNodeWithTag("director-segmented-switcher").assertIsDisplayed()
        compose.onNodeWithTag("global-director-single-section").assertIsDisplayed()
        compose.onNodeWithTag("director-tab-st").performClick()
        compose.onNodeWithTag("global-director-st-section").assertIsDisplayed()
        compose.onNodeWithTag("global-st-row-st1").assertIsDisplayed()
        compose.onNodeWithText("1/2 条启用", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("global-st-disable-row").performClick()
        compose.runOnIdle { assertNull(selectedSt) }
    }

    @Test fun globalStyleRowHidesPromptPreviewAndResolutionSubtitle() {
        val styles = StylePresetState(
            presets = listOf(
                StylePreset(
                    id = "s1",
                    name = "雨夜水墨",
                    artistTags = "ink wash, masterpiece, detailed lighting",
                    boundSize = "832x1216",
                    builtIn = true
                )
            ),
            globalStyleId = "s1"
        )
        compose.setContent {
            MoReadTheme {
                Surface {
                    GlobalStylePresetPageContent(
                        styles = styles,
                        busy = false,
                        notice = null,
                        noticeIsError = false,
                        onSelectGlobal = {},
                        onSavePreset = {},
                        onDuplicatePreset = {},
                        onDeletePreset = {},
                        onRestoreDefaults = {}
                    )
                }
            }
        }
        compose.onNodeWithTag("global-style-row-s1").assertIsDisplayed()
        compose.onNodeWithText("雨夜水墨").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithTag("global-style-prompt-s1", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithTag("global-style-more-s1").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("832×1216").assertDoesNotExist()
        compose.onNodeWithText("ink wash, masterpiece, detailed lighting").assertDoesNotExist()
    }

    @Test fun storyboardFeedShowsPlanningAndLoadingStatesClearly() {
        compose.setContent {
            MoReadTheme {
                Surface {
                    IllustrationStoryboardFeed(
                        recipe = IllustrationRecipeBarState(),
                        characters = emptyList(),
                        shots = emptyList(),
                        running = false,
                        planning = true,
                        primaryAction = StoryboardPrimaryAction(StoryboardPrimaryActionKind.PLAN_CHAPTER)
                    )
                }
            }
        }
        compose.onNodeWithTag("studio-bottom-primary-cta").assertIsNotEnabled()
        compose.onNodeWithTag("studio-tool-chapter").assertIsNotEnabled()
        compose.onNodeWithTag("studio-bottom-primary-spinner", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("studio-empty-planning-title").assertIsDisplayed()
    }

    @Test fun storyboardFeedShowsChapterLoadingStateAndDisablesPlan() {
        compose.setContent {
            MoReadTheme {
                Surface {
                    IllustrationStoryboardFeed(
                        recipe = IllustrationRecipeBarState(),
                        characters = emptyList(),
                        shots = emptyList(),
                        running = false,
                        chapterLoading = true,
                        primaryAction = StoryboardPrimaryAction(StoryboardPrimaryActionKind.PLAN_CHAPTER)
                    )
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.v144_studio_cta_loading_chapter)).assertIsDisplayed()
        compose.onNodeWithTag("studio-bottom-primary-cta").assertIsNotEnabled()
    }

    @Test fun pickChapterWithGlobalLimitCancelsInFlightReloadInsteadOfDroppingTap() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val fixture = SessionFixture(temporary.root)
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val chapter = HostChapterContext(
            chapterTitle = "雨夜",
            body = "雨停了。她回头。",
            readableEnd = 40,
            characters = emptyList(),
            outfits = emptyList(),
            schemes = listOf(HostScheme("scheme", "方案", "nai-diffusion-4-5-full", "832x1216", 23, "k_euler", 5f)),
            lore = emptyList(),
            loreWarnings = emptyList(),
            directorName = "Tag",
            notices = emptyList()
        )
        every { runtime.lore } returns LoreRepository(temporary.newFolder("lore"))
        every { runtime.directorPresets } returns DirectorPresetStore(temporary.newFolder("director"))
        every { runtime.sessions } returns fixture.repository
        every { runtime.service } returns fixture.service
        every { runtime.executionSettings } returns IllustrationExecutionSettingsStore.inMemory()
        every { runtime.hostSelections(any()) } returns emptyList()
        every { runtime.networkAllowsAutoAnalysis() } returns false
        every { runtime.characterAnalysis } returns mockk(relaxed = true)
        every { runtime.activeStDirectorPreset() } returns null
        coEvery { runtime.startBuiltinMultiShotChapter(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns null
        coEvery { runtime.checkCharacterAnalysis(any(), any()) } returns mockk(relaxed = true)
        coEvery { runtime.activeNovelAiSchemeId(any()) } returns "scheme"
        coEvery { runtime.context(7L, 2) } returns chapter
        coEvery { runtime.currentInput(any()) } returns fixture.live
        coEvery { runtime.snapshot(any(), any(), any(), any(), any(), any()) } returns fixture.live
        coEvery { runtime.pickChapter(7L, 2, any(), any(), any(), any()) } returns fixture.live.passages
        coEvery { runtime.create(any(), any(), any(), any()) } coAnswers {
            fixture.repository.create(firstArg(), secondArg(), arg(3))
        }

        val vm = NovelAiIllustrationViewModel(runtime, SavedStateHandle(), context).apply {
            planningGate = com.mozhi.reader.ai.client.BackgroundLlmGate.forTest(
                nowMillis = { 0L },
                sleeper = {},
                baseCooldownMillis = 0L
            )
        }
        try {
            vm.open(7L, 2)
            withTimeout(5_000) { vm.state.first { !it.busy && it.chapter != null } }

            // Block a background reload() to simulate liveSyncKey holding busy = true.
            val reloadGate = CompletableDeferred<HostChapterContext>()
            coEvery { runtime.context(7L, 2) } coAnswers { reloadGate.await() }
            vm.reload()
            assertTrue(vm.state.value.busy)
            assertTrue(vm.isReloading)

            // User taps "规划本章分镜": must cancel the stale reload and invoke pickChapter.
            coEvery { runtime.context(7L, 2) } returns chapter
            vm.pickChapterWithGlobalLimit()
            val after = withTimeout(5_000) { vm.state.first { !it.busy && !it.pickingChapter } }
            assertNull(after.error)
            coVerify(atLeast = 1) { runtime.pickChapter(7L, 2, any(), any(), any(), any()) }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test fun pickChapterWithGlobalLimitReportsClearErrorsInsteadOfSilentReturn() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        every { runtime.executionSettings } returns IllustrationExecutionSettingsStore.inMemory()
        val vm = NovelAiIllustrationViewModel(runtime, SavedStateHandle(), context)
        try {
            // Chapter not loaded yet: reports clear error instead of silent return.
            vm.pickChapterWithGlobalLimit()
            val noChapter = withTimeout(5_000) { vm.state.first { !it.pickingChapter } }
            assertEquals(context.getString(R.string.v144_studio_plan_need_chapter), noChapter.error)

            // Non-reload busy state: reports clear busy message.
            vm.bookId = 7L
            vm.chapterIndex = 2
            vm.mutable.value = vm.mutable.value.copy(
                chapter = HostChapterContext("t", "body", 4, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), "", emptyList()),
                busy = true,
                error = null
            )
            vm.isReloading = false
            vm.pickChapterWithGlobalLimit()
            val busyState = withTimeout(5_000) { vm.state.first { !it.pickingChapter } }
            assertEquals(context.getString(R.string.v144_studio_plan_busy_notice), busyState.error)
            assertNotNull(busyState.error)
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
