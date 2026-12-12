package com.mozhi.reader.feature.reader

import android.app.Application
import android.os.Handler
import android.os.Looper
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class NeighborRenderSchedulerTest {
    private val rendered = mutableListOf<String>()
    private val scheduler = NeighborRenderScheduler(Handler(Looper.getMainLooper()),
        { rendered += "next" }, { rendered += "previous" })
    private fun idle(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    @Test fun neighborsDoNotRenderInEntryFrameAndAreSplitAcrossFrames() {
        scheduler.schedule()
        scheduler.schedule()
        idle(139)
        assertTrue(rendered.isEmpty())
        idle(1)
        assertEquals(listOf("next"), rendered)
        assertTrue(scheduler.pending)
        idle(47)
        assertEquals(listOf("next"), rendered)
        idle(1)
        assertEquals(listOf("next", "previous"), rendered)
        assertFalse(scheduler.pending)
    }

    @Test fun immediateTurnRendersBothAndInvalidatesDelayedWork() {
        scheduler.schedule()
        scheduler.renderNow()
        assertEquals(listOf("next", "previous"), rendered)
        assertFalse(scheduler.pending)
        idle(300)
        assertEquals(listOf("next", "previous"), rendered)
    }

    @Test fun cancelAfterNextPreventsPreviousFromRenderingAfterDetach() {
        scheduler.schedule()
        idle(140)
        scheduler.cancel()
        idle(100)
        assertEquals(listOf("next"), rendered)
        assertFalse(scheduler.pending)
    }

    @Test fun cancelledGenerationDoesNotConsumeANewSchedule() {
        scheduler.schedule()
        idle(80)
        scheduler.cancel()
        scheduler.schedule()
        idle(139)
        assertTrue(rendered.isEmpty())
        idle(49)
        assertEquals(listOf("next", "previous"), rendered)
    }
}
