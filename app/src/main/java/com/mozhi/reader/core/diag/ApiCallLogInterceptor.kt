package com.mozhi.reader.core.diag

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okio.Buffer

/**
 * 挂在共享 OkHttpClient 上的应用级拦截器，覆盖全部 AI 请求（四方言聊天、embedding、
 * TTS/生图、模型目录、测连）。开关关闭时零开销直通。
 *
 * 流式（SSE）响应只记状态与到响应头的耗时，绝不读流；非流式文本响应用 peekBody
 * 取有限预览，不消耗原响应。请求体快照跳过一次性/双工体。
 */
@Singleton
class ApiCallLogInterceptor @Inject constructor(
    private val store: ApiCallLogStore
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        // The internal purpose header must never reach the remote endpoint, even when logging is off.
        val (request, headerPurpose) = stripPurposeHeader(chain.request())
        if (!store.recordingEnabled || request.tag(SkipApiCallLogging::class.java) != null) {
            return chain.proceed(request)
        }

        val startedAt = System.currentTimeMillis()
        val startNanos = System.nanoTime()
        val rawUrl = request.url.toString()
        val url = redactSensitiveQuery(rawUrl)
        val (requestPreview, requestBytes) = requestSnapshot(request)
        val purpose = resolveApiCallPurpose(headerPurpose, rawUrl, requestPreview, requestBytes)

        val response = try {
            chain.proceed(request)
        } catch (error: IOException) {
            store.record(
                ApiCallLogEntry(
                    timestamp = startedAt,
                    method = request.method,
                    url = url,
                    status = 0,
                    durationMs = elapsedMs(startNanos),
                    requestBytes = requestBytes,
                    requestPreview = requestPreview,
                    error = describe(error),
                    purpose = purpose
                )
            )
            throw error
        }

        val contentType = response.body?.contentType()?.toString()
            ?: response.header("Content-Type")
        val streaming = contentType.orEmpty().contains("event-stream", ignoreCase = true)
        val responsePreview = when {
            streaming -> null
            isTextLike(contentType) -> runCatching {
                clipPreview(response.peekBody(RESPONSE_PEEK_BYTES).string(), PREVIEW_CHARS)
            }.getOrNull()
            else -> null
        }
        store.record(
            ApiCallLogEntry(
                timestamp = startedAt,
                method = request.method,
                url = url,
                status = response.code,
                durationMs = elapsedMs(startNanos),
                streaming = streaming,
                requestBytes = requestBytes,
                requestPreview = requestPreview,
                responseType = contentType,
                responsePreview = responsePreview,
                purpose = purpose
            )
        )
        return response
    }

    private fun requestSnapshot(request: Request): Pair<String?, Long> {
        val body = request.body ?: return null to 0L
        val declared = try {
            body.contentLength()
        } catch (_: Exception) {
            -1L
        }
        if (body.isDuplex() || body.isOneShot()) return "（一次性请求体，未记录）" to declared
        if (!isTextLike(body.contentType()?.toString())) return "（二进制请求体，未记录）" to declared
        if (declared < 0L || declared > MAX_SNAPSHOT_BODY_BYTES) {
            return "（请求体过大，未记录）" to declared
        }
        return try {
            val buffer = Buffer()
            body.writeTo(buffer)
            val size = buffer.size
            val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            val text = buffer.readString(minOf(size, REQUEST_PEEK_BYTES), charset)
            val preview = if (size > REQUEST_PEEK_BYTES) {
                text + "\n…（已截断，请求体共 $size 字节）"
            } else {
                text
            }
            preview to size
        } catch (_: Exception) {
            null to declared
        }
    }

    private fun isTextLike(contentType: String?): Boolean {
        val type = contentType?.lowercase() ?: return false
        return "json" in type || type.startsWith("text") || "xml" in type || "urlencoded" in type
    }

    private fun describe(error: IOException): String {
        val name = error.javaClass.simpleName
        val message = error.message?.takeIf { it.isNotBlank() }
        return if (message == null) name else "$name：$message"
    }

    private fun elapsedMs(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000

    private companion object {
        const val REQUEST_PEEK_BYTES = 2048L
        const val MAX_SNAPSHOT_BODY_BYTES = 1024L * 1024L
        const val RESPONSE_PEEK_BYTES = 8192L
        const val PREVIEW_CHARS = 4000
    }
}


/** 标记不应进入诊断日志的请求（备份、媒体等大体积流式传输）。 */
object SkipApiCallLogging

/** 应用内自定义用途头；拦截器读取后立即移除，绝不外发到远端。 */
const val API_CALL_PURPOSE_HEADER = "X-MoRead-Purpose"

/** 移除内部用途头并返回（净化后的请求, 规范化后的用途标签）。 */
internal fun stripPurposeHeader(request: Request): Pair<Request, String?> {
    val raw = request.header(API_CALL_PURPOSE_HEADER) ?: return request to null
    val outbound = request.newBuilder().removeHeader(API_CALL_PURPOSE_HEADER).build()
    return outbound to decodePurposeHeaderValue(raw)
}

/** 请求头只允许 ASCII：支持英文用途 token 或 URL 编码后的中文标签。 */
internal fun decodePurposeHeaderValue(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    PURPOSE_HEADER_TOKENS[trimmed.lowercase()]?.let { return it }
    val decoded = runCatching { java.net.URLDecoder.decode(trimmed, "UTF-8") }.getOrDefault(trimmed).trim()
    return decoded.takeIf { it.isNotEmpty() }
}

private val PURPOSE_HEADER_TOKENS = mapOf(
    "image" to "生图", "image_generation" to "生图", "gen" to "生图",
    "planning" to "整章规划", "chapter_planning" to "整章规划", "director" to "整章规划",
    "chat" to "对话/分析", "analysis" to "对话/分析", "chat_analysis" to "对话/分析",
    "embedding" to "向量", "speech" to "语音", "tts" to "语音"
)

internal fun resolveApiCallPurpose(headerPurpose: String?, url: String, requestPreview: String?,
    requestBytes: Long = -1L): String = headerPurpose?.trim()?.takeIf { it.isNotEmpty() }
    ?: inferApiCallPurpose(url, requestPreview, requestBytes)

/** Conservative purpose inference from endpoint path and request-body shape (never throws). */
internal fun inferApiCallPurpose(url: String, requestPreview: String?, requestBytes: Long = -1L): String {
    val path = url.toHttpUrlOrNull()?.encodedPath?.lowercase() ?: url.substringBefore('?').lowercase()
    when {
        "/images/generations" in path || "/ai/generate-image" in path ||
            "/ai/encode-vibe" in path || path.endsWith("/images") -> return "生图"
        "/embeddings" in path -> return "向量"
        path.contains("/audio/speech") || path.contains("/audio/") || path.contains("/tts") -> return "语音"
    }
    val chatEndpoint = "/chat/completions" in path || "/completions" in path || "/messages" in path ||
        "/responses" in path || ":generatecontent" in path || ":streamgeneratecontent" in path
    val body = requestPreview.orEmpty()
    if (chatEndpoint || body.startsWith("{")) {
        val lower = body.lowercase()
        if (PLANNING_BODY_MARKERS.any { it in lower }) return "整章规划"
        if (chatEndpoint) return "对话/分析"
    }
    if (requestBytes >= LARGE_PLANNING_BODY_BYTES) {
        val lower = body.lowercase()
        if (PLANNING_BODY_MARKERS.any { it in lower }) return "整章规划"
    }
    return ""
}

private const val LARGE_PLANNING_BODY_BYTES = 6_000L
private val PLANNING_BODY_MARKERS = listOf(
    "\"images\":", "storyboard", "title_styled", "scene_composition",
    "\"paragraphs\":", "\"shots\":", "<images>", "分镜", "选景"
)
