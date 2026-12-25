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

/** Pure policy for voice-synced VN auto-advance and silent prefetching. */
object VnAutoAdvancePolicy {
    const val POST_SPEECH_PAUSE_MS = 450L

    /** Returns true when auto-advance must wait for the current beat's voice playback to finish. */
    fun shouldWaitForVoice(
        autoPlay: Boolean,
        voiceFollowEnabled: Boolean,
        currentBeatKey: String,
        spokenBeatKey: String?,
        speechBusy: Boolean
    ): Boolean {
        if (!autoPlay || !voiceFollowEnabled) return false
        return speechBusy || spokenBeatKey != currentBeatKey
    }

    /** Returns the next 1..count beat indices available for silent background prefetching. */
    fun prefetchIndices(currentIndex: Int, totalCount: Int, count: Int = 2): List<Int> {
        if (totalCount <= 0 || count <= 0) return emptyList()
        val end = (currentIndex + count).coerceAtMost(totalCount - 1)
        if (end <= currentIndex) return emptyList()
        return ((currentIndex + 1)..end).toList()
    }
}
