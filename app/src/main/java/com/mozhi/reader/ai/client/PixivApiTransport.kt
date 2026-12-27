package com.mozhi.reader.ai.client

import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivRatingMode
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Pixiv 双模式 OkHttp 传输层：
 * - 默认直连模式：直连 `https://www.pixiv.net` Web Ajax API（自动附带 `Referer`、`User-Agent`、可选 `PHPSESSID` Cookie），
 *   并在列表仅返回裁切缩略图时按需补查 `/ajax/illust/{id}?lang=zh` 获取高清 `regular` URL（LRU 缓存）。
 * - 可选代理模式：填入独立代理地址时走 `proxy-pixiv` 兼容接口；若本地配置了 `PHPSESSID` 则按 `(proxyBase, hash)` 幂等同步至 `POST /config`。
 * 所有错误文案统一剔除 `PHPSESSID` 原值，绝不泄漏 Cookie。
 */
internal class PixivApiTransport(
    proxyBaseUrl: String,
    private val phpSessId: String,
    private val httpClient: OkHttpClient,
    private val detailUrlCache: PixivDetailUrlCache = PixivDetailUrlCache.shared,
    private val proxyCookieSync: PixivProxyCookieSync = PixivProxyCookieSync.shared
) {
    val proxyBase: String = proxyBaseUrl.trim().trimEnd('/')
    val isProxyMode: Boolean = proxyBase.isNotEmpty()
    private val cleanCookie: String = PixivCompanionSettings.sanitizePhpSessId(phpSessId)

    suspend fun fetchCandidates(
        settings: PixivCompanionSettings,
        plannedQuery: PixivPlannedQuery
    ): List<PixivIllustItem> {
        requireValidProxyBase()
        if (isProxyMode && cleanCookie.isNotEmpty()) {
            ensureProxyCookieSynced()
        }
        val url = buildFetchUrl(settings, plannedQuery)
        val body = executeJsonGet(url, effectiveMode = plannedQuery.effectiveMode)
        return parseItemsResponse(body, isProxyMode)
    }

    /**
     * 解析最清晰的可下载图片 URL：
     * - 代理模式或 `regularUrl` 已是非裁切大图时直接返回；
     * - 直连模式当 `regularUrl` 缺失或为 `/c/250x250` 等裁切缩略图时，查作品详情并 LRU 缓存；
     * - 详情失败时安全回退到 `item.bestImageUrl()`。
     */
    suspend fun resolveBestImageUrl(item: PixivIllustItem): String {
        if (isProxyMode || PixivWireCodec.isUsableRegularUrl(item.regularUrl)) {
            return if (isProxyMode) item.bestImageUrl() else item.regularUrl.trim()
        }
        val illustId = item.id.trim()
        if (illustId.isEmpty()) return item.bestImageUrl()
        detailUrlCache.get(illustId)?.let { return it }
        return try {
            val body = executeJsonGet(
                url = PixivWireCodec.buildIllustDetailUrl(illustId),
                effectiveMode = PixivRatingMode.SAFE
            )
            val resolved = PixivWireCodec.parseDetailImageUrl(body)
            if (!resolved.isNullOrBlank()) {
                detailUrlCache.put(illustId, resolved)
                resolved
            } else {
                item.bestImageUrl()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            item.bestImageUrl()
        }
    }

    suspend fun ensureProxyCookieSynced(): Boolean = withContext(Dispatchers.IO) {
        syncProxyCookieBlocking()
    }

    suspend fun downloadImage(rawUrl: String): ByteArray = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        require(cleanUrl.isNotEmpty()) { "Pixiv 图片地址为空" }
        val targetUrl = if (isProxyMode) {
            val validBase = requireValidProxyBase()
            val encoded = URLEncoder.encode(cleanUrl, Charsets.UTF_8.name())
            val full = "$validBase/img?url=$encoded"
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
                    header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)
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
    ): String = PixivWireCodec.buildFetchUrl(proxyBase, isProxyMode, cleanCookie, settings, plannedQuery)

    internal fun parseItemsResponse(body: String, proxyShape: Boolean): List<PixivIllustItem> =
        PixivWireCodec.parseItemsResponse(body, proxyShape, cleanCookie)

    private fun syncProxyCookieBlocking(): Boolean {
        if (!isProxyMode || cleanCookie.isEmpty()) return false
        val validBase = try { requireValidProxyBase() } catch (_: AiClientException) { return false }
        if (proxyCookieSync.isSynced(validBase, cleanCookie)) return true
        return try {
            val payload = buildJsonObject { put("phpsessid", cleanCookie) }.toString()
            val req = Request.Builder()
                .url("$validBase/config")
                .header("Accept", "application/json")
                .header("User-Agent", DEFAULT_USER_AGENT)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val text = resp.body.string()
                val root = runCatching { AiJson.parseToJsonElement(text).jsonObject }.getOrNull()
                val ok = resp.isSuccessful && root?.get("ok")?.jsonPrimitive?.booleanOrNull != false
                if (ok) {
                    proxyCookieSync.markSynced(validBase, cleanCookie)
                }
                ok
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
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
                        header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)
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
        val validBase = try {
            requireValidProxyBase()
        } catch (error: AiClientException) {
            return PixivConnectionCheckResult(ok = false, mode = "proxy", detail = scrubMessage(error.message.orEmpty()))
        }
        if (cleanCookie.isNotEmpty()) {
            syncProxyCookieBlocking()
        }
        return try {
            val accReq = Request.Builder()
                .url("$validBase/account")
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
                        detail = PixivCompanionSettings.scrubCookieSecret(
                            root["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            cleanCookie
                        )
                    )
                }
                PixivConnectionCheckResult(
                    ok = false,
                    mode = "proxy",
                    detail = formatHttpFailureDetail(resp.code, root, body)
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        return try {
            if (cleanCookie.isEmpty()) {
                return checkDirectGuestConnection()
            }

            // 有 Cookie 时必须调用需要真实登录态的受保护接口验权，避免公开接口误报已登录。
            val authUrl = "$PIXIV_ORIGIN/ajax/follow_latest/illust?p=1&mode=all&lang=zh"
            val authResp = executeRawDirectGet(authUrl, includeCookie = true)
            if (authResp.code in setOf(401, 403)) {
                val reason = extractShortFailureReason(authResp.root, authResp.rawText)
                val suffix = if (reason.isNotBlank()) "：$reason" else ""
                return PixivConnectionCheckResult(
                    ok = false,
                    mode = "direct",
                    loggedIn = false,
                    detail = "PHPSESSID 无效或已过期（HTTP ${authResp.code}）$suffix"
                )
            }
            if (authResp.code !in 200..299 || authResp.root == null) {
                return PixivConnectionCheckResult(
                    ok = false,
                    mode = "direct",
                    loggedIn = false,
                    detail = formatHttpFailureDetail(authResp.code, authResp.root, authResp.rawText)
                )
            }
            if (authResp.root["error"]?.jsonPrimitive?.booleanOrNull == true || authResp.root["body"] !is JsonObject) {
                val scrubbed = extractShortFailureReason(authResp.root, authResp.rawText)
                val detail = if (scrubbed.isNotBlank()) "PHPSESSID 无效或已过期：$scrubbed" else "PHPSESSID 无效或已过期"
                return PixivConnectionCheckResult(ok = false, mode = "direct", loggedIn = false, detail = detail)
            }

            val uid = PixivCompanionSettings.extractUserId(cleanCookie)
            if (uid == null) {
                return PixivConnectionCheckResult(ok = true, mode = "direct", loggedIn = true)
            }
            val profileResult = try {
                executeRawDirectGet("$PIXIV_ORIGIN/ajax/user/$uid?full=0&lang=zh", includeCookie = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            val profileBody = profileResult?.takeIf { res ->
                res.code in 200..299 && res.root?.get("error")?.jsonPrimitive?.booleanOrNull != true
            }?.root?.get("body") as? JsonObject
            val name = profileBody?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            val returnedId = profileBody?.get("userId")?.jsonPrimitive?.contentOrNull ?: uid
            PixivConnectionCheckResult(
                ok = true,
                mode = "direct",
                loggedIn = true,
                userName = name.ifBlank { returnedId },
                userId = returnedId
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            PixivConnectionCheckResult(
                ok = false,
                mode = "direct",
                loggedIn = false,
                detail = scrubMessage(error.message ?: error.javaClass.simpleName)
            )
        }
    }

    private fun checkDirectGuestConnection(): PixivConnectionCheckResult {
        val searchResp = executeRawDirectGet(PixivWireCodec.buildGuestProbeSearchUrl(), includeCookie = false)
        val searchOk = searchResp.code in 200..299 &&
            searchResp.root != null &&
            searchResp.root["error"]?.jsonPrimitive?.booleanOrNull != true
        if (searchOk) {
            return PixivConnectionCheckResult(ok = true, mode = "direct", loggedIn = false)
        }
        val searchDetail = formatHttpFailureDetail(searchResp.code, searchResp.root, searchResp.rawText)

        // 搜索探测异常时兜底检测公开日榜 JSON，避免误判完全不可达。
        val rankingResp = executeRawDirectGet(PixivWireCodec.buildGuestProbeRankingUrl(), includeCookie = false)
        val rankingOk = rankingResp.code in 200..299 &&
            rankingResp.root != null &&
            rankingResp.root["contents"] is JsonArray
        if (rankingOk) {
            return PixivConnectionCheckResult(ok = true, mode = "direct", loggedIn = false)
        }
        val rankingDetail = formatHttpFailureDetail(rankingResp.code, rankingResp.root, rankingResp.rawText)
        val combined = if (rankingDetail != searchDetail) "$searchDetail；榜单：$rankingDetail" else searchDetail
        return PixivConnectionCheckResult(ok = false, mode = "direct", loggedIn = false, detail = combined)
    }

    private data class DirectRawResponse(
        val code: Int,
        val root: JsonObject?,
        val rawText: String
    )

    private fun executeRawDirectGet(url: String, includeCookie: Boolean): DirectRawResponse {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Referer", PIXIV_REFERER)
            .apply {
                if (includeCookie && cleanCookie.isNotEmpty()) {
                    header("Cookie", "PHPSESSID=$cleanCookie")
                }
            }
            .get()
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            val text = resp.body.string()
            val root = runCatching { AiJson.parseToJsonElement(text).jsonObject }.getOrNull()
            DirectRawResponse(resp.code, root, text)
        }
    }

    private fun extractShortFailureReason(root: JsonObject?, rawText: String): String {
        val jsonMsg = root?.get("message")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifBlank { root?.get("error")?.jsonPrimitive?.contentOrNull?.takeUnless { it == "true" || it == "false" }?.trim().orEmpty() }
            .ifBlank { root?.get("reason")?.jsonPrimitive?.contentOrNull?.trim().orEmpty() }
        val candidate = jsonMsg.ifBlank { extractErrorMessage(rawText).orEmpty() }
        return scrubMessage(candidate).take(160)
    }

    private fun formatHttpFailureDetail(code: Int, root: JsonObject?, rawText: String): String {
        val reason = extractShortFailureReason(root, rawText)
        return when {
            reason.isNotBlank() -> scrubMessage("HTTP $code（$reason）")
            code in 200..299 && root == null -> "HTTP $code（返回非 JSON 内容）"
            else -> "HTTP $code"
        }
    }

    private fun requireValidProxyBase(): String {
        if (!isProxyMode) return ""
        val parsed = proxyBase.toHttpUrlOrNull()
            ?: throw AiClientException.Malformed("Pixiv 代理地址格式无效，请填写以 http:// 或 https:// 开头的地址")
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            throw AiClientException.Malformed("Pixiv 代理地址仅支持 http:// 或 https://")
        }
        if (parsed.query != null || parsed.fragment != null || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            throw AiClientException.Malformed("Pixiv 代理地址不应包含账号信息、查询参数或 # 片段")
        }
        return proxyBase
    }

    private fun scrubMessage(message: String): String =
        PixivCompanionSettings.scrubCookieSecret(message, cleanCookie)

    private fun scrubError(error: Throwable): Throwable = when (error) {
        is CancellationException -> error
        is AiClientException.Http -> AiClientException.Http(error.code, error.detail?.let(::scrubMessage))
        is AiClientException.InvalidKey -> AiClientException.InvalidKey(error.code, error.detail?.let(::scrubMessage))
        is AiClientException.Malformed -> AiClientException.Malformed(scrubMessage(error.message.orEmpty().removePrefix("服务响应格式异常：")))
        is AiClientException.Unsupported -> AiClientException.Unsupported(scrubMessage(error.message.orEmpty()))
        is AiClientException.ContentFiltered -> AiClientException.ContentFiltered(error.message?.let(::scrubMessage)?.removePrefix("内容触发上游安全拦截："))
        is AiClientException -> error
        else -> {
            val raw = error.message ?: return error
            val clean = scrubMessage(raw)
            if (clean == raw) error else AiClientException.Malformed(clean)
        }
    }

    companion object {
        const val PIXIV_ORIGIN = "https://www.pixiv.net"
        const val PIXIV_REFERER = "https://www.pixiv.net/"
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val DEFAULT_ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9,ja;q=0.8,en;q=0.7"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
