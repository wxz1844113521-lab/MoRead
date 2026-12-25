package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.feature.listen.TheaterControlViewModel
import com.mozhi.reader.feature.reader.ReaderSelectionMediaViewModel
import com.mozhi.reader.ui.theme.MoReadTheme
import io.mockk.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercises the real screen effects, rather than duplicating the timer's Boolean condition. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = VnVisualTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VnScreenPlaybackTest {
    @get:Rule val compose = createComposeRule()
    private class Host : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private fun description(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun catalogAndBackgroundPauseAutoAndHiddenDialogueStopsIt() {
        val host = Host()
        val model = mockk<NovelVnViewModel>(relaxed = true)
        val media = mockk<ReaderSelectionMediaViewModel>(relaxed = true)
        every { media.uiState } returns MutableStateFlow(com.mozhi.reader.feature.reader.SelectionMediaUiState())
        val theater = mockk<TheaterControlViewModel>(relaxed = true)
        every { theater.settings } returns MutableStateFlow(TheaterSettings())
        every { theater.activeAmbientScene } returns MutableStateFlow(TheaterAmbientScene.OFF)
        every { theater.ambientStatus } returns MutableStateFlow<String?>(null)
        val chapter = ChapterEntity(bookId = 1, chapterIndex = 0, title = "Chapter", href = "", charCount = 30)
        val state = MutableStateFlow(NovelVnUiState(loading = false, chapters = listOf(chapter), chapterTitle = chapter.title,
            hasStageMarks = true, beats = (0..5).map { NovelVnBeat(it, 1, it * 5, it * 5 + 4, "line", null, "", "", "") }))
        every { model.bookId } returns 1L
        every { model.isPreview } returns false
        every { model.uiState } returns state
        every { model.stageSettings } returns MutableStateFlow(StageSettings(novelFullscreen = false, novelMotion = false))
        every { model.stageStatus } returns MutableStateFlow<NovelStageStatus?>(null)
        every { model.artBillingSummary } returns MutableStateFlow("")
        every { model.messages } returns MutableSharedFlow()
        var advanced = 0
        every { model.advance() } answers {
            advanced++
            state.value = state.value.copy(currentBeatIndex = advanced)
        }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides host) {
                MoReadTheme { NovelVnScreen({}, viewModel = model, selectionMediaViewModel = media, theaterViewModel = theater) }
            }
        }
        compose.runOnIdle { host.registry.currentState = Lifecycle.State.RESUMED }
        applyUiChanges()
        compose.mainClock.advanceTimeBy(80)
        compose.onNodeWithContentDescription(description(R.string.vn_start_auto)).performClick()
        compose.onNodeWithContentDescription(description(R.string.vn_catalog)).performClick()
        applyUiChanges()
        compose.mainClock.advanceTimeBy(4_000)
        compose.runOnIdle { assertEquals(0, advanced) }
        compose.onNode(hasText("Chapter") and hasClickAction()).performClick()
        applyUiChanges()
        compose.mainClock.advanceTimeBy(1_200)
        compose.runOnIdle { assertEquals(1, advanced); host.registry.currentState = Lifecycle.State.CREATED }
        applyUiChanges()
        compose.mainClock.advanceTimeBy(4_000)
        compose.runOnIdle { assertEquals(1, advanced); host.registry.currentState = Lifecycle.State.RESUMED }
        applyUiChanges()
        compose.mainClock.advanceTimeBy(1_200)
        compose.runOnIdle { assertEquals(2, advanced) }
        compose.onNodeWithTag("vn-hide-dialogue").performClick()
        applyUiChanges()
        compose.onNodeWithTag("vn-dialogue").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(4_000)
        compose.runOnIdle { assertEquals(2, advanced) }
        compose.onNodeWithTag("vn-stage").performTouchInput { click(center) }
        applyUiChanges()
        compose.onNodeWithTag("vn-dialogue").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(3_000)
        compose.runOnIdle { assertEquals(2, advanced) }
    }

    private fun applyUiChanges() {
        // With autoAdvance=false, publish external snapshots before sending a recomposition frame.
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }
}
