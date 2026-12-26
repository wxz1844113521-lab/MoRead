package com.mozhi.reader.ai.client

import com.mozhi.reader.core.media.PixivAiFilter
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivFetchMode
import com.mozhi.reader.core.media.PixivRatingMode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Full-mock regression tests for the 4 Pixiv Companion review fixes:
 * 1) Direct mode resolves HD regular URL from /ajax/illust/{id} with LRU cache reuse.
 * 2) Proxy mode syncs Cookie to POST /config once and checks /account for R-18 when local Cookie is blank.
 * 3) Direct mode checkConnection validates real auth via /ajax/follow_latest/illust.
 * 4) Tag search 0-hit performs 2-step gentle relaxation without downgrading R-18 or bypassing filters.
 */
class PixivReviewFixesTest {

    private val fakePng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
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

    private fun imageResponse(request: Request, bytes: ByteArray): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(bytes.toResponseBody("image/png".toMediaType()))
            .build()

    private fun readRequestBody(request: Request): String {
        val body = request.body ?: return ""
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    @Test
    fun parseItemObjectDoesNotMaskListUrlAsRegularUrl() {
        val thumb = "https://i.pximg.net/c/250x250_80_a2/img-master/img/999_square1200.jpg"
        val json = """
            {
              "error": false,
              "body": {
                "illustManga": {
                  "data": [
                    { "id": "999", "title": "ThumbOnly", "tags": ["風景"], "url": "$thumb" }
                  ]
                }
              }
            }
        """.trimIndent()
        val items = PixivWireCodec.parseItemsResponse(json, proxyShape = false, cleanCookie = "")
        assertEquals(1, items.size)
        assertEquals("", items[0].regularUrl)
        assertEquals(thumb, items[0].thumbUrl)
        assertTrue(PixivWireCodec.isCroppedThumbnailUrl(thumb))
    }

    @Test
    fun directModeResolvesHdRegularUrlFromDetailAndReusesLruCache() = runBlocking {
        val thumbUrl = "https://i.pximg.net/c/250x250_80_a2/img-master/img/3003_square1200.jpg"
        val regularUrl = "https://i.pximg.net/img-master/img/2026/3003_p0_master1200.jpg"
        var detailCalls = 0
        val downloadedUrls = mutableListOf<String>()
        val detailCache = PixivDetailUrlCache()
        val http = mockHttpClient { req ->
            when {
                req.url.encodedPath.startsWith("/ajax/search/artworks/") -> jsonResponse(
                    req,
                    """
                    {
                      "error": false,
                      "body": {
                        "illustManga": {
                          "data": [
                            { "id": "3003", "tags": ["カフェ"], "url": "$thumbUrl" }
                          ]
                        }
                      }
                    }
                    """.trimIndent()
                )
                req.url.encodedPath == "/ajax/illust/3003" -> {
                    detailCalls++
                    assertEquals("zh", req.url.queryParameter("lang"))
                    assertEquals("https://www.pixiv.net/", req.header("Referer"))
                    jsonResponse(
                        req,
                        """
                        {
                          "error": false,
                          "body": {
                            "urls": {
                              "small": "https://i.pximg.net/c/540x540_70/3003.jpg",
                              "regular": "$regularUrl",
                              "original": "https://i.pximg.net/img-original/3003_p0.png"
                            }
                          }
                        }
                        """.trimIndent()
                    )
                }
                req.url.host == "i.pximg.net" -> {
                    downloadedUrls += req.url.toString()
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
            poolCache = PixivPoolCache(),
            detailUrlCache = detailCache
        )
        val first = client.generateImages(ImageRequest(prompt = "cafe"))
        assertArrayEquals(fakePng, first.first().bytes)
        assertEquals(1, detailCalls)
        assertEquals(listOf(regularUrl), downloadedUrls)

        // Second direct lookup via transport must hit LRU cache without re-fetching detail endpoint.
        val transport = PixivApiTransport(
            proxyBaseUrl = "",
            phpSessId = "",
            httpClient = http,
            detailUrlCache = detailCache
        )
        val cached = transport.resolveBestImageUrl(
            PixivIllustItem(id = "3003", regularUrl = thumbUrl, thumbUrl = thumbUrl)
        )
        assertEquals(regularUrl, cached)
        assertEquals(1, detailCalls)
    }

    @Test
    fun directModeDetailFallbackPrefersOriginalThenSmallThenThumb() = runBlocking {
        val thumb = "https://i.pximg.net/c/250x250_80_a2/4004.jpg"
        val original = "https://i.pximg.net/img-original/4004_p0.png"
        val http = mockHttpClient { req ->
            when (req.url.encodedPath) {
                "/ajax/illust/4004" -> jsonResponse(
                    req,
                    """{ "error": false, "body": { "urls": { "original": "$original" } } }"""
                )
                "/ajax/illust/4005" -> jsonResponse(req, """{ "error": true }""", 500)
                else -> jsonResponse(req, "{}", 404)
            }
        }
        val transport = PixivApiTransport(
            proxyBaseUrl = "",
            phpSessId = "",
            httpClient = http,
            detailUrlCache = PixivDetailUrlCache()
        )
        assertEquals(original, transport.resolveBestImageUrl(PixivIllustItem(id = "4004", thumbUrl = thumb)))
        assertEquals(thumb, transport.resolveBestImageUrl(PixivIllustItem(id = "4005", thumbUrl = thumb)))
    }

    @Test
    fun proxyModeSyncsCookieOncePerProxyAndCookieHash() = runBlocking {
        val cookie = "111222_ProxySyncSecretXYZ"
        var configCalls = 0
        var lastSyncedCookie = ""
        val syncCache = PixivProxyCookieSync()
        val http = mockHttpClient { req ->
            when (req.url.encodedPath) {
                "/config" -> {
                    configCalls++
                    assertEquals("POST", req.method)
                    val obj = AiJson.parseToJsonElement(readRequestBody(req)).jsonObject
                    lastSyncedCookie = obj["phpsessid"]?.jsonPrimitive?.content.orEmpty()
                    jsonResponse(req, """{ "ok": true }""")
                }
                "/account" -> jsonResponse(
                    req,
                    """{ "ok": true, "isLogin": true, "user": { "id": "111222", "name": "Synced" } }"""
                )
                "/search" -> jsonResponse(
                    req,
                    """{ "ok": true, "items": [{ "id": "5001", "tags": ["カフェ"], "urls": { "regular": "https://i.pximg.net/5001.png" } }] }"""
                )
                "/img" -> imageResponse(req, fakePng)
                else -> jsonResponse(req, "{}", 404)
            }
        }
        val client = PixivImageClient(
            proxyBaseUrl = "http://127.0.0.1:8787",
            phpSessId = cookie,
            settings = PixivCompanionSettings(fetchMode = PixivFetchMode.TAG_SEARCH),
            httpClient = http,
            poolCache = PixivPoolCache(),
            proxyCookieSync = syncCache
        )
        assertTrue(client.checkConnection().loggedIn)
        assertEquals(1, configCalls)
        assertEquals(cookie, lastSyncedCookie)

        // Calling generateImages() and checkConnection() again must reuse memoized sync state.
        client.generateImages(ImageRequest(prompt = "cafe"))
        client.checkConnection()
        assertEquals(1, configCalls)
    }

    @Test
    fun proxyModeR18WithoutLocalCookieChecksRemoteAccountLoginState() = runBlocking {
        var searchCalls = 0
        var proxyLoggedIn = false
        val http = mockHttpClient { req ->
            when (req.url.encodedPath) {
                "/account" -> jsonResponse(
                    req,
                    """{ "ok": true, "isLogin": $proxyLoggedIn }"""
                )
                "/search" -> {
                    searchCalls++
                    assertEquals("r18", req.url.queryParameter("mode"))
                    jsonResponse(
                        req,
                        """{ "ok": true, "items": [{ "id": "6001", "tags": ["R-18"], "urls": { "regular": "https://i.pximg.net/6001.png" } }] }"""
                    )
                }
                "/img" -> imageResponse(req, fakePng)
                else -> jsonResponse(req, "{}", 404)
            }
        }
        val client = PixivImageClient(
            proxyBaseUrl = "http://127.0.0.1:8787",
            phpSessId = "",
            settings = PixivCompanionSettings(mode = PixivRatingMode.R18, fetchMode = PixivFetchMode.TAG_SEARCH),
            httpClient = http,
            poolCache = PixivPoolCache(),
            proxyCookieSync = PixivProxyCookieSync()
        )

        // Not logged in on proxy -> strict R-18 rejection, zero /search calls.
        try {
            client.generateImages(ImageRequest(prompt = "girl"))
            fail("Expected R-18 block when proxy is not logged in")
        } catch (e: AiClientException.Unsupported) {
            assertTrue(e.message.orEmpty().contains("R-18"))
            assertTrue(e.message.orEmpty().contains("未降级"))
        }
        assertEquals(0, searchCalls)

        // Logged in on proxy -> allowed through with mode=r18.
        proxyLoggedIn = true
        val images = client.generateImages(ImageRequest(prompt = "girl"))
        assertArrayEquals(fakePng, images.first().bytes)
        assertEquals(1, searchCalls)
    }

    @Test
    fun directCheckConnectionRejectsExpiredCookieWithoutFalsePositiveOrLeak() = runBlocking {
        val expiredCookie = "777888_ExpiredSecretCookie999"
        var userProfileCalled = false
        var authStatus = 401
        val http = mockHttpClient { req ->
            when (req.url.encodedPath) {
                "/ajax/follow_latest/illust" -> {
                    assertEquals("PHPSESSID=$expiredCookie", req.header("Cookie"))
                    if (authStatus == 401) {
                        jsonResponse(req, """{ "error": true, "message": "Invalid $expiredCookie" }""", 401)
                    } else {
                        jsonResponse(req, """{ "error": false, "body": { "page": { "ids": [1] } } }""")
                    }
                }
                "/ajax/user/777888" -> {
                    userProfileCalled = true
                    jsonResponse(req, """{ "error": false, "body": { "userId": "777888", "name": "RealUser" } }""")
                }
                else -> jsonResponse(req, "{}", 404)
            }
        }
        val client = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = expiredCookie,
            settings = PixivCompanionSettings(),
            httpClient = http
        )

        val failed = client.checkConnection()
        assertFalse(failed.ok)
        assertFalse(failed.loggedIn)
        assertFalse(userProfileCalled)
        assertTrue(failed.detail.contains("PHPSESSID"))
        assertTrue(failed.detail.contains("HTTP 401"))
        assertTrue(failed.detail.contains("Invalid"))
        assertFalse(failed.detail.contains(expiredCookie))

        // Once auth passes, profile is fetched and loggedIn becomes true.
        authStatus = 200
        val ok = client.checkConnection()
        assertTrue(ok.ok)
        assertTrue(ok.loggedIn)
        assertTrue(userProfileCalled)
        assertEquals("RealUser", ok.userName)
        assertEquals("777888", ok.userId)
    }

    @Test
    fun tagSearchRelaxesQualityThenTagCountWithoutDowngradingR18OrFilters() = runBlocking {
        val queries = mutableListOf<Pair<String, String>>()
        val pool = PixivPoolCache()
        val http = mockHttpClient { req ->
            when {
                req.url.encodedPath.startsWith("/ajax/search/artworks/") -> {
                    val word = req.url.queryParameter("word").orEmpty()
                    val mode = req.url.queryParameter("mode").orEmpty()
                    queries += word to mode
                    if (queries.size < 4) {
                        // Steps 0..2 return only blocked/AI items so filters reject them.
                        jsonResponse(
                            req,
                            """
                            {
                              "error": false,
                              "body": {
                                "illustManga": {
                                  "data": [
                                    { "id": "blocked1", "aiType": 2, "tags": ["R-18"], "urls": { "regular": "https://i.pximg.net/b1.png" } }
                                  ]
                                }
                              }
                            }
                            """.trimIndent()
                        )
                    } else {
                        jsonResponse(
                            req,
                            """
                            {
                              "error": false,
                              "body": {
                                "illustManga": {
                                  "data": [
                                    { "id": "good1", "aiType": 1, "tags": ["R-18", "カフェ"], "urls": { "regular": "https://i.pximg.net/g1.png" } },
                                    { "id": "good2", "aiType": 1, "tags": ["R-18", "カフェ"], "urls": { "regular": "https://i.pximg.net/g2.png" } }
                                  ]
                                }
                              }
                            }
                            """.trimIndent()
                        )
                    }
                }
                req.url.host == "i.pximg.net" -> imageResponse(req, fakePng)
                else -> jsonResponse(req, "{}", 404)
            }
        }
        val client = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = "123456_ValidCookieForR18",
            settings = PixivCompanionSettings(
                fetchMode = PixivFetchMode.TAG_SEARCH,
                mode = PixivRatingMode.R18,
                qualityBoost = true,
                aiFilter = PixivAiFilter.HIDE_AI
            ),
            httpClient = http,
            poolCache = pool,
            detailUrlCache = PixivDetailUrlCache()
        )
        val first = client.generateImages(ImageRequest(prompt = "cafe rain", nsfw = true))
        assertArrayEquals(fakePng, first.first().bytes)
        assertEquals(4, queries.size)
        // Step 0: full tags + 1000users入り, mode=r18
        assertTrue(queries[0].first.contains("1000users入り"))
        assertEquals("r18", queries[0].second)
        // Step 1: full tags + downgraded 500users入り (quality preserved), STILL mode=r18
        assertTrue(queries[1].first.contains("500users入り"))
        assertFalse(queries[1].first.contains("1000users入り"))
        assertEquals("r18", queries[1].second)
        // Step 2: R-18 + single core tag + STILL 500users入り, STILL mode=r18
        assertTrue(queries[2].first.contains("500users入り"))
        assertTrue(queries[2].first.startsWith("R-18 "))
        assertEquals("r18", queries[2].second)
        assertTrue(queries[2].first.length < queries[1].first.length)
        // Step 3 (final fallback): R-18 + single core tag, quality threshold removed ONLY last, STILL mode=r18
        assertFalse(queries[3].first.contains("users入り"))
        assertTrue(queries[3].first.startsWith("R-18 "))
        assertEquals("r18", queries[3].second)

        // Subsequent redraw hits original cacheKey pool directly without re-searching.
        client.generateImages(ImageRequest(prompt = "cafe rain", nsfw = true))
        assertEquals(4, queries.size)
    }
}
