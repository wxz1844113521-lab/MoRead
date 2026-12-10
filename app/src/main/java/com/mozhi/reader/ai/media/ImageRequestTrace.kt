package com.mozhi.reader.ai.media

import android.util.Log
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Only request identity/timing/outcome. Never log prompts, credentials, URLs or exception messages. */
internal object ImageRequestTrace {
    private val active = AtomicInteger()
    suspend fun <T> request(resolved: ResolvedImageGeneration, block: suspend () -> T): T {
        val id = UUID.randomUUID().toString().take(8)
        val model = resolved.label.replace(Regex("[^\\p{L}\\p{N}_. -]"), "_").take(96)
        val preset = resolved.presetId?.replace(Regex("[^a-zA-Z0-9_-]"), "_")?.take(64) ?: "current"
        val start = System.nanoTime()
        val count = active.incrementAndGet()
        Log.i("ImageDispatch", "start request=$id preset=$preset model=$model active=$count")
        var outcome = "ok"
        try { return block() } catch (error: Throwable) {
            outcome = error.javaClass.simpleName
            throw error
        } finally {
            val remaining = active.decrementAndGet()
            Log.i("ImageDispatch", "end request=$id durationMs=${(System.nanoTime() - start) / 1_000_000} outcome=$outcome active=$remaining")
        }
    }
}
