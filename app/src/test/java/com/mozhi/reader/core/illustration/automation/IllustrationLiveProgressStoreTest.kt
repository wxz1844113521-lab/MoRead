package com.mozhi.reader.core.illustration.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IllustrationLiveProgressStoreTest {
    @Test fun tracksStagesFloorsElapsedAndInFlightCountsAndClearsSafely() {
        val tracker = ChapterLiveProgressTracker()

        tracker.beginStage(bookId = 7L, chapterIndex = 2, stage = ChapterLiveStage.PLANNING, nsfwRouted = true, nowMs = 1_000L)
        tracker.updateFloor(bookId = 7L, chapterIndex = 2, floorCurrent = 1, floorTotal = 2, nowMs = 5_000L)

        val planning = tracker.progressFor(7L, 2)
        assertNotNull(planning)
        assertEquals(ChapterLiveStage.PLANNING, planning!!.stage)
        // Same stage keeps original stageStartedAtMs so elapsed timer doesn't reset across floors.
        assertEquals(1_000L, planning.stageStartedAtMs)
        assertEquals(1, planning.floorCurrent)
        assertEquals(2, planning.floorTotal)
        assertTrue(planning.nsfwRouted)
        assertEquals(4L, planning.elapsedSeconds(nowMs = 5_000L))

        tracker.imageRequestStarted(7L, 2, count = 1, totalHint = 4, nowMs = 10_000L)
        tracker.imageRequestStarted(7L, 2, count = 1, totalHint = 4, nowMs = 11_000L)
        assertEquals(2, tracker.progressFor(7L, 2)?.inFlightImages)
        assertEquals(ChapterLiveStage.DRAWING, tracker.progressFor(7L, 2)?.stage)
        assertEquals(10_000L, tracker.progressFor(7L, 2)?.stageStartedAtMs)

        tracker.updateCounts(7L, 2, completedImages = 1, totalImages = 4, adoptedImages = 1, nowMs = 15_000L)
        tracker.imageRequestFinished(7L, 2, count = 1, nowMs = 15_500L)
        val drawing = tracker.progressFor(7L, 2)!!
        assertEquals(1, drawing.inFlightImages)
        assertEquals(1, drawing.completedImages)
        assertEquals(4, drawing.totalImages)
        assertEquals(1, drawing.adoptedImages)

        // Never dips below zero on extra finished notifications.
        tracker.imageRequestFinished(7L, 2, count = 5, nowMs = 16_000L)
        assertEquals(0, tracker.progressFor(7L, 2)?.inFlightImages)

        tracker.clear(7L, 2)
        assertNull(tracker.progressFor(7L, 2))
        assertFalse(tracker.state.value.containsKey(7L to 2))
    }
}
