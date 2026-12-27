package com.mozhi.reader.ai.client

import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivFetchMode
import java.net.URLEncoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pixiv 双模式请求 URL 构造与响应解析（纯逻辑，零网络 I/O）。
 * - 列表接口若缺少 `urls.regular`，将列表 `url` 仅写入 `thumbUrl`，避免把 250×250 裁切缩略图伪装成高清大图。
 */
internal object PixivWireCodec {
    private val CROPPED_THUMB_REGEX = Regex("""/c/\d+x\d+""", RegexOption.IGNORE_CASE)

    fun isCroppedThumbnailUrl(url: String): Boolean =
        url.isNotBlank() && CROPPED_THUMB_REGEX.containsMatchIn(url)

    fun isUsableRegularUrl(url: String): Boolean =
        url.isNotBlank() && !isCroppedThumbnailUrl(url)

    fun buildFetchUrl(
        proxyBase: String,
        isProxyMode: Boolean,
        cleanCookie: String,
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
                "${PixivApiTransport.PIXIV_ORIGIN}/ajax/user/$uid/illusts/bookmarks?tag=&offset=0&limit=48&rest=show&lang=zh"
            }
            PixivFetchMode.DISCOVERY -> if (cleanCookie.isEmpty()) {
                // 游客直连下 /ajax/discovery/artworks 常需登录态，改用公开日榜 JSON 保证可取图。
                buildGuestProbeRankingUrl()
            } else {
                "${PixivApiTransport.PIXIV_ORIGIN}/ajax/discovery/artworks?mode=${enc(modeWire)}&limit=48&lang=zh"
            }
            PixivFetchMode.FOLLOWED_ARTISTS -> {
                if (cleanCookie.isEmpty()) {
                    throw AiClientException.Unsupported("「仅关注画师」需要先配置有效 PHPSESSID")
                }
                "${PixivApiTransport.PIXIV_ORIGIN}/ajax/follow_latest/illust?p=1&mode=${enc(modeWire)}&lang=zh"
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
                "${PixivApiTransport.PIXIV_ORIGIN}/ajax/search/artworks/${encPath(word)}" +
                    "?word=${enc(word)}" +
                    "&order=${enc(settings.order.wireValue)}" +
                    "&mode=${enc(modeWire)}" +
                    "&p=1" +
                    "&s_mode=${enc(settings.searchMode)}" +
                    "&type=all&lang=zh"
            }
        }
    }

    const val GUEST_PROBE_TAG = "風景"

    fun buildGuestProbeSearchUrl(): String =
        "${PixivApiTransport.PIXIV_ORIGIN}/ajax/search/artworks/${encPath(GUEST_PROBE_TAG)}" +
            "?word=${enc(GUEST_PROBE_TAG)}" +
            "&order=date_d" +
            "&mode=safe" +
            "&p=1" +
            "&s_mode=s_tag" +
            "&type=all&lang=zh"

    fun buildGuestProbeRankingUrl(): String =
        "${PixivApiTransport.PIXIV_ORIGIN}/ranking.php?format=json&mode=daily&p=1"

    fun buildIllustDetailUrl(illustId: String): String =
        "${PixivApiTransport.PIXIV_ORIGIN}/ajax/illust/${encPath(illustId.trim())}?lang=zh"

    fun parseItemsResponse(
        body: String,
        proxyShape: Boolean,
        cleanCookie: String
    ): List<PixivIllustItem> {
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
        val payload = root["body"] as? JsonObject
        val array = payload?.let(::findDirectItemsArray) ?: (root["contents"] as? JsonArray) ?: return emptyList()
        return array.mapNotNull(::parseItemObject)
    }

    fun parseDetailImageUrl(body: String): String? {
        val root = runCatching { AiJson.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        if (root["error"]?.jsonPrimitive?.booleanOrNull == true) return null
        val urls = (root["body"] as? JsonObject)?.get("urls") as? JsonObject ?: return null
        val regular = urls["regular"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (isUsableRegularUrl(regular)) return regular
        val original = urls["original"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (original.isNotEmpty()) return original
        val small = urls["small"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (small.isNotEmpty()) return small
        return regular.takeIf(String::isNotEmpty)
    }

    internal fun parseItemObject(element: JsonElement): PixivIllustItem? {
        val obj = element as? JsonObject ?: return null
        val id = (obj["id"] ?: obj["illust_id"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (id.isEmpty()) return null
        val urls = obj["urls"] as? JsonObject
        val fallbackUrl = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val regularUrl = urls?.get("regular")?.jsonPrimitive?.contentOrNull.orEmpty()
        val smallUrl = urls?.get("small")?.jsonPrimitive?.contentOrNull.orEmpty()
        val thumbUrl = urls?.get("thumb")?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { fallbackUrl }
        val tags = (obj["tags"] as? JsonArray)?.mapNotNull { tag ->
            when (tag) {
                is JsonObject -> tag["tag"]?.jsonPrimitive?.contentOrNull
                else -> runCatching { tag.jsonPrimitive.contentOrNull }.getOrNull()
            }?.trim()?.takeIf(String::isNotEmpty)
        }.orEmpty()
        return PixivIllustItem(
            id = id,
            title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            userId = (obj["userId"] ?: obj["user_id"])?.jsonPrimitive?.contentOrNull.orEmpty(),
            userName = (obj["userName"] ?: obj["user_name"])?.jsonPrimitive?.contentOrNull.orEmpty(),
            illustType = (obj["illustType"] ?: obj["illust_type"])?.jsonPrimitive?.intOrNull ?: 0,
            aiType = obj["aiType"]?.jsonPrimitive?.intOrNull ?: 0,
            pageCount = (obj["pageCount"] ?: obj["illust_page_count"])?.jsonPrimitive?.intOrNull ?: 1,
            tags = tags,
            regularUrl = regularUrl,
            smallUrl = smallUrl,
            thumbUrl = thumbUrl
        )
    }

    private fun findDirectItemsArray(body: JsonObject): JsonArray? =
        (body["illustManga"] as? JsonObject)?.get("data") as? JsonArray
            ?: (body["works"] as? JsonArray)
            ?: (body["thumbnails"] as? JsonObject)?.get("illust") as? JsonArray
            ?: (body["illusts"] as? JsonArray)

    fun enc(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
    fun encPath(value: String): String = enc(value)
}
