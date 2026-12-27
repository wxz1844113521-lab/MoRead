package com.mozhi.reader.ai.client

import com.mozhi.reader.core.media.ImagePurpose
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivFetchMode
import com.mozhi.reader.core.media.PixivRatingMode
import com.mozhi.reader.core.media.PixivShotKind
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PixivImageClientTest {

    private val fakePng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
    )
    private val fakeJpg = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10
    )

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

    private fun imageResponse(request: Request, bytes: ByteArray, contentType: String = "image/png"): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(bytes.toResponseBody(contentType.toMediaType()))
            .build()

    @Test
    fun directModeAttachesRefererUserAgentAndCookieAndDownloadsBytes() = runBlocking {
        val captured = mutableListOf<Request>()
        val pool = PixivPoolCache()
        val cookie = "987654_SecretCookieValueXYZ"
        val http = mockHttpClient { req ->
            captured += req
            when {
                req.url.encodedPath.startsWith("/ajax/search/artworks/") -> jsonResponse(
                    req,
                    """
                    {
                      "error": false,
                      "body": {
                        "illustManga": {
                          "data": [
                            {
                              "id": "1001",
                              "title": "Rainy Cafe",
                              "userId": "555",
                              "userName": "ArtistA",
                              "illustType": 0,
                              "aiType": 1,
                              "tags": ["カフェ", "雨", "1000users入り"],
                              "url": "https://i.pximg.net/c/250x250_80_a2/1001_square1200.jpg",
                              "urls": { "regular": "https://i.pximg.net/img-master/img/1001_p0.jpg" }
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent()
                )
                req.url.host == "i.pximg.net" -> imageResponse(req, fakePng)
                else -> jsonResponse(req, "{}", 404)
            }
        }

        val client = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = cookie,
            settings = PixivCompanionSettings(fetchMode = PixivFetchMode.TAG_SEARCH, mode = PixivRatingMode.SAFE),
            httpClient = http,
            poolCache = pool,
            random = Random(42)
        )
        val result = client.generateImages(ImageRequest(prompt = "cafe rain"))
        assertEquals(1, result.size)
        assertArrayEquals(fakePng, result.first().bytes)
        assertEquals(2, captured.size)

        val apiReq = captured[0]
        assertEquals("www.pixiv.net", apiReq.url.host)
        assertEquals("https://www.pixiv.net/", apiReq.header("Referer"))
        val apiUa = apiReq.header("User-Agent").orEmpty()
        assertTrue(apiUa.contains("Windows NT") && apiUa.contains("Chrome/"))
        assertFalse(apiUa.contains("Mobile"))
        assertEquals(PixivApiTransport.DEFAULT_ACCEPT_LANGUAGE, apiReq.header("Accept-Language"))
        assertEquals("PHPSESSID=$cookie", apiReq.header("Cookie"))
        assertEquals("safe", apiReq.url.queryParameter("mode"))
        assertTrue(apiReq.url.queryParameter("word").orEmpty().contains("1000users入り"))

        val imgReq = captured[1]
        assertEquals("https://www.pixiv.net/", imgReq.header("Referer"))
        assertEquals(PixivApiTransport.DEFAULT_ACCEPT_LANGUAGE, imgReq.header("Accept-Language"))
        assertFalse(imgReq.header("User-Agent").orEmpty().contains("Mobile"))
    }

    @Test
    fun proxyModeRoutesSearchAndImageThroughProxyBase() = runBlocking {
        val captured = mutableListOf<Request>()
        val pool = PixivPoolCache()
        val http = mockHttpClient { req ->
            captured += req
            when (req.url.encodedPath) {
                "/api/plugins/pixiv-proxy/search" -> jsonResponse(
                    req,
                    """
                    {
                      "ok": true,
                      "items": [
                        {
                          "id": "2002",
                          "title": "Sunset",
                          "userId": "77",
                          "illustType": 0,
                          "aiType": 1,
                          "tags": ["夕暮れ", "風景"],
                          "urls": { "regular": "https://i.pximg.net/2002.jpg" }
                        }
                      ]
                    }
                    """.trimIndent()
                )
                "/api/plugins/pixiv-proxy/img" -> imageResponse(req, fakeJpg, "image/jpeg")
                else -> jsonResponse(req, "{}", 404)
            }
        }

        val client = PixivImageClient(
            proxyBaseUrl = "http://127.0.0.1:8787/api/plugins/pixiv-proxy/",
            phpSessId = "",
            settings = PixivCompanionSettings(fetchMode = PixivFetchMode.TAG_SEARCH, mode = PixivRatingMode.SAFE),
            httpClient = http,
            poolCache = pool,
            random = Random(7)
        )
        val result = client.generateImages(ImageRequest(prompt = "sunset landscape", purpose = ImagePurpose.BACKGROUND))
        assertArrayEquals(fakeJpg, result.first().bytes)
        assertEquals("image/jpeg", result.first().mediaType)
        assertEquals("/api/plugins/pixiv-proxy/search", captured[0].url.encodedPath)
        assertEquals("1", captured[0].url.queryParameter("quality"))
        assertEquals("/api/plugins/pixiv-proxy/img", captured[1].url.encodedPath)
        assertEquals("https://i.pximg.net/2002.jpg", captured[1].url.queryParameter("url"))
    }

    @Test
    fun r18WithoutPhpSessIdFailsExplicitlyAndNeverDowngradesToSafe() = runBlocking {
        var networkCalled = false
        val http = mockHttpClient { req ->
            networkCalled = true
            jsonResponse(req, "{}")
        }

        // Case 1: explicit R-18 mode without cookie
        val explicitR18 = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = "",
            settings = PixivCompanionSettings(mode = PixivRatingMode.R18),
            httpClient = http,
            poolCache = PixivPoolCache()
        )
        try {
            explicitR18.generateImages(ImageRequest(prompt = "girl cafe"))
            fail("Expected explicit error when R-18 mode lacks PHPSESSID")
        } catch (e: AiClientException.Unsupported) {
            assertTrue(e.message.orEmpty().contains("R-18"))
            assertTrue(e.message.orEmpty().contains("PHPSESSID"))
        }

        // Case 2: cgForceR18 + intimate/NSFW shot under safe mode without cookie
        val forcedCg = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = "",
            settings = PixivCompanionSettings(mode = PixivRatingMode.SAFE, cgForceR18 = true),
            httpClient = http,
            poolCache = PixivPoolCache()
        )
        try {
            forcedCg.generateImages(ImageRequest(prompt = "couple kissing", nsfw = true, purpose = ImagePurpose.CG))
            fail("Expected explicit error when cgForceR18 triggers without PHPSESSID")
        } catch (e: AiClientException.Unsupported) {
            assertTrue(e.message.orEmpty().contains("R-18"))
            assertTrue(e.message.orEmpty().contains("未降级"))
        }

        assertFalse(networkCalled)
    }

    @Test
    fun candidatePoolCyclesWithoutImmediateRepeatsAndWithoutExtraSearchCalls() = runBlocking {
        var searchCalls = 0
        val downloaded = mutableListOf<String>()
        val pool = PixivPoolCache()
        val http = mockHttpClient { req ->
            when {
                req.url.encodedPath.startsWith("/ajax/search/artworks/") -> {
                    searchCalls++
                    jsonResponse(
                        req,
                        """
                        {
                          "error": false,
                          "body": {
                            "illustManga": {
                              "data": [
                                { "id": "A", "tags": ["カフェ"], "urls": { "regular": "https://i.pximg.net/A.png" } },
                                { "id": "B", "tags": ["カフェ"], "urls": { "regular": "https://i.pximg.net/B.png" } },
                                { "id": "C", "tags": ["カフェ"], "urls": { "regular": "https://i.pximg.net/C.png" } }
                              ]
                            }
                          }
                        }
                        """.trimIndent()
                    )
                }
                req.url.host == "i.pximg.net" -> {
                    downloaded += req.url.encodedPath
                    imageResponse(req, fakePng)
                }
                else -> jsonResponse(req, "{}", 404)
            }
        }

        val client = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = "",
            settings = PixivCompanionSettings(fetchMode = PixivFetchMode.TAG_SEARCH),
            httpClient = http,
            poolCache = pool,
            random = Random(123)
        )

        repeat(4) {
            client.generateImages(ImageRequest(prompt = "cafe"))
        }

        assertEquals(1, searchCalls)
        assertEquals(4, downloaded.size)
        // First 3 draws must cover all 3 distinct items before wrapping around.
        assertEquals(3, downloaded.take(3).toSet().size)
        // Consecutive redraws must never return the exact same image back-to-back.
        for (i in 1 until downloaded.size) {
            assertNotEquals(downloaded[i - 1], downloaded[i])
        }
    }

    @Test
    fun sceneBoostSortsSceneryTaggedItemsBeforeNormalOnes() {
        val items = listOf(
            PixivIllustItem(id = "normal", tags = listOf("建物"), regularUrl = "https://i.pximg.net/n.jpg"),
            PixivIllustItem(id = "boosted", tags = listOf("風景", "夜景"), regularUrl = "https://i.pximg.net/b.jpg")
        )
        val sorted = PixivPoolProcessor.sortAndShufflePool(items, PixivShotKind.SCENE, Random(1))
        assertEquals("boosted", sorted.first().id)
    }

    @Test
    fun checkConnectionReportsProxyUserAndScrubsErrors() = runBlocking {
        val cookie = "424242_TopSecretToken999"
        val http = mockHttpClient { req ->
            when (req.url.encodedPath) {
                "/config" -> jsonResponse(req, """{ "ok": true }""")
                "/account" -> jsonResponse(
                    req,
                    """{ "ok": true, "isLogin": true, "user": { "id": "424242", "name": "ReaderUser" } }"""
                )
                else -> jsonResponse(req, """{ "ok": false, "error": "bad $cookie" }""", 500)
            }
        }
        val client = PixivImageClient(
            proxyBaseUrl = "http://127.0.0.1:8787",
            phpSessId = cookie,
            settings = PixivCompanionSettings(),
            httpClient = http,
            proxyCookieSync = PixivProxyCookieSync()
        )
        val check = client.checkConnection()
        assertTrue(check.ok)
        assertEquals("proxy", check.mode)
        assertTrue(check.loggedIn)
        assertEquals("ReaderUser", check.userName)
        assertEquals("424242", check.userId)
    }

    @Test
    fun r18DirectHttp401ThrowsExplicitErrorWithoutCookieLeak() = runBlocking {
        val cookie = "555555_VerySecretCookieABC"
        val http = mockHttpClient { req ->
            jsonResponse(req, """{ "error": true, "message": "Unauthorized $cookie" }""", 401)
        }
        val client = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = cookie,
            settings = PixivCompanionSettings(mode = PixivRatingMode.R18),
            httpClient = http,
            poolCache = PixivPoolCache()
        )
        try {
            client.generateImages(ImageRequest(prompt = "girl"))
            fail("Expected explicit 401 error for R-18")
        } catch (e: AiClientException.Unsupported) {
            assertTrue(e.message.orEmpty().contains("未降级"))
            assertFalse(e.message.orEmpty().contains(cookie))
        }
    }

    @Test
    fun directGuestCheckUsesSearchProbeFallsBackToRankingAndReportsDetail() = runBlocking {
        val paths = mutableListOf<String>()
        var searchCode = 200
        var rankingCode = 200
        val http = mockHttpClient { req ->
            paths += req.url.encodedPath
            assertFalse(req.url.encodedPath.contains("/ajax/top/illust"))
            assertFalse(req.header("User-Agent").orEmpty().contains("Mobile"))
            assertEquals(PixivApiTransport.DEFAULT_ACCEPT_LANGUAGE, req.header("Accept-Language"))
            when {
                req.url.encodedPath.startsWith("/ajax/search/artworks/") -> {
                    assertEquals("風景", req.url.queryParameter("word"))
                    assertEquals("safe", req.url.queryParameter("mode"))
                    assertEquals("all", req.url.queryParameter("type"))
                    if (searchCode == 200) jsonResponse(req, """{ "error": false, "body": { "illustManga": { "data": [] } } }""")
                    else jsonResponse(req, """{ "error": true, "message": "bad search param" }""", searchCode)
                }
                req.url.encodedPath == "/ranking.php" -> {
                    assertEquals("json", req.url.queryParameter("format"))
                    assertEquals("daily", req.url.queryParameter("mode"))
                    if (rankingCode == 200) jsonResponse(req, """{ "contents": [] }""")
                    else jsonResponse(req, """{ "message": "ranking unavailable" }""", rankingCode)
                }
                else -> jsonResponse(req, "{}", 404)
            }
        }
        val client = PixivImageClient("", "", PixivCompanionSettings(), http)

        val primaryOk = client.checkConnection()
        assertTrue(primaryOk.ok)
        assertFalse(primaryOk.loggedIn)
        assertEquals(1, paths.size)

        paths.clear()
        searchCode = 400
        val fallbackOk = client.checkConnection()
        assertTrue(fallbackOk.ok)
        assertFalse(fallbackOk.loggedIn)
        assertEquals(2, paths.size)
        assertEquals("/ranking.php", paths[1])

        rankingCode = 503
        val bothFailed = client.checkConnection()
        assertFalse(bothFailed.ok)
        assertTrue(bothFailed.detail.contains("HTTP 400"))
        assertTrue(bothFailed.detail.contains("bad search param"))
        assertTrue(bothFailed.detail.contains("HTTP 503"))
        assertTrue(bothFailed.detail.contains("ranking unavailable"))
    }

    @Test
    fun guestDirectDiscoveryUsesRankingJsonAndSanitizesPastedCookie() = runBlocking {
        assertEquals("123456_SecretXYZ", PixivCompanionSettings.sanitizePhpSessId("  PHPSESSID=123456_SecretXYZ; path=/; domain=.pixiv.net  "))
        assertEquals("123456_SecretXYZ", PixivCompanionSettings.sanitizePhpSessId("Cookie: PHPSESSID=123456_SecretXYZ; foo=bar"))
        assertEquals("123456_SecretXYZ", PixivCompanionSettings.sanitizePhpSessId("123456_SecretXYZ;"))
        assertEquals("", PixivCompanionSettings.sanitizePhpSessId("  PHPSESSID= ; "))
        assertEquals("123456", PixivCompanionSettings.extractUserId("PHPSESSID=123456_SecretXYZ;"))

        val rankingJson = """
            { "contents": [{ "illust_id": 888, "title": "Rank", "user_id": 42, "user_name": "Art", "illust_type": 0, "illust_page_count": 1, "tags": ["風景"], "url": "https://i.pximg.net/c/240x480/888.jpg" }] }
        """.trimIndent()
        val parsed = PixivWireCodec.parseItemsResponse(rankingJson, proxyShape = false, cleanCookie = "")
        assertEquals(1, parsed.size)
        assertEquals("888", parsed[0].id)
        assertEquals("42", parsed[0].userId)
        assertEquals("Art", parsed[0].userName)
        val guestDiscoveryUrl = PixivWireCodec.buildFetchUrl(
            "", false, "", PixivCompanionSettings(fetchMode = PixivFetchMode.DISCOVERY),
            PixivPlannedQuery(emptyList(), "", PixivShotKind.NORMAL, PixivRatingMode.SAFE)
        )
        assertTrue(guestDiscoveryUrl.contains("/ranking.php?format=json&mode=daily&p=1"))

        var sentCookie = ""
        val http = mockHttpClient { req ->
            sentCookie = req.header("Cookie").orEmpty()
            jsonResponse(req, """{ "error": false, "body": { "page": { "ids": [1] } } }""")
        }
        val dirtyCheck = PixivImageClient("", "  PHPSESSID=123456_SecretXYZ; path=/  ", PixivCompanionSettings(), http).checkConnection()
        assertTrue(dirtyCheck.ok)
        assertTrue(dirtyCheck.loggedIn)
        assertEquals("PHPSESSID=123456_SecretXYZ", sentCookie)

        try {
            PixivImageClient("", "PHPSESSID=;", PixivCompanionSettings(mode = PixivRatingMode.R18), http)
                .generateImages(ImageRequest(prompt = "girl"))
            fail("Expected R-18 rejection for empty sanitized PHPSESSID")
        } catch (_: AiClientException.Unsupported) {
            // expected
        }
    }
}
