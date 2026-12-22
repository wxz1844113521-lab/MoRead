package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.NovelAiImageClient
import com.mozhi.reader.core.media.ImageApiProvider
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageKeyPoolCoordinatorTest {
    private val keys = listOf("pst-key-one-1111", "pst-key-two-2222", "pst-key-three-3333")

    @Test
    fun novelAiPoolRoundRobinsEnforcesPerKeyConcurrencyOneAndCooldownJitter() = runBlocking {
        val now = AtomicLong(10_000L)
        val sleeps = CopyOnWriteArrayList<Long>()
        val activePerKey = ConcurrentHashMap<String, AtomicInteger>()
        val peakPerKey = ConcurrentHashMap<String, AtomicInteger>()
        val usedKeys = CopyOnWriteArrayList<String>()

        val coordinator = ImageKeyPoolCoordinator(
            clock = { now.get() },
            sleeper = { ms ->
                sleeps += ms
                now.addAndGet(ms)
            },
            jitterMillis = { 2_000L }
        )

        val jobs = (0 until 4).map { idx ->
            async {
                coordinator.executeWithKeyPool(
                    poolKey = "nai-pool",
                    keys = keys,
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://image.novelai.net",
                    model = "nai-diffusion-4-5-full",
                    globalConcurrency = 3
                ) { apiKey, _, _, _ ->
                    val counter = activePerKey.computeIfAbsent(apiKey) { AtomicInteger() }
                    val cur = counter.incrementAndGet()
                    peakPerKey.computeIfAbsent(apiKey) { AtomicInteger() }.accumulateAndGet(cur, ::maxOf)
                    usedKeys += apiKey
                    try {
                        delay(30L)
                        "ok-$idx"
                    } finally {
                        counter.decrementAndGet()
                    }
                }
            }
        }
        val results = jobs.awaitAll()
        assertEquals(4, results.size)
        assertTrue("All 3 keys must be used: $usedKeys", usedKeys.toSet() == keys.toSet())
        keys.forEach { key ->
            assertEquals("NovelAI per-key concurrency must be strictly 1", 1, peakPerKey[key]?.get() ?: 0)
        }
        assertTrue("Reusing the first key must apply jittered cooldown", sleeps.any { it == 2_000L })
    }

    @Test
    fun rateLimit429CoolsKeyAndFailsOverToNextKeyImmediately() = runBlocking {
        val now = AtomicLong(1_000L)
        val coordinator = ImageKeyPoolCoordinator(
            clock = { now.get() },
            sleeper = { now.addAndGet(it) },
            jitterMillis = { 0L }
        )
        val attempts = CopyOnWriteArrayList<String>()

        val result = coordinator.executeWithKeyPool(
            poolKey = "nai-429",
            keys = keys.take(2),
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "nai-diffusion-4-5-full",
            globalConcurrency = 2
        ) { apiKey, _, _, _ ->
            attempts += apiKey
            if (apiKey == keys[0]) throw AiClientException.RateLimited(retryAfterSeconds = 45L)
            "recovered"
        }

        assertEquals("recovered", result)
        assertEquals(listOf(keys[0], keys[1]), attempts)

        val snapshot = coordinator.healthSnapshot(keys.take(2), ImageApiProvider.NOVELAI, "https://image.novelai.net")
        assertEquals(KeyHealthState.COOLDOWN, snapshot[0].state)
        assertEquals(45, snapshot[0].remainingCooldownSeconds)
        assertEquals(KeyHealthState.READY, snapshot[1].state)
    }

    @Test
    fun authAndQuotaErrorsTripKeyUntilReset() = runBlocking {
        val coordinator = ImageKeyPoolCoordinator(jitterMillis = { 0L })
        val attempts = CopyOnWriteArrayList<String>()

        val result = coordinator.executeWithKeyPool(
            poolKey = "nai-trip",
            keys = keys.take(2),
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "nai-diffusion-4-5-full",
            globalConcurrency = 2
        ) { apiKey, _, _, _ ->
            attempts += apiKey
            if (apiKey == keys[0]) throw AiClientException.Http(402, "payment required")
            "ok-from-key-2"
        }

        assertEquals("ok-from-key-2", result)
        assertEquals(listOf(keys[0], keys[1]), attempts)

        val trippedSnapshot = coordinator.healthSnapshot(keys.take(2), ImageApiProvider.NOVELAI, "https://image.novelai.net")
        assertEquals(KeyHealthState.TRIPPED, trippedSnapshot[0].state)
        assertEquals(402, trippedSnapshot[0].tripCode)

        coordinator.resetTrips(listOf(keys[0]))
        val resetSnapshot = coordinator.healthSnapshot(keys.take(2), ImageApiProvider.NOVELAI, "https://image.novelai.net")
        assertEquals(KeyHealthState.READY, resetSnapshot[0].state)
    }

    @Test
    fun sanitizeTextMasksRawKeyAndClientFastFails429WhenPoolActive() = runBlocking {
        val leaked = "upstream rejected ${keys[0]} due to limit"
        val clean = ImageKeyPoolCoordinator.sanitizeText(leaked, keys)
        assertFalse(clean.contains(keys[0]))
        assertTrue(clean.contains("pst-***1111"))

        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Too Many Requests").header("Retry-After", "17")
                .body("""{"message":"rate limited"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = keys[0],
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http,
            waitBeforeRetry = {},
            fastFailOnRateLimit = true
        )

        var caught: AiClientException.RateLimited? = null
        try {
            client.generateImages("1girl, smiling", 1, "832x1216")
        } catch (err: AiClientException.RateLimited) {
            caught = err
        }
        assertEquals("fastFailOnRateLimit must not burn retries on the same key", 1, calls.get())
        assertEquals(17L, caught?.retryAfterSeconds)

        // Ensure helper zip compiles cleanly for reuse if needed.
        assertTrue(dummyZip().isNotEmpty())
    }

    private fun dummyZip(): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("image_0.png"))
            zip.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
            zip.closeEntry()
        }
    }.toByteArray()
}
