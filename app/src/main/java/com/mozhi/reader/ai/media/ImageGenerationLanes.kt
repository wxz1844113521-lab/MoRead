package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ResolvedImageGeneration
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** All image entry points share these request limits, including the novel workbench. */
internal object ImageGenerationLanes {
    private val guard = Mutex()
    private val lanes = mutableMapOf<String, Mutex>()
    private val total = Semaphore(3)
    suspend fun <T> withLane(resolved: ResolvedImageGeneration, block: suspend () -> T): T {
        // Presets sharing an endpoint are conservatively treated as the same capacity.
        val identity = resolved.settings?.baseUrl?.trim()?.trimEnd('/')?.lowercase()?.takeIf(String::isNotBlank)
            ?: resolved.label
        val lane = guard.withLock { lanes.getOrPut(identity) { Mutex() } }
        return lane.withLock { total.withPermit { block() } }
    }
}
