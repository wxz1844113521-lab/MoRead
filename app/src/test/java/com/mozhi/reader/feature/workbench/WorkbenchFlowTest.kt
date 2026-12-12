package com.mozhi.reader.feature.workbench

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.ai.novel.*
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.novel.*
import com.mozhi.reader.ui.theme.MoReadTheme
import io.mockk.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkbenchFlowTest {
    @get:Rule val compose = createComposeRule()
    private fun task(id: String = "portrait", status: String = "PENDING", key: String = "hero", time: Long = 1) =
        NovelWorkbenchTaskEntity(id, 7, 0, "SPRITE", key, "Hero", sourceRevision = "r", status = status,
            createdAt = time, updatedAt = time, batchId = id)

    @Test fun portraitProgressFiltersOtherCharactersAndKeepsOlderRunningTask() {
        val tasks = listOf(task("running", "RUNNING"), task("latest", "REVIEW", time = 3),
            task("old", "DONE", time = 0), task("other", "RUNNING", key = "other", time = 4),
            task("dismissed", "DISMISSED", time = 5))
        assertEquals(listOf("running", "latest"), portraitProgressTasks(tasks, "hero").map { it.id })
        assertTrue(portraitProgressTasks(tasks, "missing").isEmpty())
    }

    @Test fun progressDetailsUpdateFromExistingTasksAndDoNotStartGeneration() {
        val vm = mockk<NovelWorkbenchViewModel>(relaxed = true)
        val tasks = mutableStateOf(listOf(task()))
        compose.setContent { MoReadTheme { PortraitGenerationProgress(tasks.value, "hero", vm) } }
        compose.onNodeWithTag("image-task-summary").assertIsDisplayed().performClick()
        compose.onNodeWithTag("image-task-details").assertIsDisplayed()
        compose.runOnIdle { tasks.value = listOf(task(status = "FAILED").copy(error = "Local test error")) }
        compose.onNodeWithText("Local test error", substring = true).assertExists()
        verify(exactly = 0) { vm.retry(any()) }
        verify(exactly = 0) { vm.art(any(), any(), any()) }
    }

    @Test fun previewShowsAllCategoriesAndClosingDoesNotAdopt() {
        val result = NovelMarkResult(mapOf(1 to listOf(NovelQuoteMark("Hero", "calm"))),
            listOf(NovelPlaceMark(1, "Courtyard", "Morning")),
            listOf(NovelCastMark("Hero", "", "boy", "white coat", "silver belt", "New description", "", "")),
            NovelCgMark(1, "Sunlight by the door"))
        var adopted = 0; var closed = 0; var edited = 0
        compose.setContent { MoReadTheme {
            ChapterCandidatePreview(task().copy(kind = "MARK"), result, emptyList(), null,
                listOf(NovelChapterParagraph(1, 0, 12, "Open the door.")), { false }, false,
                { closed++ }, { edited++ }, { adopted++ }, {})
        } }
        compose.onNodeWithText("Open the door.").assertIsDisplayed()
        screenshot("chapter-preview-dialogue")
        compose.onNodeWithTag("chapter-preview-tab-1").performClick()
        compose.onNodeWithText("New description").assertIsDisplayed()
        compose.onNodeWithTag("chapter-preview-tab-2").performClick()
        compose.onNodeWithText("Courtyard · Morning").assertIsDisplayed()
        compose.onNodeWithText("Sunlight by the door").assertExists()
        compose.onNodeWithTag("chapter-preview-tab-3").performClick()
        compose.onNodeWithText("修改整理结果").performClick()
        assertEquals(1, edited)
        compose.onNodeWithText("暂不采用").performClick()
        assertEquals(1, closed); assertEquals(0, adopted)
    }

    @Test fun previewKeepsLockedAppearanceAndDoesNotImplicitlyAcceptChanges() {
        val person = NovelWorkbenchCharacterEntity(7, "hero", "Hero", description = "old", appearance = "coat",
            appearanceLocked = true, updatedAt = 1)
        val result = NovelMarkResult(emptyMap(), emptyList(), listOf(NovelCastMark("Hero", "", "boy", "new coat", "", "new", "", "")), null)
        var adopted: List<ChapterCharacterChange>? = null
        compose.setContent { MoReadTheme {
            ChapterCandidatePreview(task().copy(kind = "MARK"), result, listOf(person), null, emptyList(), { true }, false,
                {}, {}, { adopted = it }, {})
        } }
        compose.onNodeWithTag("chapter-preview-tab-3").performClick()
        compose.onAllNodes(isToggleable()).filter(isNotEnabled()).assertCountEquals(1)
        compose.onNodeWithText("采用").performClick()
        assertFalse(adopted!!.single().acceptDescription)
        assertFalse(adopted!!.single().acceptAppearance)
    }

    @Test fun generationStartsCompactAndDisclosureKeepsDraft() {
        val vm = mockk<NovelWorkbenchViewModel>(relaxed = true)
        val plan = MutableStateFlow(listOf(GenerationPlanItem(task(), GenerationDraft("portrait", "original prompt", "negative prompt", size = "1024x1024"))))
        every { vm.generationPlan } returns plan
        every { vm.presets } returns MutableStateFlow(emptyList())
        every { vm.creativeTemplates } returns MutableStateFlow(emptyList())
        every { vm.categoryModels } returns MutableStateFlow(ImageCategoryModels())
        every { vm.imageConfig } returns MutableStateFlow(ImageApiSettings())
        every { vm.busy } returns MutableStateFlow(false)
        every { vm.error } returns MutableStateFlow(null)
        every { vm.promptSuggestion } returns MutableStateFlow(null)
        coEvery { vm.generationChannel(any()) } returns null
        every { vm.updateDraft(any(), any()) } answers { plan.value = listOf(plan.value.single().copy(draft = secondArg())) }
        compose.setContent { MoReadTheme { WorkbenchGenerationPanel(vm) } }
        compose.onNodeWithText("original prompt").assertDoesNotExist()
        compose.onNodeWithText("跳过此项").assertDoesNotExist()
        compose.onNodeWithText("标记为 NSFW").assertDoesNotExist()
        compose.onNodeWithText("开始生成").assertIsDisplayed()
        screenshot("compact-generation")
        compose.onNodeWithTag("generation-prompts").performClick()
        compose.onNodeWithText("original prompt").performTextReplacement("edited prompt")
        compose.onNodeWithTag("generation-prompts").performScrollTo().performClick()
        compose.onNodeWithText("edited prompt").assertDoesNotExist()
        compose.onNodeWithTag("generation-prompts").performClick()
        compose.onNodeWithText("edited prompt").assertExists()
        verify(exactly = 0) { vm.submitGeneration(any()) }
    }

    @Test
    @Config(qualifiers = "zh" + "-rCN-w320dp-h640dp")
    fun compactGenerationWorksOnNarrowScreen() {
        generationStartsCompactAndDisclosureKeepsDraft()
        screenshot("compact-generation-narrow")
    }

    @Test
    @Config(qualifiers = "en-rUS-w640dp-h360dp")
    fun previewActionsRemainReachableInEnglishShortWindow() {
        val result = NovelMarkResult(emptyMap(), emptyList(), emptyList(), null)
        compose.setContent { MoReadTheme {
            ChapterCandidatePreview(task().copy(kind = "MARK", label = "A long chapter title that remains readable while reviewing the candidate"),
                result, emptyList(), null, emptyList(), { false }, false, {}, {}, {}, {})
        } }
        compose.onNodeWithTag("chapter-preview-tab-3").performClick()
        compose.onNodeWithText("Later").assertIsDisplayed()
        compose.onNodeWithText("Adopt").assertIsDisplayed()
        screenshot("chapter-preview-english-short")
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/outputs/workbench-flow/$name.png").apply { parentFile.mkdirs() }
            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
