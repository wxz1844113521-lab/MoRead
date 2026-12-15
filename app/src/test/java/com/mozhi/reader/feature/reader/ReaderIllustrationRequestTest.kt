package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReaderIllustrationRequestTest {
    @Test
    fun chapterRequestSurvivesRestorationAndCannotBeConsumedAsPlainNavigation() = runTest {
        val handle = SavedStateHandle()
        val chapter = ReaderIllustrationRequest(81L, 3, emptyList(), chapterMode = true)
        handle.requestReaderIllustration(chapter)
        val restored = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
        restored.consumeReaderIllustration(ReaderIllustrationRequest(81L, 3, emptyList()))
        assertEquals(chapter, restored.readerIllustrationRequest().first())
        restored.consumeReaderIllustration(chapter)
        assertNull(restored.readerIllustrationRequest().first())
    }

    @Test
    fun discretePassagesAndTheirChosenOrderSurviveRestorationAndStaleConsumption() = runTest {
        val handle = SavedStateHandle()
        val first = ReaderIllustrationRequest(81L, 3, listOf(
            ReaderIllustrationPassage("third", 19, 25, "第三段🙂", "third-anchor"),
            ReaderIllustrationPassage("first", 0, 3, "第一段", "first-anchor")
        ))
        handle.requestReaderIllustration(first)
        val restored = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
        assertEquals(first, restored.readerIllustrationRequest().first())
        val second = first.copy(chapterIndex = 4, passages = emptyList())
        restored.requestReaderIllustration(second)
        restored.consumeReaderIllustration(first)
        assertEquals(second, restored.readerIllustrationRequest().first())
        restored.consumeReaderIllustration(second)
        assertNull(restored.readerIllustrationRequest().first())
    }
}
