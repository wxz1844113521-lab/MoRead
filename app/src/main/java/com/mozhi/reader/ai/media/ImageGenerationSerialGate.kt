package com.mozhi.reader.ai.media

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object ImageGenerationSerialGate {
    private val mutex = Mutex()

    suspend fun <Result> withPermit(request: suspend () -> Result): Result = mutex.withLock { request() }
}
