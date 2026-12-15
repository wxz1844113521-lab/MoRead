package com.mozhi.reader.feature.illustrationv2.host

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ai.illustrationv2.SessionFixture
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.HostScheme
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.worldbook.WorldbookLibrary
import com.mozhi.reader.core.worldbook.WorldbookRepository
import com.mozhi.reader.feature.reader.ReaderIllustrationPassage
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChapterIllustrationViewModelTest {
    @get:Rule val temporary = TemporaryFolder()
    private val runtime = mockk<NovelAiIllustrationRuntime>()
    private val saved = SavedStateHandle()
    private lateinit var fixture: SessionFixture
    private lateinit var viewModel: NovelAiIllustrationViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        fixture = SessionFixture(temporary.root)
        val input = fixture.live
        val chapter = HostChapterContext("雨夜", "雨停了。她回头。", 40, emptyList(), emptyList(),
            listOf(HostScheme("scheme", "方案", "nai-diffusion-4-5-full", "832x1216", 23, "k_euler", 5f)),
            mockk(relaxed = true), "规则", emptyList())
        val worldbooks = mockk<WorldbookRepository>()
        every { worldbooks.list() } returns WorldbookLibrary()
        every { runtime.worldbooks } returns worldbooks
        every { runtime.sessions } returns fixture.repository
        every { runtime.service } returns fixture.service
        every { runtime.hostSelections(any()) } returns emptyList()
        every { runtime.networkAllowsAutoAnalysis() } returns false
        every { runtime.characterAnalysis } returns mockk(relaxed = true)
        coEvery { runtime.checkCharacterAnalysis(7, false) } returns mockk(relaxed = true)
        coEvery { runtime.context(7, 2) } returns chapter
        coEvery { runtime.currentInput(any()) } returns input
        coEvery { runtime.snapshot(input.bookId, input.chapterIndex, input.passages, emptyList(), input.schemeId, any()) } returns input
        coEvery { runtime.pickChapter(7, 2, 3) } returns input.passages
        coEvery { runtime.snapshot(7, 2, input.passages, emptyList(), "scheme", "") } returns input
        coEvery { runtime.create(input, any(), emptyList(), any()) } coAnswers {
            fixture.repository.create(input, secondArg(), arg(3))
        }
        viewModel = NovelAiIllustrationViewModel(runtime, saved, ApplicationProvider.getApplicationContext())
        viewModel.open(7, 2)
        runBlocking {
            assertNull(idle().error)
            viewModel.scheme("scheme")
            assertNull(idle().error)
        }
    }

    @After fun tearDown() {
        if (::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    private suspend fun idle() = withTimeout(10_000) {
        viewModel.state.first { !it.busy }.also { assertFalse(it.pickingChapter) }
    }

    @Test fun storyboardOnlyBuildsOneEditableProposalPerPickedPassage() = runBlocking {
        viewModel.pickChapter(3, prepare = false)
        val state = idle()
        assertNull(state.error)
        assertEquals(fixture.live.passages, state.drafts)
        assertEquals(fixture.live, state.splitInput)
        assertEquals(listOf(listOf("one"), listOf("two")), state.splitProposals.map { it.passageIds })
        assertTrue(fixture.repository.store.load().sessions.isEmpty())
        assertEquals(0, fixture.gateway.analyses)
    }

    @Test fun preparingPromptsStopsAtReviewWithoutGeneratingOrAdopting() = runBlocking {
        viewModel.pickChapter(3, prepare = true)
        val state = idle()
        assertNull(state.error)
        assertTrue(state.splitProposals.isEmpty())
        assertNull(state.splitInput)
        val session = requireNotNull(state.session)
        assertEquals(session.id, saved.get<String>("nai-session"))
        assertEquals(listOf(listOf("one"), listOf("two")), session.shots.map { it.passageIds })
        assertEquals(listOf(ShotStatus.REVIEW, ShotStatus.REVIEW), session.shots.map { it.status })
        assertEquals(2, fixture.gateway.analyses)
        assertTrue(fixture.gateway.sends.isEmpty())
        assertEquals(0, fixture.gateway.adoptionCount)
    }

    @Test fun failedSnapshotKeepsManualSelectionAndSavedDraft() = runBlocking {
        viewModel.accept(ReaderIllustrationRequest(7, 2, listOf(ReaderIllustrationPassage("manual", 1, 3, "雨夜", "anchor"))))
        val before = viewModel.state.value.drafts
        val persisted = requireNotNull(saved.get<String>("nai-drafts"))
        coEvery { runtime.snapshot(7, 2, fixture.live.passages, emptyList(), "scheme", "") } throws
            IllegalStateException("正文已变化")
        viewModel.pickChapter(3, prepare = true)
        val state = idle()
        assertEquals("正文已变化", state.error)
        assertEquals(before, state.drafts)
        assertEquals(persisted, saved.get<String>("nai-drafts"))
        assertTrue(fixture.repository.store.load().sessions.isEmpty())
        assertEquals(0, fixture.gateway.analyses)
    }

    @Test fun emptyAnswerKeepsExistingStoryboardAndReportsFailure() = runBlocking {
        viewModel.pickChapter(3, prepare = false)
        val previous = idle()
        assertTrue(previous.splitProposals.isNotEmpty())
        coEvery { runtime.pickChapter(7, 2, 3) } returns emptyList()
        viewModel.pickChapter(3, prepare = true)
        val state = idle()
        assertFalse(state.error.isNullOrBlank())
        assertEquals(previous.splitInput, state.splitInput)
        assertEquals(previous.splitProposals, state.splitProposals)
        assertEquals(previous.drafts, state.drafts)
        assertEquals(0, fixture.gateway.analyses)
    }
}
