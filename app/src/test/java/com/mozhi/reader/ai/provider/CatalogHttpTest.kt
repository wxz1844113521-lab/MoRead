package com.mozhi.reader.ai.provider

import io.mockk.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import okhttp3.Call
import okhttp3.Callback
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogHttpTest {
    @Test fun cancellingCatalogRequestCancelsTheOkHttpCall() = runTest {
        val call = mockk<Call>(relaxed = true)
        val started = AtomicBoolean()
        every { call.enqueue(any()) } answers { started.set(true) }
        val job = launch { call.readCatalogResponse { error("No response expected") } }
        runCurrent()
        assertTrue(started.get())
        job.cancelAndJoin()
        verify(exactly = 1) { call.cancel() }
    }
}
