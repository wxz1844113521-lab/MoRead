package com.mozhi.reader.feature.illustrationv2.host

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.illustrationv2.host.*
import com.mozhi.reader.core.lorebook.LoreRepository
import com.mozhi.reader.feature.reader.ReaderIllustrationPassage
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.ColorSchemePreset
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NovelAiIllustrationHostVisualTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()
    private val viewModels = ViewModelStore()

    @After fun clearViewModels() { compose.runOnIdle { viewModels.clear() } }

    private data class Fixture(val viewModel: NovelAiIllustrationViewModel,
        val service: IllustrationSessionService, val recovery: HostAdoptionRecovery,
        val input: GenerationSessionInput, val session: GenerationSession,
        val stages: ConcurrentLinkedQueue<String>)

    private fun fixture(pending: Boolean = false): Fixture {
        val runtime = mockk<NovelAiIllustrationRuntime>()
        val service = mockk<IllustrationSessionService>(relaxed = true)
        val recovery = mockk<HostAdoptionRecovery>()
        val stages = ConcurrentLinkedQueue<String>()
        fun trace(event: String) { stages += "${System.nanoTime()} [${Thread.currentThread().name}] $event" }
        val repository = IllustrationSessionRepository(GenerationSessionStore(temporary.newFile("sessions.json").apply { delete() }))
        val input = sessionInput().copy(recipe = sessionInput().recipe.withHostSelections(emptyList()))
        val frozen = runBlocking {
            freezeDirectedPrompt(
                input,
                DirectorPlan(input.recipe, scene = "walking in rain", hits = LoreHits()),
                sessionCaps
            ) { error("测试不应调用英文整理") }
        }
        val file = temporary.newFile("formal.png")
        Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).let { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        val asset = SessionAsset(file.absolutePath, 14, recipeJson = input.recipe.encode(), createdAt = 1)
        val status = if (pending) ShotStatus.UNKNOWN else ShotStatus.APPROVED
        val version = ShotVersion("version", frozenPrompt = frozen, status = status,
            asset = if (pending) asset else null, createdAt = 1)
        val shot = PlannedShot("shot", 0, listOf("two"), "合成测试镜头", status,
            versions = listOf(version), activeVersionId = version.id,
            adoptionPendingVersionId = if (pending) version.id else null)
        val session = GenerationSession("session", input, listOf(shot), updatedAt = 1)
        runBlocking { repository.store.update { listOf(session) } }
        val chapter = HostChapterContext(
            chapterTitle = "合成测试章节",
            body = "仅供界面测试的正文",
            readableEnd = 40,
            characters = emptyList(),
            outfits = emptyList(),
            schemes = listOf(HostScheme("scheme", "测试 NovelAI 方案", "nai-diffusion-4-5-full", "832x1216", 23,
                "k_euler_ancestral", 5f)),
            lore = emptyList(),
            loreWarnings = emptyList(),
            directorName = "Tag 词组风格",
            notices = emptyList()
        )
        every { runtime.service } returns service
        every { runtime.sessions } returns repository
        every { runtime.lore } returns LoreRepository(temporary.newFolder("lore"))
        every { runtime.directorPresets } returns DirectorPresetStore(temporary.newFolder("director"))
        every { runtime.adoptionRecovery } returns recovery
        every { runtime.hostSelections(any()) } returns emptyList()
        coEvery { service.recover() } returns emptyList()
        coEvery { runtime.context(7, 2) } coAnswers { trace("context returned"); chapter }
        coEvery { runtime.currentInput(any()) } coAnswers { trace("currentInput returned"); input }
        coEvery { recovery.options("session", "shot") } coAnswers { trace("options returned"); listOf(asset) }
        coEvery { recovery.resolve("session", "shot", 14) } coAnswers {
            trace("resolve entered")
            repository.update("session") { current ->
                trace("resolve store transform")
                current.copy(shots = current.shots.map { original ->
                original.copy(status = ShotStatus.ADOPTED, adoptionPendingVersionId = null,
                    adoptedVersionId = version.id, versions = original.versions.map {
                        it.copy(status = ShotStatus.ADOPTED, asset = asset)
                    })
            }) }
            trace("resolve store update returned")
            Unit
        }
        val viewModel = NovelAiIllustrationViewModel(runtime, SavedStateHandle(), ApplicationProvider.getApplicationContext())
        viewModels.put("visual", viewModel)
        return Fixture(viewModel, service, recovery, input, session, stages)
    }

    private fun render(fixture: Fixture, incoming: ReaderIllustrationRequest? = null,
        onConsumed: (ReaderIllustrationRequest) -> Unit = {}) {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT, colorScheme = ColorSchemePreset.PAPER)) {
                NovelAiIllustrationHost(7, 2, {}, {}, {}, incoming, onConsumed, fixture.viewModel)
            }
        }
        compose.waitUntil(10_000) { fixture.viewModel.state.value.chapter != null && !fixture.viewModel.state.value.busy }
        compose.waitForIdle()
    }

    private fun openShot() {
        compose.onNodeWithText("本章分镜").performScrollTo().performClick()
        compose.onNodeWithText("查看镜头 ›").performScrollTo().performClick()
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val output = File("build/outputs/nai-integrated-visual/$name.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun waitForReconciliation(fixture: Fixture) {
        try {
            compose.waitUntil(10_000) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                compose.mainClock.advanceTimeByFrame()
                !fixture.viewModel.state.value.busy
            }
            File("build/outputs/nai-integrated-visual/pending-stages.txt").apply {
                parentFile?.mkdirs()
                writeText(fixture.stages.joinToString("\n"))
            }
        } catch (error: Throwable) {
            val state = fixture.viewModel.state.value
            val jobs = fixture.viewModel.viewModelScope.coroutineContext[Job]?.children?.toList().orEmpty()
            val threads = Thread.getAllStackTraces().entries.sortedBy { it.key.name }.joinToString("\n\n") {
                "${it.key.name} ${it.key.state}\n${it.value.joinToString("\n") { frame -> "  at $frame" }}"
            }
            val details = "state=$state\nchildren=$jobs\nstages:\n${fixture.stages.joinToString("\n")}\nthreads:\n$threads"
            val output = File("build/outputs/nai-integrated-visual/pending-timeout.txt")
            output.parentFile?.mkdirs()
            output.writeText(details)
            throw AssertionError("Host pending reconciliation failed; diagnostics=$output\n$details", error)
        }
    }

    @Test fun incomingDiscreteSelectionsRenderInActualHostWithoutNestedScrollFailure() {
        val fixture = fixture()
        var consumed = 0
        val incoming = ReaderIllustrationRequest(7, 2, listOf(
            ReaderIllustrationPassage("selected-a", 10, 13, "雨停了", "anchor-one"),
            ReaderIllustrationPassage("selected-b", 30, 33, "她回头", "anchor-two")))

        render(fixture, incoming) { consumed++ }

        compose.onNodeWithText("雨停了\n她回头").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("iv2-analyze").performScrollTo().assertIsDisplayed()
        val drafts = fixture.viewModel.state.value.drafts
        assertEquals(1, drafts.size)
        assertEquals(10 to 33, drafts.single().startOffset to drafts.single().endOffset)
        assertEquals("雨停了\n她回头", drafts.single().text)
        assertEquals(listOf(10 to 13, 30 to 33), fixture.viewModel.unmergedDrafts.map {
            it.startOffset to it.endOffset
        })
        assertEquals(1, consumed)
        screenshot("host-discrete-reader")
        coVerify(exactly = 0) { fixture.service.generateApproved(any(), any()) }
        coVerify(exactly = 0) { fixture.service.analyze(any(), any()) }
    }

    @Test fun editedConfigurationDisablesActualGenerationUntilSnapshotIsUpdated() {
        val fixture = fixture()
        render(fixture)
        openShot()
        compose.onNodeWithTag("iv2-generate").assertIsEnabled()

        compose.runOnIdle { fixture.viewModel.instruction("改成测试环境特写，需重新审核") }

        compose.onNodeWithTag("iv2-generate").assertIsNotEnabled()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("iv2-review"))
        compose.onNodeWithTag("iv2-review").assertIsNotEnabled()
        screenshot("host-dirty-review-disabled")
        coVerify(exactly = 0) { fixture.service.generateApproved(any(), any()) }
    }

    @Test fun pendingAdoptionOnlyInspectsAndExplicitlyReconcilesWithoutRegeneration() {
        val fixture = fixture(pending = true)
        render(fixture)
        openShot()
        compose.onNodeWithTag("iv2-generate").assertIsNotEnabled()
        compose.onNodeWithTag("iv2-pending-inspect").performScrollTo().performClick()
        compose.waitUntil(10_000) { fixture.viewModel.state.value.pendingOptions.isNotEmpty() &&
            !fixture.viewModel.state.value.busy }
        compose.onNodeWithTag("iv2-pending-option-14").assertIsDisplayed()
        screenshot("host-pending-formal-reconciliation")
        coVerify(exactly = 1) { fixture.recovery.options("session", "shot") }
        coVerify(exactly = 0) { fixture.recovery.resolve(any(), any(), any()) }

        compose.waitForIdle()
        compose.onNodeWithTag("iv2-pending-option-14").assertIsEnabled()
            .performClick()
        waitForReconciliation(fixture)
        compose.runOnIdle {
            assertNull(fixture.viewModel.state.value.error)
            assertEquals(emptyList<SessionAsset>(), fixture.viewModel.state.value.pendingOptions)
            assertEquals(null, fixture.viewModel.state.value.session?.shots?.single()?.adoptionPendingVersionId)
            assertEquals("version", fixture.viewModel.state.value.session?.shots?.single()?.adoptedVersionId)
        }

        coVerify(exactly = 1) { fixture.recovery.resolve("session", "shot", 14) }
        coVerify(exactly = 0) { fixture.service.generateApproved(any(), any()) }
        coVerify(exactly = 0) { fixture.service.adopt(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.service.retryUnknownAsNewVersion(any(), any(), any()) }
    }
}
