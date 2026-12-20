package com.mozhi.reader.feature.illustrationv2.host

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ai.illustrationv2.SessionFixture
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.HostScheme
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.lorebook.LoreRepository
import com.mozhi.reader.feature.reader.ReaderIllustrationPassage
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import io.mockk.coEvery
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
        val chapter = HostChapterContext(
            chapterTitle = "雨夜",
            body = "雨停了。她回头。",
            readableEnd = 40,
            characters = emptyList(),
            outfits = emptyList(),
            schemes = listOf(HostScheme("scheme", "方案", "nai-diffusion-4-5-full", "832x1216", 23, "k_euler", 5f)),
            lore = emptyList(),
            loreWarnings = emptyList(),
            directorName = "Tag 词组风格",
            notices = emptyList()
        )
        every { runtime.lore } returns LoreRepository(temporary.newFolder("lore"))
        every { runtime.directorPresets } returns DirectorPresetStore(temporary.newFolder("director"))
        every { runtime.sessions } returns fixture.repository
        every { runtime.service } returns fixture.service
        every { runtime.hostSelections(any()) } returns emptyList()
        every { runtime.networkAllowsAutoAnalysis() } returns false
        every { runtime.characterAnalysis } returns mockk(relaxed = true)
        every { runtime.activeStDirectorPreset() } returns null
        coEvery {
            runtime.startBuiltinMultiShotChapter(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns null
        coEvery { runtime.checkCharacterAnalysis(7, false) } returns mockk(relaxed = true)
        coEvery { runtime.context(7, 2) } returns chapter
        coEvery { runtime.currentInput(any()) } returns input
        coEvery { runtime.snapshot(input.bookId, input.chapterIndex, input.passages, emptyList(), input.schemeId, any()) } returns input
        coEvery { runtime.pickChapter(7, 2, 3, any(), any(), any()) } returns input.passages
        coEvery { runtime.snapshot(7, 2, input.passages, emptyList(), "scheme", "") } returns input
        coEvery { runtime.create(input, any(), emptyList(), any()) } coAnswers {
            fixture.repository.create(input, secondArg(), arg(3))
        }
        viewModel = NovelAiIllustrationViewModel(runtime, saved, ApplicationProvider.getApplicationContext()).apply {
            planningGate = com.mozhi.reader.ai.client.BackgroundLlmGate.forTest(
                nowMillis = { 0L },
                sleeper = {},
                baseCooldownMillis = 0L
            )
        }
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

    @Test fun createDefaultsToActiveNovelAiSchemeInsteadOfFirstSavedScheme() = runBlocking {
        val first = HostScheme("first", "旧方案", "nai-diffusion-4-5-full", "832x1216", 23, "k_euler", 5f)
        val active = HostScheme("active", "当前方案", "nai-diffusion-4-5-full", "832x1216", 23, "k_euler", 5f)
        val chapter = HostChapterContext(
            chapterTitle = "雨夜", body = "雨停了。她回头。", readableEnd = 40,
            characters = emptyList(), outfits = emptyList(), schemes = listOf(first, active),
            lore = emptyList(), loreWarnings = emptyList(), directorName = "Tag 词组风格", notices = emptyList()
        )
        coEvery { runtime.context(7, 2) } returns chapter
        coEvery { runtime.activeNovelAiSchemeId(any()) } returns "active"
        viewModel.reload()
        val state = idle()
        assertNull(state.error)
        assertEquals(chapter, state.chapter)
        assertEquals("active", state.schemeId)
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

    @Test fun companionHintWithoutPassagesCreatesFallbackDraftImmediately() = runBlocking {
        val before = idle()
        assertTrue(before.drafts.isEmpty())
        val body = "雨停了。她回头。"

        viewModel.accept(ReaderIllustrationRequest(7, 2, emptyList(), editHint = " 她回头 "))

        val state = viewModel.state.value
        val draft = state.drafts.single()
        assertEquals(2, draft.chapterIndex)
        assertEquals("她回头", state.instruction)
        assertEquals(body, draft.text)
        assertEquals(body.substring(draft.startOffset, draft.endOffset), draft.text)
        assertTrue(draft.startOffset >= 0 && draft.endOffset <= body.length && draft.endOffset > draft.startOffset)
        assertEquals("companion-hint-2-${draft.startOffset}", draft.id)
        assertTrue(draft.stableAnchor.isEmpty())
        assertNotNull(saved.get<String>("nai-drafts"))
        assertTrue(saved.get<String>("nai-drafts").orEmpty().contains("companion-hint-2-"))
        assertEquals("她回头", saved.get<String>("nai-instruction"))
    }

    @Test fun companionHintBeforeChapterLoadsIsAppliedAfterRefresh() = runBlocking {
        val gate = CompletableDeferred<HostChapterContext>()
        val chapter = HostChapterContext(
            chapterTitle = "雨夜", body = "雨停了。她回头。", readableEnd = 40,
            characters = emptyList(), outfits = emptyList(),
            schemes = listOf(HostScheme("scheme", "方案", "nai-diffusion-4-5-full", "832x1216", 23, "k_euler", 5f)),
            lore = emptyList(), loreWarnings = emptyList(), directorName = "Tag 词组风格", notices = emptyList()
        )
        coEvery { runtime.context(7, 2) } coAnswers { gate.await() }
        val freshSaved = SavedStateHandle()
        val fresh = NovelAiIllustrationViewModel(runtime, freshSaved, ApplicationProvider.getApplicationContext())
        try {
            fresh.open(7, 2)
            fresh.accept(ReaderIllustrationRequest(7, 2, emptyList(), editHint = "雨夜"))
            assertNull(fresh.state.value.chapter)
            assertTrue(fresh.state.value.drafts.isEmpty())
            assertEquals("雨夜", fresh.state.value.instruction)

            gate.complete(chapter)
            val final = withTimeout(10_000) {
                fresh.state.first { !it.busy && it.chapter != null && it.drafts.isNotEmpty() }
            }
            val draft = final.drafts.single()
            assertEquals("雨停了。她回头。", draft.text)
            assertEquals("雨夜", final.instruction)
            assertEquals("companion-hint-2-${draft.startOffset}", draft.id)
            assertTrue(freshSaved.get<String>("nai-drafts").orEmpty().contains("companion-hint-2-"))
        } finally {
            fresh.viewModelScope.cancel()
        }
    }

    @Test fun emptyAnswerKeepsExistingStoryboardAndReportsFailure() = runBlocking {
        viewModel.pickChapter(3, prepare = false)
        val previous = idle()
        assertTrue(previous.splitProposals.isNotEmpty())
        coEvery { runtime.pickChapter(7, 2, 3, any(), any(), any()) } returns emptyList()
        viewModel.pickChapter(3, prepare = true)
        val state = idle()
        assertFalse(state.error.isNullOrBlank())
        assertEquals(previous.splitInput, state.splitInput)
        assertEquals(previous.splitProposals, state.splitProposals)
        assertEquals(previous.drafts, state.drafts)
        assertEquals(0, fixture.gateway.analyses)
    }
}
