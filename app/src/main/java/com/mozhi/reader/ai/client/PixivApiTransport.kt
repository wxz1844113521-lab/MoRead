package com.mozhi.reader.ai.client

import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivFetchMode
import com.mozhi.reader.core.media.PixivRatingMode
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Pixiv 双模式 OkHttp 传输层：
 * - 默认直连模式：直连 `https://www.pixiv.net` Web Ajax API（自动附带 `Referer`、`User-Agent`、可选 `PHPSESSID` Cookie）。
 * - 可选代理模式：填入独立代理地址时走 `proxy-pixiv` 兼容接口（`/search`、`/bookmarks`、`/following/latest`、`/discovery`、`/account`、`/health`、`/img?url=`）。
 * 所有错误文案统一剔除 `PHPSESSID` 原值，绝不泄漏 Cookie。
 */
internal class PixivApiTransport(
    proxyBaseUrl: String,
    private val phpSessId: String,
    private val httpClient: OkHttpClient
) {
    val proxyBase: String = proxyBaseUrl.trim().trimEnd('/')
    val isProxyMode: Boolean = proxyBase.isNotEmpty()
    private val cleanCookie: String = phpSessId.trim()

    suspend fun fetchCandidates(
        settings: PixivCompanionSettings,
        plannedQuery: PixivPlannedQuery
    ): List<PixivIllustItem> {
        val url = buildFetchUrl(settings, plannedQuery)
        val body = executeJsonGet(url, effectiveMode = plannedQuery.effectiveMode)
        return parseItemsResponse(body, isProxyMode)
    }

    suspend fun downloadImage(rawUrl: String): ByteArray = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        require(cleanUrl.isNotEmpty()) { "Pixiv 图片地址为空" }
        val targetUrl = if (isProxyMode) {
            val encoded = URLEncoder.encode(cleanUrl, Charsets.UTF_8.name())
            val full = "$proxyBase/img?url=$encoded"
            full.toHttpUrlOrNull() ?: throw AiClientException.Malformed("Pixiv 代理图片地址无效")
        } else {
            ImageClientSupport.requireSafeUrl(cleanUrl)
        }
        val request = Request.Builder()
            .url(targetUrl)
            .header("Accept", "image/*")
            .header("User-Agent", DEFAULT_USER_AGENT)
            .apply {
                if (!isProxyMode) {
                    header("Referer", PIXIV_REFERER)
                }
            }
            .get()
            .build()
        val response = try {
            httpClient.newCall(request).execute()
        } catch (error: Throwable) {
            throw scrubError(mapTransportError(error))
        }
        response.use { resp ->
            if (!resp.isSuccessful) {
                throw scrubError(httpError(resp.code, "下载 Pixiv 图片失败（HTTP ${resp.code}）"))
            }
            val declared = resp.body.contentLength()
            require(declared < 0 || declared <= ImageClientSupport.MAX_IMAGE_BYTES) {
                "Pixiv 图片超过 30 MB，已取消保存"
            }
            val bytes = resp.body.byteStream().use(ImageClientSupport::readLimited)
            if (bytes.isEmpty()) throw AiClientException.Empty()
            require(ImageClientSupport.looksLikeImage(bytes)) {
                "Pixiv 返回的内容不是可识别的图片"
            }
            bytes
        }
    }

    suspend fun checkConnection(): PixivConnectionCheckResult = withContext(Dispatchers.IO) {
        if (isProxyMode) {
            checkProxyConnection()
        } else {
            checkDirectConnection()
        }
    }

    internal fun buildFetchUrl(
        settings: PixivCompanionSettings,
        plannedQuery: PixivPlannedQuery
    ): String {
        val modeWire = plannedQuery.effectiveMode.wireValue
        if (isProxyMode) {
            return when (settings.fetchMode) {
                PixivFetchMode.BOOKMARKS ->
                    "$proxyBase/bookmarks?tag=&mode=${enc(modeWire)}&p=1"
                PixivFetchMode.DISCOVERY ->
                    "$proxyBase/discovery?mode=${enc(modeWire)}&limit=48"
                PixivFetchMode.FOLLOWED_ARTISTS ->
                    "$proxyBase/following/latest?mode=${enc(modeWire)}&p=1"
                PixivFetchMode.TAG_SEARCH -> {
                    val qualityFlag = if (settings.qualityBoost) "1" else "0"
                    "$proxyBase/search?word=${enc(plannedQuery.searchWord)}" +
                        "&mode=${enc(modeWire)}" +
                        "&order=${enc(settings.order.wireValue)}" +
                        "&s_mode=${enc(settings.searchMode)}" +
                        "&quality=$qualityFlag" +
                        "&quality_tag=${enc(settings.qualityThreshold)}" +
                        "&p=1"
                }
            }
        }
        return when (settings.fetchMode) {
            PixivFetchMode.BOOKMARKS -> {
                val uid = PixivCompanionSettings.extractUserId(cleanCookie)
                    ?: throw AiClientException.Unsupported(
                        "「仅我的收藏」需要配置包含数字 UID 的有效 PHPSESSID（格式：UID_随机串）"
                    )
                "$PIXIV_ORIGIN/ajax/user/$uid/illusts/bookmarks?tag=&offset=0&limit=48&rest=show&lang=zh"
            }
            PixivFetchMode.DISCOVERY ->
                "$PIXIV_ORIGIN/ajax/discovery/artworks?mode=${enc(modeWire)}&limit=48&lang=zh"
            PixivFetchMode.FOLLOWED_ARTISTS -> {
                if (cleanCookie.isEmpty()) {
                    throw AiClientException.Unsupported("「仅关注画师」需要先配置有效 PHPSESSID")
                }
                "$PIXIV_ORIGIN/ajax/follow_latest/illust?p=1&mode=${enc(modeWire)}&lang=zh"
            }
            PixivFetchMode.TAG_SEARCH -> {
                val word = if (settings.qualityBoost && settings.qualityThreshold.isNotBlank() &&
                    settings.searchMode != "s_tag_full" &&
                    "users入り" !in plannedQuery.searchWord
                ) {
                    "${plannedQuery.searchWord} ${settings.qualityThreshold}".trim()
                } else {
                    plannedQuery.searchWord
                }
                "$PIXIV_ORIGIN/ajax/search/artworks/${encPath(word)}" +
                    "?word=${enc(word)}" +
                    "&order=${enc(settings.order.wireValue)}" +
                    "&mode=${enc(modeWire)}" +
                    "&p=1" +
                    "&s_mode=${enc(settings.searchMode)}" +
                    "&type=all&lang=zh"
            }
        }
    }

    private suspend fun executeJsonGet(url: String, effectiveMode: PixivRatingMode): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", DEFAULT_USER_AGENT)
                .apply {
                    if (!isProxyMode) {
                        header("Referer", PIXIV_REFERER)
                        if (cleanCookie.isNotEmpty()) {
                            header("Cookie", "PHPSESSID=$cleanCookie")
                        }
                    }
                }
                .get()
                .build()
            val response = try {
                httpClient.newCall(request).execute()
            } catch (error: Throwable) {
                throw scrubError(mapTransportError(error))
            }
            response.use { resp ->
                val text = resp.body.string()
                if (!resp.isSuccessful) {
                    if (effectiveMode == PixivRatingMode.R18 && resp.code in setOf(401, 403)) {
                        throw AiClientException.Unsupported(
                            "R-18 检索需要有效的 Pixiv 登录态（PHPSESSID 已失效或无权限），已停止请求且未降级为全年龄"
                        )
                    }
                    val detail = PixivCompanionSettings.scrubCookieSecret(
                        extractErrorMessage(text) ?: "HTTP ${resp.code}",
                        cleanCookie
                    )
                    throw scrubError(httpError(resp.code, "Pixiv 请求失败：$detail"))
                }
                text
            }
        }

    private fun checkProxyConnection(): PixivConnectionCheckResult {
        return try {
            val accReq = Request.Builder()
                .url("$proxyBase/account")
                .header("Accept", "application/json")
                .header("User-Agent", DEFAULT_USER_AGENT)
                .get()
                .build()
            httpClient.newCall(accReq).execute().use { resp ->
                val body = resp.body.string()
                val root = runCatching { AiJson.parseToJsonElement(body).jsonObject }.getOrNull()
                if (resp.isSuccessful && root != null && root["ok"]?.jsonPrimitive?.booleanOrNull != false) {
                    val loggedIn = root["isLogin"]?.jsonPrimitive?.booleanOrNull == true
                    val userObj = root["user"] as? JsonObject
                    return PixivConnectionCheckResult(
                        ok = true,
                        mode = "proxy",
                        loggedIn = loggedIn,
                        userName = userObj?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty(),
                        userId = userObj?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty(),
                        detail = root["reason"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    )
                }
                PixivConnectionCheckResult(
                    ok = false,
                    mode = "proxy",
                    detail = PixivCompanionSettings.scrubCookieSecret("HTTP ${resp.code}", cleanCookie)
                )
            }
        } catch (error: Throwable) {
            PixivConnectionCheckResult(
                ok = false,
                mode = "proxy",
                detail = PixivCompanionSettings.scrubCookieSecret(
                    error.message ?: error.javaClass.simpleName,
                    cleanCookie
                )
            )
        }
    }

    private fun checkDirectConnection(): PixivConnectionCheckResult {
        val uid = PixivCompanionSettings.extractUserId(cleanCookie)
        val url = if (uid != null) {
            "$PIXIV_ORIGIN/ajax/user/$uid?full=0&lang=zh"
        } else {
            "$PIXIV_ORIGIN/ajax/top/illust?mode=all&lang=zh"
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Referer", PIXIV_REFERER)
                .apply {
                    if (cleanCookie.isNotEmpty()) header("Cookie", "PHPSESSID=$cleanCookie")
                }
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val text = resp.body.string()
                val root = runCatching { AiJson.parseToJsonElement(text).jsonObject }.getOrNull()
                if (!resp.isSuccessful || root == null) {
                    return PixivConnectionCheckResult(
                        ok = false,
                        mode = "direct",
                        detail = "HTTP ${resp.code}"
                    )
                }
                val hasError = root["error"]?.jsonPrimitive?.booleanOrNull == true
                if (hasError) {
                    val msg = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    return PixivConnectionCheckResult(
                        ok = false,
                        mode = "direct",
                        detail = PixivCompanionSettings.scrubCookieSecret(msg, cleanCookie)
                    )
                }
                val body = root["body"] as? JsonObject
                if (uid != null && body != null) {
                    val name = body["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val returnedId = body["userId"]?.jsonPrimitive?.contentOrNull ?: uid
                    PixivConnectionCheckResult(
                        ok = true,
                        mode = "direct",
                        loggedIn = cleanCookie.isNotEmpty(),
                        userName = name,
                        userId = returnedId
                    )
                } else {
                    PixivConnectionCheckResult(ok = true, mode = "direct", loggedIn = false)
                }
            }
        } catch (error: Throwable) {
            PixivConnectionCheckResult(
                ok = false,
                mode = "direct",
                detail = PixivCompanionSettings.scrubCookieSecret(
                    error.message ?: error.javaClass.simpleName,
                    cleanCookie
                )
            )
        }
    }

    internal fun parseItemsResponse(body: String, proxyShape: Boolean): List<PixivIllustItem> {
        val root = runCatching { AiJson.parseToJsonElement(body).jsonObject }.getOrElse {
            throw AiClientException.Malformed("无法解析 Pixiv 响应")
        }
        if (proxyShape) {
            if (root["ok"]?.jsonPrimitive?.booleanOrNull == false) {
                val msg = root["error"]?.jsonPrimitive?.contentOrNull ?: "Pixiv 代理返回错误"
                throw AiClientException.Malformed(PixivCompanionSettings.scrubCookieSecret(msg, cleanCookie))
            }
            val items = root["items"] as? JsonArray ?: return emptyList()
            return items.mapNotNull(::parseItemObject)
        }
        if (root["error"]?.jsonPrimitive?.booleanOrNull == true) {
            val msg = root["message"]?.jsonPrimitive?.contentOrNull ?: "Pixiv 接口返回错误"
            throw AiClientException.Malformed(PixivCompanionSettings.scrubCookieSecret(msg, cleanCookie))
        }
        val payload = root["body"] as? JsonObject ?: return emptyList()
        val array = findDirectItemsArray(payload) ?: return emptyList()
        return array.mapNotNull(::parseItemObject)
    }

    private fun findDirectItemsArray(body: JsonObject): JsonArray? =
        (body["illustManga"] as? JsonObject)?.get("data") as? JsonArray
            ?: (body["works"] as? JsonArray)
            ?: (body["thumbnails"] as? JsonObject)?.get("illust") as? JsonArray
            ?: (body["illusts"] as? JsonArray)

    private fun parseItemObject(element: JsonElement): PixivIllustItem? {
        val obj = element as? JsonObject ?: return null
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (id.isEmpty()) return null
        val urls = obj["urls"] as? JsonObject
        val fallbackUrl = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val tags = (obj["tags"] as? JsonArray)?.mapNotNull { tag ->
            when (tag) {
                is JsonObject -> tag["tag"]?.jsonPrimitive?.contentOrNull
                else -> runCatching { tag.jsonPrimitive.contentOrNull }.getOrNull()
            }?.trim()?.takeIf(String::isNotEmpty)
        }.orEmpty()
        return PixivIllustItem(
            id = id,
            title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            userId = obj["userId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            userName = obj["userName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            illustType = obj["illustType"]?.jsonPrimitive?.intOrNull ?: 0,
            aiType = obj["aiType"]?.jsonPrimitive?.intOrNull ?: 0,
            pageCount = obj["pageCount"]?.jsonPrimitive?.intOrNull ?: 1,
            tags = tags,
            regularUrl = urls?.get("regular")?.jsonPrimitive?.contentOrNull ?: fallbackUrl,
            smallUrl = urls?.get("small")?.jsonPrimitive?.contentOrNull ?: fallbackUrl,
            thumbUrl = urls?.get("thumb")?.jsonPrimitive?.contentOrNull ?: fallbackUrl
        )
    }

    private fun scrubError(error: Throwable): Throwable = when (error) {
        is AiClientException.Http -> AiClientException.Http(
            error.code,
            error.detail?.let { PixivCompanionSettings.scrubCookieSecret(it, cleanCookie) }
        )
        is AiClientException.Malformed -> AiClientException.Malformed(
            PixivCompanionSettings.scrubCookieSecret(error.message.orEmpty(), cleanCookie)
        )
        else -> error
    }

    private fun enc(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
    private fun encPath(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    companion object {
        const val PIXIV_ORIGIN = "https://www.pixiv.net"
        const val PIXIV_REFERER = "https://www.pixiv.net/"
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
