package com.mozhi.reader.ai.client

import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Fish 音色库（`/model`）读取。Fish 的音色 ID 就是模型 `_id`，合成时作为 `reference_id` 使用，
 * 所以这里导入的条目可以直接进本地音色库，点句朗读与有声书选角都能复用。
 */
internal class FishVoiceCatalogClient(
    baseUrl: String,
    private val apiKey: String,
    private val httpClient: OkHttpClient
) {
    /**
     * 合成走 `{base}/tts`（base 通常以 `/v1` 结尾），而音色库在服务根路径 `/model`，
     * 所以这里要去掉末尾的版本段，否则会请求到 `/v1/model` 并返回 404。
     */
    private val base = baseUrl.trim().trimEnd('/').removeSuffix("/v1").trimEnd('/')

    suspend fun listVoices(
        query: String = "",
        language: String = "zh",
        maxPages: Int = 4
    ): List<TtsVoiceEntity> {
        val voices = linkedMapOf<String, TtsVoiceEntity>()
        var page = 1
        while (page <= maxPages) {
            val url = "$base/model".toHttpUrl().newBuilder()
                .addQueryParameter("page_size", PAGE_SIZE.toString())
                .addQueryParameter("page_number", page.toString())
                .apply {
                    if (query.isNotBlank()) addQueryParameter("title", query.trim())
                    if (language.isNotBlank()) addQueryParameter("language", language)
                }
                .build()
            val response = requestJson(Request.Builder().url(url).header("Authorization", "Bearer $apiKey").get().build())
            response.array("items").mapNotNull { it as? JsonObject }.forEach { item ->
                val id = item.string("_id")
                if (id.isBlank()) return@forEach
                voices[id] = TtsVoiceEntity(
                    voiceId = id,
                    displayName = item.string("title").ifBlank { id },
                    tags = (listOf("Fish") + item.strings("tags") + item.strings("languages"))
                        .filter(String::isNotBlank).distinct().joinToString(","),
                    gender = when {
                        item.strings("tags").any { it == "female" } -> "FEMALE"
                        item.strings("tags").any { it == "male" } -> "MALE"
                        else -> "UNSPECIFIED"
                    },
                    providerHint = "FISH_AUDIO",
                    extraJson = item.string("description").takeIf(String::isNotBlank)
                        ?.let { """{"description":${JsonPrimitive(it)}}""" }.orEmpty()
                )
            }
            if (response.boolean("has_more").not()) break
            page++
        }
        return voices.values.toList()
    }

    private suspend fun requestJson(request: Request): JsonObject = withContext(Dispatchers.IO) {
        val call = httpClient.newCall(request)
        val response = try {
            suspendCancellableCoroutine<Response> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(mapTransportError(e))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        continuation.resume(response) { _, value, _ -> value.close() }
                    }
                })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
        response.use {
            if (!it.isSuccessful) throw httpError(
                it.code,
                extractErrorMessage(it.peekBody(8192).string())?.replace(apiKey, "[redacted]")
            )
            require(it.body.contentLength() <= MAX_JSON_BYTES) { "Fish 音色列表响应过大" }
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            it.body.byteStream().use { input ->
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_JSON_BYTES) { "Fish 音色列表响应过大" }
                    output.write(buffer, 0, count)
                }
            }
            val parsed = runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(output.toString(Charsets.UTF_8))
            }.getOrNull() as? JsonObject
            parsed ?: throw AiClientException.Malformed("Fish 音色列表不是有效 JSON")
        }
    }

    private fun JsonObject.array(key: String): JsonArray =
        runCatching { get(key)?.jsonArray }.getOrNull() ?: JsonArray(emptyList())

    private fun JsonObject.strings(key: String): List<String> =
        array(key).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    private fun JsonObject.string(key: String): String =
        runCatching { get(key)?.jsonPrimitive?.contentOrNull }.getOrNull() ?: ""

    private fun JsonObject.boolean(key: String): Boolean =
        runCatching { get(key)?.jsonPrimitive?.contentOrNull?.toBoolean() }.getOrNull() ?: false

    private companion object {
        const val PAGE_SIZE = 50
        const val MAX_JSON_BYTES = 8 * 1024 * 1024
    }
}
