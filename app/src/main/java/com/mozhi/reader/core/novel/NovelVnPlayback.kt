package com.mozhi.reader.core.novel

import com.mozhi.reader.core.stage.RevealSchedule
import com.mozhi.reader.core.stage.StageReveal

/** Shared, deterministic playback timing for the visual novel reader. */
object NovelVnPlayback {
    fun schedule(text: String, speed: Float): RevealSchedule =
        StageReveal.schedule(
            text = text,
            spans = emptyList(),
            typing = true,
            baseCharMillis = 42f,
            speed = speed
        )

    /** Returns a UTF-16 end offset that never splits a displayed character cluster. */
    fun visibleEndOffset(schedule: RevealSchedule, elapsedMillis: Long): Int {
        val count = schedule.startMillis.count { it <= elapsedMillis }
        return schedule.clusters.getOrNull(count - 1)?.last?.plus(1) ?: 0
    }

    fun autoHoldMillis(textLength: Int, speed: Float): Long {
        val safeSpeed = speed.takeIf { it.isFinite() && it > 0f } ?: 1f
        return ((850.0 + textLength.coerceAtLeast(0) * 52.0) / safeSpeed).toLong()
    }
}
