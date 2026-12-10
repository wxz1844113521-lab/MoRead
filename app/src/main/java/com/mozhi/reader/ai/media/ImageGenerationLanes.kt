package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ResolvedImageGeneration
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** All image entry points share these request limits, including the novel workbench. */
internal object ImageGenerationLanes {
    private val guard = Mutex()
    private val lanes = mutableMapOf<String, Mutex>()
    private val total = Semaphore(3)
    fun identity(resolved: ResolvedImageGeneration): String {
        val baseUrl = resolved.settings?.baseUrl?.trim()?.takeIf(String::isNotBlank) ?: return resolved.label
        val url = baseUrl.toHttpUrlOrNull() ?: return baseUrl.trimEnd('/').lowercase()
        val endpointPath = url.encodedPath.trimEnd('/').removeSuffix("/images/generations")
        return url.newBuilder().encodedPath(endpointPath.ifBlank { "/" }).build().toString().trimEnd('/')
    }
    suspend fun <T> withLane(resolved: ResolvedImageGeneration, block: suspend () -> T): T {
        // Presets sharing an endpoint are conservatively treated as the same capacity.
        val lane = guard.withLock { lanes.getOrPut(identity(resolved)) { Mutex() } }
        return lane.withLock { total.withPermit { block() } }
    }
}
