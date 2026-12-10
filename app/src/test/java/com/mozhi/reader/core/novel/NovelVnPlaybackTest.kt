package com.mozhi.reader.core.novel

import org.junit.Assert.assertEquals
import org.junit.Test

class NovelVnPlaybackTest {
    @Test
    fun typewriterRevealsCompleteCharacterClusters() {
        val text = "甲🙂乙"
        val schedule = NovelVnPlayback.schedule(text, speed = 1f)

        assertEquals(0, NovelVnPlayback.visibleEndOffset(schedule, -1))
        assertEquals(1, NovelVnPlayback.visibleEndOffset(schedule, schedule.startMillis[0].toLong()))
        assertEquals(3, NovelVnPlayback.visibleEndOffset(schedule, schedule.startMillis[1].toLong()))
        assertEquals(text.length, NovelVnPlayback.visibleEndOffset(schedule, schedule.totalMillis.toLong()))
    }

    @Test
    fun emptyTextAndInvalidSpeedsRemainUsable() {
        val empty = NovelVnPlayback.schedule("", speed = 1f)
        assertEquals(0, NovelVnPlayback.visibleEndOffset(empty, Long.MAX_VALUE))
        assertEquals(NovelVnPlayback.autoHoldMillis(10, 1f), NovelVnPlayback.autoHoldMillis(10, Float.NaN))
        assertEquals(NovelVnPlayback.autoHoldMillis(10, 1f), NovelVnPlayback.autoHoldMillis(10, 0f))
    }

    @Test
    fun autoHoldIsLongerForMoreTextAndRespondsToSpeed() {
        val short = NovelVnPlayback.autoHoldMillis(textLength = 5, speed = 1f)
        val long = NovelVnPlayback.autoHoldMillis(textLength = 40, speed = 1f)

        assertEquals(true, long > short)
        assertEquals(short / 2, NovelVnPlayback.autoHoldMillis(textLength = 5, speed = 2f))
    }
}
