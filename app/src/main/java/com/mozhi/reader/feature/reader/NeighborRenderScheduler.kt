package com.mozhi.reader.feature.reader

import android.os.Handler

/**
 * Spreads neighbor page rendering after the current page reaches the screen. Drawing both
 * neighbors in the entry frame allocates 20+ MB and shows up as a visible hitch.
 */
internal class NeighborRenderScheduler(
    private val handler: Handler,
    private val renderNext: () -> Unit,
    private val renderPrevious: () -> Unit
) {
    private var generation = 0
    var pending = false
        private set

    fun schedule() {
        if (pending) return
        pending = true
        val token = ++generation
        handler.postDelayed({
            if (token != generation) return@postDelayed
            renderNext()
            handler.postDelayed({
                if (token != generation) return@postDelayed
                pending = false
                renderPrevious()
            }, PREVIOUS_DELAY_MS)
        }, NEXT_DELAY_MS)
    }

    fun renderNow() {
        generation++
        pending = false
        renderNext()
        renderPrevious()
    }

    fun cancel() {
        generation++
        pending = false
    }

    private companion object {
        const val NEXT_DELAY_MS = 140L
        const val PREVIOUS_DELAY_MS = 48L
    }
}
