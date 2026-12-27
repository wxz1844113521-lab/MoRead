package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImageKeyPoolCoordinator
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivFetchMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Regression tests for the 3-round Pixiv merge review fixes. */
class PixivMergeReviewRegressionTest {

    private fun mockHttpClient(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun jsonResponse(request: Request, body: String, code: Int = 200): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun pixivPromptsSkipEnglishTranslationAndUsePixivBillingSummary() {
        val pixivSettings = ImageApiSettings(provider = ImageApiProvider.PIXIV, baseUrl = "", model = "")
        val jpPrompt = """<pic tags="銀髪, 笑顔, カフェ" />"""
        assertFalse(ReaderInlineArtPrompts.requiresTranslation(pixivSettings, jpPrompt))
        assertTrue(pixivSettings.billingSummary().contains("Pixiv"))
        assertTrue(pixivSettings.billingSummary().contains("直连"))
        assertFalse(pixivSettings.billingSummary().contains("步"))

        val proxySettings = pixivSettings.copy(baseUrl = "http://127.0.0.1:8787")
        assertTrue(proxySettings.billingSummary().contains("代理"))

        val nai45Settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        assertTrue(ReaderInlineArtPrompts.requiresTranslation(nai45Settings, "银发少女"))
    }

    @Test
    fun mapTransportErrorAndPixivTransportRethrowCancellationException() = runBlocking {
        try {
            mapTransportError(CancellationException("cancelled"))
            fail("Expected CancellationException to be rethrown by mapTransportError")
        } catch (_: CancellationException) {
            // expected
        }

        val cancellingHttp = mockHttpClient { throw CancellationException("job-cancelled") }
        val client = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = "123456_SecretToken",
            settings = PixivCompanionSettings(),
            httpClient = cancellingHttp
        )
        try {
            client.checkConnection()
            fail("Expected CancellationException to propagate from direct checkConnection")
        } catch (_: CancellationException) {
            // expected
        }

        val proxyClient = PixivImageClient(
            proxyBaseUrl = "http://127.0.0.1:8787",
            phpSessId = "123456_SecretToken",
            settings = PixivCompanionSettings(),
            httpClient = cancellingHttp,
            proxyCookieSync = PixivProxyCookieSync()
        )
        try {
            proxyClient.checkConnection()
            fail("Expected CancellationException to propagate from proxy checkConnection")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    fun invalidProxyBaseUrlFailsCleanlyWithoutLeakingMalformedUrl() = runBlocking {
        var networkCalled = false
        val http = mockHttpClient { req ->
            networkCalled = true
            jsonResponse(req, "{}")
        }
        val badUrls = listOf("127.0.0.1:8787", "ftp://proxy.local:8787", "http://proxy.local:8787?token=abc")
        for (bad in badUrls) {
            val client = PixivImageClient(
                proxyBaseUrl = bad,
                phpSessId = "",
                settings = PixivCompanionSettings(),
                httpClient = http,
                proxyCookieSync = PixivProxyCookieSync()
            )
            val check = client.checkConnection()
            assertFalse(check.ok)
            assertEquals("proxy", check.mode)
            assertTrue(check.detail.contains("代理地址"))

            try {
                client.generateImages(ImageRequest(prompt = "cafe"))
                fail("Expected Malformed error for invalid proxy URL: $bad")
            } catch (e: AiClientException.Malformed) {
                assertTrue(e.message.orEmpty().contains("代理地址"))
            }
        }
        assertFalse(networkCalled)
    }

    @Test
    fun keyPoolAndTransportScrubPixivCookieTokenPartInAllErrorTypes() {
        val cookie = "99887766_UniqueSecretPartXYZ"
        val tokenOnly = "UniqueSecretPartXYZ"
        val rawError = AiClientException.Unsupported("upstream failed: $tokenOnly")
        val sanitized = ImageKeyPoolCoordinator.sanitizeThrowable(rawError, listOf(cookie), isPixiv = true)
        assertTrue(sanitized is AiClientException.Unsupported)
        assertFalse(sanitized.message.orEmpty().contains(tokenOnly))
        assertFalse(sanitized.message.orEmpty().contains(cookie))

        val otherProvider = ImageKeyPoolCoordinator.sanitizeThrowable(rawError, listOf(cookie), isPixiv = false)
        assertTrue(otherProvider.message.orEmpty().contains(tokenOnly))
    }

    @Test
    fun followedArtistsPoolCacheKeyReusesPoolAcrossDifferentPrompts() {
        val http = mockHttpClient { req -> jsonResponse(req, "{}") }
        val settings = PixivCompanionSettings(fetchMode = PixivFetchMode.FOLLOWED_ARTISTS)
        val client = PixivImageClient("", "123456_Secret", settings, http)
        val q1 = PixivTagQueryPlanner.plan("cafe", settings)
        val q2 = PixivTagQueryPlanner.plan("beach sunset", settings)
        assertEquals(client.buildPoolCacheKey(q1), client.buildPoolCacheKey(q2))

        val searchSettings = PixivCompanionSettings(fetchMode = PixivFetchMode.TAG_SEARCH)
        val searchClient = PixivImageClient("", "", searchSettings, http)
        assertNotEquals(
            searchClient.buildPoolCacheKey(PixivTagQueryPlanner.plan("cafe", searchSettings)),
            searchClient.buildPoolCacheKey(PixivTagQueryPlanner.plan("beach", searchSettings))
        )
    }
}
