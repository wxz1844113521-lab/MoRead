package com.mozhi.reader.feature.workbench

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled
import com.mozhi.reader.ai.novel.*
import com.mozhi.reader.core.database.dao.WorkbenchTaskCount
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.ui.theme.*
import io.mockk.*
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = WorkbenchVisualApplication::class, qualifiers = "zh-rCN-w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkbenchVisualTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var loader: ImageLoader
    private val book = BookEntity(7, "雪夜行", "本地验收样书", null, "", BookSourceType.TXT, 1, 30,
        lastReadChapterIndex = 11, maxReachedChapterIndex = 29)

    @Before fun images() {
        val app = (RuntimeEnvironment.getApplication() as WorkbenchVisualApplication)
        loader = app.newImageLoader(app)
        SingletonImageLoader.setUnsafe(loader)
    }
    @After fun closeImages() { SingletonImageLoader.reset(); loader.shutdown() }

    private fun fixture(name: String, width: Int, height: Int): String {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "$name.png")
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = android.graphics.Paint().apply { color = Color.GREEN }
        canvas.drawRect(width * .2f, height * .1f, width * .8f, height * .9f, paint)
        paint.color = Color.RED
        canvas.drawRect(width * .2f, 0f, width * .8f, height * .1f, paint)
        paint.color = Color.BLUE
        canvas.drawRect(width * .2f, height * .9f, width * .8f, height.toFloat(), paint)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file.absolutePath
    }

    @Test fun tallTransparentPortraitShowsHeadFeetAndCheckerboardAndOpensViewer() {
        val path = fixture("portrait", 200, 800)
        compose.setContent { MoReadTheme { Column(Modifier.padding(16.dp)) {
            WorkbenchImageCard(path, "完整立绘 · 头部与脚部均可见", "200 × 800 · 透明 PNG", null, null)
        } } }
        awaitImage()
        screenshot("portrait-complete")
        compose.onNodeWithTag("workbench-image-preview").performClick()
        compose.onNodeWithText("1/1").assertIsDisplayed()
        compose.onNodeWithText("上一张").assertIsNotEnabled()
        compose.onNodeWithText("下一张").assertIsNotEnabled()
        screenshot("portrait-viewer")
    }

    @Test fun landscapeRemainsCompleteInCard() {
        val path = fixture("landscape", 900, 300)
        compose.setContent { MoReadTheme { Column(Modifier.padding(16.dp)) {
            WorkbenchImageCard(path, "横版场景 · 保持原始比例", "900 × 300", null, null)
        } } }
        awaitImage()
        screenshot("landscape-complete")
    }

    @Test fun viewerZoomPanResetAndCandidateChangeKeepNavigationUsable() {
        val paths = listOf(fixture("zoom-portrait", 200, 800), fixture("zoom-landscape", 900, 300))
        compose.setContent { MoReadTheme { WorkbenchImageViewer(paths) {} } }
        val viewport = compose.onNodeWithTag("workbench-image-viewport")
        viewport.performTouchInput {
            pinch(Offset(centerX - 25, centerY), Offset(centerX + 25, centerY),
                Offset(centerX - 110, centerY), Offset(centerX + 110, centerY))
        }
        assertNotEquals("缩放 100%", viewport.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        viewport.performTouchInput { swipe(center, center + Offset(50f, 20f)) }
        compose.onNodeWithContentDescription("复位").performClick()
        viewport.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "缩放 100%"))
        viewport.performTouchInput {
            pinch(Offset(centerX - 25, centerY), Offset(centerX + 25, centerY),
                Offset(centerX - 80, centerY), Offset(centerX + 80, centerY))
            doubleClick()
        }
        viewport.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "缩放 100%"))
        compose.onNodeWithText("下一张").performClick()
        compose.onNodeWithText("2/2").assertIsDisplayed()
        viewport.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "缩放 100%"))
        compose.onNodeWithText("下一张").assertIsNotEnabled()
        screenshot("candidate-comparison")
    }

    @Test fun completedBatchesStayCollapsedAndUnknownRetryRequiresConfirmation() {
        val unknown = task("unknown", "UNKNOWN").copy(batchId = "active-batch")
        val counts = (1..40).map { WorkbenchTaskCount("old-$it", "DONE", 4) } +
            WorkbenchTaskCount("active-batch", "UNKNOWN", 1)
        val vm = model(3, WorkbenchBookState(tasks = listOf(unknown)), counts)
        show(vm)
        val list = compose.onNode(hasScrollToIndexAction())
        compose.onNodeWithText("完成 160").assertIsDisplayed()
        compose.onNodeWithText("清理终态历史").assertDoesNotExist()
        compose.onNodeWithTag("workbench-status-failed").performClick()
        list.performScrollToNode(hasText("按原请求重试"))
        compose.onNodeWithText("按原请求重试").performClick()
        verify(exactly = 0) { vm.retry(any()) }
        screenshot("unknown-confirmation")
        compose.onNode(hasText("重试") and hasAnyAncestor(isDialog())).performClick()
        verify(exactly = 1) { vm.retry("unknown") }
        list.performScrollToNode(hasTestTag("workbench-status-done"))
        compose.onNodeWithTag("workbench-status-done").performClick()
        verify(exactly = 1) { vm.loadHistory() }
        screenshot("task-sections")
    }

    @Test fun newCharacterCanEditAppearanceAndLockedCharacterCanGenerate() {
        val person = NovelWorkbenchCharacterEntity(7, "shen", "沈砚", updatedAt = 1)
        val state = MutableStateFlow(WorkbenchBookState(characters = listOf(person), chapters = (0..29).map {
            ChapterEntity(bookId = 7, chapterIndex = it, title = "第${it + 1}章", href = "", charCount = 100) }))
        val vm = model(1, state.value)
        every { vm.state } returns state
        show(vm)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("补充外貌"))
        compose.onNodeWithText("补充外貌").assertIsEnabled().performClick()
        compose.onNodeWithText("编辑资料与外貌").assertIsDisplayed()
        screenshot("character-appearance")
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { state.value = state.value.copy(characters = listOf(person.copy(
            appearance = "黑发、灰衣，身形修长", confirmed = true, appearanceLocked = true))) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("生成立绘"))
        compose.onNodeWithText("生成立绘").assertIsEnabled().performClick()
        verify { vm.art(0, 0, "shen") }
        screenshot("character-locked-can-generate")
    }

    @Test fun generationPanelSubmitsWithoutRiskCheckboxAndCancelDoesNotSubmitAgain() {
        val vm = model(0)
        val plan = MutableStateFlow(listOf(GenerationPlanItem(task("draft", "PENDING"),
            GenerationDraft("draft", "full body portrait, grey robe", "cropped feet", "fake", size = "832x1216", seed = 123))))
        every { vm.generationPlan } returns plan
        every { vm.presets } returns MutableStateFlow(listOf(ImageApiPreset("fake", "本地假服务", ImageApiProvider.SD_WEBUI,
            ImageProviderProfile(model = "chosen-checkpoint"))))
        every { vm.updateDraft(any(), any()) } answers {
            plan.value = listOf(plan.value.single().copy(draft = secondArg()))
        }
        every { vm.submitGeneration(any()) } answers { firstArg<() -> Unit>().invoke() }
        var submitted = false
        compose.setContent { MoReadTheme { WorkbenchGenerationPanel(vm) { submitted = true } } }
        compose.onNodeWithText("我已了解实际费用未知或可能扣费，同意提交本次请求").assertDoesNotExist()
        compose.onNodeWithTag("generation-prompts").performClick()
        compose.onNode(hasText("本次正向提示词") and hasSetTextAction()).performTextReplacement("edited full body portrait")
        assertEquals("edited full body portrait", plan.value.single().draft.positive)
        verify(exactly = 0) { vm.submitGeneration(any()) }
        screenshot("generation-panel")
        compose.onNodeWithText("开始生成").performClick()
        verify(exactly = 1) { vm.submitGeneration(any()) }
        assertTrue(submitted)
        compose.onNodeWithText("取消").performClick()
        verify(exactly = 1) { vm.closeGeneration() }
        verify(exactly = 1) { vm.submitGeneration(any()) }
    }

    @Test fun unconfirmedCharacterCanEditAppearanceAndConfirmGenerationFromLibrary() {
        val person = NovelWorkbenchCharacterEntity(7, "shen", "沈砚", appearance = "grey robe", updatedAt = 1)
        val vm = model(1, WorkbenchBookState(characters = listOf(person)))
        compose.setContent { MoReadTheme { WorkbenchCharacterLibraryScreen("shen", vm, {}, {}) } }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("生成新立绘"))
        compose.onNodeWithText("生成新立绘").performClick()
        compose.onNode(hasText("外貌设定") and hasSetTextAction()).performTextReplacement("white coat, full body")
        compose.onNodeWithText("确认并生成").performClick()
        verify(exactly = 1) { vm.saveCharacter(match { it.characterKey == "shen" && it.appearance == "white coat, full body" }, true) }
        verify(exactly = 0) { vm.art(any(), any(), any()) }
    }

    @Test fun chaptersPageListsAllChaptersAndCardOpensManagerWithoutStartingAnalysis() {
        val vm = model(0)
        every { vm.chapterRange } returns MutableStateFlow(11 to 12)
        var preview: Pair<Long, Int>? = null
        var opened: Int? = null
        compose.setContent { MoReadTheme { WorkbenchChaptersScreen(vm, {}, {}, { book, chapter -> preview = book to chapter }, { opened = it }) } }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("第18章"))
        compose.onNodeWithText("第18章").performClick()
        assertEquals(17, opened)
        verify(exactly = 0) { vm.organizeChapter(any(), any()) }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNode(hasText("视觉小说预览") and hasClickAction()).performClick()
        assertEquals(7L to 11, preview)
        screenshot("workbench-chapters")
    }

    @Test fun chapterArtExpandsAtItsUseAndReadonlyPreviewUsesThatChapter() {
        val path = fixture("chapter-cg", 900, 300)
        val image = IllustrationEntity(id = 9, bookId = 7, chapterIndex = 11, charOffset = 80,
            sourceText = "城门落雪", prompt = "雪夜城门 · 已采用画面", imagePath = path,
            pixelWidth = 900, pixelHeight = 300, createdAt = 1)
        val use = IllustrationUseEntity(7, "CG:11", 9, 11, 80, "", "CG", "", updatedAt = 1)
        val vm = model(2, WorkbenchBookState(images = listOf(image), uses = listOf(use)))
        var previewChapter: Int? = null
        compose.setContent { MoReadTheme { WorkbenchArtScreen(vm, {}, {}, {},
            { _, chapter -> previewChapter = chapter }) } }
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("第12章"))
        compose.onNodeWithText("第12章").performClick()
        list.performScrollToNode(hasTestTag("workbench-image-preview"))
        compose.onNodeWithText(image.prompt).assertDoesNotExist()
        compose.onNodeWithTag("workbench-image-preview").assertExists()
        screenshot("chapter-art")
        list.performScrollToNode(hasText("第12章"))
        compose.onNode(hasContentDescription("预览 第12章")).performClick()
        assertEquals(11, previewChapter)
    }

    @Test fun overviewOpensDedicatedPagesAndDoesNotShowCharacterPrompts() {
        val vm = model(0)
        val opened = mutableListOf<String>()
        compose.setContent { MoReadTheme {
            NovelWorkbenchScreen(PaddingValues(0.dp),
                onOpenChapters = { opened += "chapters" }, onOpenCharacters = { opened += "characters" },
                onOpenArt = { opened += "art" }, onOpenTasks = { opened += "tasks" },
                onPreview = { _, _ -> }, viewModel = vm)
        } }
        val list = compose.onNode(hasScrollToIndexAction())
        listOf("chapters", "characters", "art", "tasks").forEach { page ->
            list.performScrollToNode(hasTestTag("workbench-hub-$page"))
            compose.onNodeWithTag("workbench-hub-$page").performClick()
        }
        assertEquals(listOf("chapters", "characters", "art", "tasks"), opened)
        screenshot("workbench-overview")
    }

    @Test fun characterCardsShowCurrentPortraitAndOpenItsLibraryWithoutRawPrompts() {
        val path = fixture("character-card", 200, 800)
        val image = IllustrationEntity(9, 7, prompt = "internal portrait prompt", imagePath = path, createdAt = 1)
        val person = NovelWorkbenchCharacterEntity(7, "shen", "沈砚", appearance = "raw English appearance", confirmed = true, updatedAt = 1)
        val state = WorkbenchBookState(characters = listOf(person), images = listOf(image),
            uses = listOf(IllustrationUseEntity(7, "SPRITE:shen", 9, null, 0, "", "SPRITE", "shen", updatedAt = 1)))
        val vm = model(1, state)
        var opened: String? = null
        compose.setContent { MoReadTheme { WorkbenchCharactersScreen(vm, {}, {}, { opened = it }) } }
        compose.onNodeWithText("raw English appearance").assertDoesNotExist()
        compose.onNodeWithText("internal portrait prompt").assertDoesNotExist()
        compose.onNodeWithText("立绘库 (1)").assertIsDisplayed()
        compose.onNodeWithContentDescription("沈砚").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("打开立绘库"))
        compose.onNodeWithText("打开立绘库").performClick()
        assertEquals("shen", opened)
        screenshot("character-portrait-cards")
    }

    @Test fun portraitLibraryComparesMultipleSavedImagesAndSwitchesOnlyChosenPortrait() {
        val images = listOf(9L, 10L).map { id -> IllustrationEntity(id, 7, prompt = "portrait-$id",
            imagePath = fixture("library-$id", 200, 800), createdAt = id) }
        val person = NovelWorkbenchCharacterEntity(7, "shen", "沈砚", appearance = "robe", confirmed = true, updatedAt = 1)
        val uses = images.map { image -> IllustrationUseEntity(7, "SPRITE:shen", image.id, null, 0, "", "SPRITE", "shen", image.id == 9L, 1) }
        val vm = model(1, WorkbenchBookState(characters = listOf(person), images = images, uses = uses))
        compose.setContent { MoReadTheme { WorkbenchCharacterLibraryScreen("shen", vm, {}, {}) } }
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasTestTag("workbench-portrait-10"))
        compose.onNodeWithTag("workbench-portrait-9").assertExists()
        compose.onNodeWithTag("workbench-portrait-10").performClick()
        compose.onNodeWithText("2/2").assertIsDisplayed()
        screenshot("portrait-library-viewer")
        compose.onNodeWithContentDescription("关闭").performClick()
        list.performScrollToNode(hasText("设为当前使用"))
        compose.onNodeWithText("设为当前使用").performClick()
        verify(exactly = 1) { vm.switchCharacterPortrait("shen", 10L, any()) }
        verify(exactly = 0) { vm.deleteImage(any()) }
        screenshot("portrait-library")
    }

    @Test fun taskStatusGridFiltersRowsAndLoadsHistoryOnlyWhenSelected() {
        val tasks = listOf(task("running", "RUNNING"), task("failure", "FAILED"))
        val vm = model(3, WorkbenchBookState(tasks = tasks), listOf(
            WorkbenchTaskCount("a", "RUNNING", 1), WorkbenchTaskCount("a", "FAILED", 1)))
        show(vm)
        val running = compose.onNodeWithTag("workbench-status-running").fetchSemanticsNode().boundsInRoot
        val review = compose.onNodeWithTag("workbench-status-review").fetchSemanticsNode().boundsInRoot
        val failed = compose.onNodeWithTag("workbench-status-failed").fetchSemanticsNode().boundsInRoot
        assertEquals(running.top, review.top, 1f)
        assertTrue(failed.top > running.bottom)
        verify(exactly = 0) { vm.loadHistory() }
        screenshot("task-status-grid")
        compose.onNodeWithTag("workbench-status-failed").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("按原请求重试"))
        compose.onNodeWithText("用当前方案重新生成").assertExists()
        compose.onNodeWithText("按原请求重试").performClick()
        verify(exactly = 1) { vm.retry("failure") }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("workbench-status-done"))
        compose.onNodeWithTag("workbench-status-done").performClick()
        verify(exactly = 1) { vm.loadHistory() }
    }
    private fun task(id: String, status: String) = NovelWorkbenchTaskEntity(id, 7, 11, "INLINE", "scene", "雪夜城门",
        sourceRevision = "v1", status = status, createdAt = 1, updatedAt = 1)

    @Test fun chapterButtonsInvokeBothPlansAndShowFeedbackWhileBusyBlocksDuplicateClicks() {
        val vm = model(0)
        val busy = MutableStateFlow(false)
        val notice = MutableStateFlow<String?>(null)
        every { vm.busy } returns busy
        every { vm.notice } returns notice
        every { vm.plan(0, 29, true, false, any()) } answers { busy.value = true }
        every { vm.plan(0, 29, true, true, any()) } answers { notice.value = "已排队 2 章，等待采用后准备画面。" }
        compose.setContent { MoReadTheme { WorkbenchChaptersScreen(vm, {}, {}, { _, _ -> }) } }
        compose.onNodeWithTag("workbench-plan-mark").performClick()
        compose.onNodeWithTag("workbench-plan-mark").assertIsNotEnabled()
        compose.onNodeWithTag("workbench-plan-art").assertIsNotEnabled()
        verify(exactly = 1) { vm.plan(0, 29, true, false, any()) }
        compose.runOnIdle { busy.value = false }
        compose.onNodeWithTag("workbench-plan-art").performClick()
        verify(exactly = 1) { vm.plan(0, 29, true, true, any()) }
        compose.onNodeWithText("已排队 2 章，等待采用后准备画面。").assertIsDisplayed()
        screenshot("chapter-buttons-feedback")
    }

    private fun model(tab: Int, state: WorkbenchBookState = WorkbenchBookState(), counts: List<WorkbenchTaskCount> = emptyList()): NovelWorkbenchViewModel {
        val vm = mockk<NovelWorkbenchViewModel>(relaxed = true)
        every { vm.books } returns MutableStateFlow(listOf(book))
        every { vm.allTasks } returns MutableStateFlow(state.tasks)
        every { vm.selectedBook } returns MutableStateFlow(7L)
        every { vm.tab } returns MutableStateFlow(tab)
        every { vm.state } returns MutableStateFlow(state.copy(chapters = (0..29).map { ChapterEntity(id = it + 1L, bookId = 7, chapterIndex = it,
            title = "第${it + 1}章", href = "", charCount = 100) }))
        every { vm.chapterRange } returns MutableStateFlow(0 to 29)
        every { vm.readBounded } returns MutableStateFlow(true)
        every { vm.paused } returns MutableStateFlow(false)
        every { vm.busy } returns MutableStateFlow(false)
        every { vm.error } returns MutableStateFlow(null)
        every { vm.notice } returns MutableStateFlow(null)
        every { vm.dispatch } returns MutableStateFlow(ImageGenerationDispatchSettings())
        every { vm.history } returns MutableStateFlow(emptyList())
        every { vm.taskCounts } returns MutableStateFlow(counts)
        every { vm.voiceOptions } returns MutableStateFlow(emptyList())
        every { vm.voiceSuggestions } returns MutableStateFlow(emptyMap())
        every { vm.previewPath } returns MutableStateFlow(null)
        every { vm.generationPlan } returns MutableStateFlow(emptyList())
        every { vm.presets } returns MutableStateFlow(emptyList())
        every { vm.imageConfig } returns MutableStateFlow(ImageApiSettings())
        every { vm.promptSuggestion } returns MutableStateFlow(null)
        coEvery { vm.generationChannel(any()) } returns null
        return vm
    }

    private fun show(vm: NovelWorkbenchViewModel) {
        compose.setContent { MoReadTheme {
            when (vm.tab.value) {
                1 -> WorkbenchCharactersScreen(vm, {}, {}, {})
                2 -> WorkbenchArtScreen(vm, {}, {}, {}, { _, _ -> })
                3 -> WorkbenchTasksScreen(vm, {})
                else -> NovelWorkbenchScreen(PaddingValues(0.dp), onPreview = { _, _ -> }, viewModel = vm)
            }
        } }
    }


    @Test fun chapterManagerConfirmsSingleChapterAndCancelDoesNotQueue() {
        val vm = model(0)
        compose.setContent { MoReadTheme { WorkbenchChapterDetailScreen(17, vm, {}, {}, {}, { _, _ -> }) } }
        compose.onNodeWithText("整理本章").performClick()
        verify(exactly = 0) { vm.organizeChapter(any(), any()) }
        compose.onNodeWithText("取消").performClick()
        verify(exactly = 0) { vm.organizeChapter(any(), any()) }
        compose.onNodeWithText("整理本章").performClick()
        screenshot("chapter-confirmation")
        compose.onNode(hasText("整理本章") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        verify(exactly = 1) { vm.organizeChapter(17, false) }
    }

    @Test fun imageNameIsShortAndRenameDoesNotAlterPromptUntilDetailsExpanded() {
        val path = fixture("named-image", 900, 300)
        val image = IllustrationEntity(9, 7, prompt = "very long English prompt to hide", imagePath = path, createdAt = 1)
        val vm = model(2)
        compose.setContent { MoReadTheme { Column {
            WorkbenchImageCard(path, "黄家卧室", null, null, null,
                extraContent = { SavedImageActions(image, "黄家卧室", vm) })
        } } }
        compose.onNodeWithText(image.prompt).assertDoesNotExist()
        compose.onNodeWithText("修改名称").performClick()
        compose.onNode(hasText("图片名称") and hasSetTextAction()).performTextReplacement("清晨的卧室")
        compose.onNodeWithText("保存").performClick()
        verify { vm.renameImage(image, "清晨的卧室", any()) }
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("生成详情").performClick()
        compose.onNodeWithText(image.prompt).assertExists()
        screenshot("image-name-details")
    }

    @Test fun chapterEditorKeepsBothSceneFieldEdits() {
        val original = com.mozhi.reader.core.novel.NovelMarkResult(emptyMap(),
            listOf(com.mozhi.reader.core.novel.NovelPlaceMark(1, "旧场景", "白天")), emptyList(), null)
        var saved: com.mozhi.reader.core.novel.NovelMarkResult? = null
        compose.setContent { MoReadTheme { ChapterResultEditor(original, false, onDismiss = {}) { saved = it } } }
        compose.onNode(hasText("场景名称") and hasSetTextAction()).performTextReplacement("新场景")
        compose.onNode(hasText("时间") and hasSetTextAction()).performTextReplacement("夜晚")
        compose.onNodeWithText("保存").performClick()
        assertEquals("新场景", saved!!.places.single().place)
        assertEquals("夜晚", saved!!.places.single().time)
        assertEquals(1, saved!!.places.single().paragraphNo)
        screenshot("chapter-result-editor")
    }

    @Test fun chapterEditorDisplaysOriginalParagraphBesideSpeaker() {
        val original = com.mozhi.reader.core.novel.NovelMarkResult(mapOf(1 to listOf(com.mozhi.reader.core.novel.NovelQuoteMark("Hero", ""))), emptyList(), emptyList(), null)
        compose.setContent { MoReadTheme { ChapterResultEditor(original, false,
            listOf(com.mozhi.reader.core.novel.NovelChapterParagraph(1, 0, 16, "Source dialogue to edit")), onDismiss = {}) {} } }
        compose.onNodeWithText("Source dialogue to edit").assertIsDisplayed()
    }

    private fun bitmap(): Bitmap {
        lateinit var result: Bitmap
        compose.runOnIdle {
            val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
            result = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(result))
        }
        return result
    }

    private fun awaitImage() = compose.waitUntil(10_000) {
        val bitmap = bitmap()
        val colors = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(colors, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        bitmap.recycle()
        colors.count { it == Color.RED } > 50 && colors.count { it == Color.BLUE } > 50 &&
            colors.count { it == Color.rgb(203, 203, 203) } > 50 && colors.count { it == Color.rgb(237, 237, 237) } > 50
    }

    private fun screenshot(name: String) {
        val file = File("build/outputs/workbench-visual/$name.png").apply { parentFile?.mkdirs() }
        val bitmap = bitmap()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}

class WorkbenchVisualApplication : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: Context): ImageLoader = ImageLoader.Builder(context).imageDecoderEnabled(false).build()
}
