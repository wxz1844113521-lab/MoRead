package com.mozhi.reader.ai.client

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.abs

/**
 * Shared parsing and parameter-mapping helpers for non-NovelAI image clients.
 * Extracted to keep existing client files well under repository line-count limits.
 */
internal object OpenAiImageResponseSupport {
    private const val MAX_IMAGE_BYTES = 30 * 1024 * 1024
    private const val MAX_IMAGE_BASE64_CHARS = MAX_IMAGE_BYTES * 4 / 3 + 8

    fun parseOpenAiImageResponse(body: String): List<GeneratedImage> {
        val root = runCatching { AiJson.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: throw AiClientException.Malformed("无法解析生图响应")
        val data = root["data"] as? JsonArray
        val images = data.orEmpty().mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val mediaType = (obj["media_type"] as? JsonPrimitive)?.contentOrNull
            val encoded = (obj["b64_json"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val url = (obj["url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            when {
                encoded.isNotEmpty() -> decodeBase64OrDataUri(encoded, mediaType)
                url.startsWith("data:", ignoreCase = true) -> decodeBase64OrDataUri(url, mediaType)
                url.isNotEmpty() -> GeneratedImage(bytes = null, url = url, mediaType = mediaType)
                else -> null
            }
        }
        if (images.isNotEmpty()) return images
        extractErrorMessage(body)?.takeIf { data == null }?.let { message ->
            throw AiClientException.Malformed(message)
        }
        throw AiClientException.Empty()
    }

    fun decodeBase64OrDataUri(raw: String, fallbackMediaType: String? = null): GeneratedImage? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        var mediaType = fallbackMediaType
        var payload = trimmed
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            val comma = trimmed.indexOf(',')
            if (comma <= 5) return null
            val header = trimmed.substring(5, comma)
            mediaType = header.substringBefore(';').trim().ifBlank { fallbackMediaType ?: "image/png" }
            payload = trimmed.substring(comma + 1)
        }
        val clean = payload.filterNot(Char::isWhitespace)
        if (clean.isEmpty()) return null
        require(clean.length <= MAX_IMAGE_BASE64_CHARS) { "生成图片超过 30 MB，已取消保存" }
        val bytes = runCatching { Base64.getDecoder().decode(clean) }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        require(bytes.size <= MAX_IMAGE_BYTES) { "生成图片超过 30 MB，已取消保存" }
        return GeneratedImage(bytes = bytes, url = null, mediaType = mediaType)
    }

    fun referenceFilename(index: Int, mediaType: String): String {
        val ext = when (mediaType.substringBefore(';').trim().lowercase()) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "png"
        }
        return "reference-${index + 1}.$ext"
    }

    /** Parses WxH / W*H / W×H size strings into positive pixel pairs. */
    fun parsePixelSize(raw: String?): Pair<Int, Int>? {
        val clean = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val parts = clean.lowercase().split('x', '×', '*')
        if (parts.size != 2) return null
        val width = parts[0].trim().toIntOrNull() ?: return null
        val height = parts[1].trim().toIntOrNull() ?: return null
        return if (width > 0 && height > 0) width to height else null
    }

    /** Maps a pixel size onto the closest aspect-ratio token supported by Gemini / Grok. */
    fun nearestAspectRatio(size: String?, supported: List<Pair<String, Double>>): String? {
        val (width, height) = parsePixelSize(size) ?: return null
        val target = width.toDouble() / height.toDouble()
        return supported.minByOrNull { (_, ratio) -> abs(target - ratio) }?.first
    }

    /** Parses HTTP `Retry-After` header (delta seconds or HTTP-date) into positive seconds. */
    fun parseRetryAfterSeconds(header: String?, nowEpochMillis: Long = System.currentTimeMillis()): Long? {
        val clean = header?.trim()?.takeIf(String::isNotEmpty) ?: return null
        clean.toLongOrNull()?.let { seconds ->
            return seconds.takeIf { it > 0L }
        }
        val dateMillis = runCatching {
            ZonedDateTime.parse(clean, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrNull() ?: return null
        val deltaMs = dateMillis - nowEpochMillis
        return if (deltaMs > 0L) (deltaMs + 999L) / 1_000L else null
    }

    fun JsonElement?.asJsonObjectOrNull(): JsonObject? = this as? JsonObject
    fun JsonElement?.asJsonArrayOrNull(): JsonArray? = this as? JsonArray
    fun JsonElement?.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

    val GEMINI_ASPECT_RATIOS: List<Pair<String, Double>> = listOf(
        "1:1" to 1.0,
        "2:3" to 2.0 / 3.0,
        "3:2" to 3.0 / 2.0,
        "3:4" to 3.0 / 4.0,
        "4:3" to 4.0 / 3.0,
        "4:5" to 4.0 / 5.0,
        "5:4" to 5.0 / 4.0,
        "9:16" to 9.0 / 16.0,
        "16:9" to 16.0 / 9.0,
        "21:9" to 21.0 / 9.0
    )

    val GROK_ASPECT_RATIOS: List<Pair<String, Double>> = listOf(
        "1:1" to 1.0,
        "2:3" to 2.0 / 3.0,
        "3:2" to 3.0 / 2.0,
        "3:4" to 3.0 / 4.0,
        "4:3" to 4.0 / 3.0,
        "9:16" to 9.0 / 16.0,
        "16:9" to 16.0 / 9.0
    )
}
