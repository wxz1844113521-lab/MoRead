package com.mozhi.reader.ai.client

import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** 各生图后端共用的体积上限、base64 解码与 URL 取图。 */
internal object ImageClientSupport {
    const val MAX_IMAGE_BYTES = 30 * 1024 * 1024
    const val MAX_BASE64_CHARS = MAX_IMAGE_BYTES * 4 / 3 + 8
    private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "::1", "10.0.2.2")

    fun decodeImage(encoded: String, mediaType: String? = null): GeneratedImage {
        val trimmed = encoded.trim()
        var type = mediaType
        var payload = trimmed
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            val comma = trimmed.indexOf(',')
            require(comma > 5) { "生图服务返回了无效的图片数据" }
            type = trimmed.substring(5, comma).substringBefore(';').ifBlank { "image/png" }
            payload = trimmed.substring(comma + 1)
        }
        val clean = payload.filterNot(Char::isWhitespace)
        require(clean.length <= MAX_BASE64_CHARS) { "生成图片超过 30 MB，已取消保存" }
        val bytes = runCatching { Base64.getDecoder().decode(clean) }
            .getOrElse { throw AiClientException.Malformed("生图服务返回了无效的 base64 图片") }
        if (bytes.isEmpty()) throw AiClientException.Empty()
        require(bytes.size <= MAX_IMAGE_BYTES) { "生成图片超过 30 MB，已取消保存" }
        return GeneratedImage(bytes, null, type ?: sniffMediaType(bytes))
    }

    fun sniffMediaType(bytes: ByteArray): String = when {
        bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size >= 12 && bytes.copyOfRange(8, 12).decodeToString() == "WEBP" -> "image/webp"
        else -> "image/png"
    }

    fun looksLikeImage(bytes: ByteArray): Boolean {
        val png = bytes.size >= 4 && bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val jpeg = bytes.size >= 3 && bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        val gif = bytes.size >= 6 && bytes.copyOfRange(0, 6).decodeToString() in setOf("GIF87a", "GIF89a")
        val webp = bytes.size >= 12 && bytes.copyOfRange(0, 4).decodeToString() == "RIFF" &&
            bytes.copyOfRange(8, 12).decodeToString() == "WEBP"
        val bmp = bytes.size >= 2 && bytes[0] == 0x42.toByte() && bytes[1] == 0x4D.toByte()
        return png || jpeg || gif || webp || bmp
    }

    fun requireSafeUrl(raw: String): okhttp3.HttpUrl {
        val url = raw.trim().toHttpUrlOrNull()
            ?: throw AiClientException.Malformed("生图服务返回了无效的图片地址")
        val isLocalHttp = url.scheme == "http" && url.host in LOCAL_HOSTS
        require(url.isHttps || isLocalHttp) { "生图服务返回了不安全的图片地址" }
        return url
    }

    /** 统一的生图失败分类入口，供各生图客户端/下载路径复用同一套重试与提示策略。 */
    fun classifyFailure(throwable: Throwable?, httpStatus: Int? = null): ClassifiedImageError =
        ImageGenerationErrorClassifier.classify(throwable, httpStatus)

    fun classifyHttpFailure(httpStatus: Int): ClassifiedImageError =
        ImageGenerationErrorClassifier.classifyHttpStatus(httpStatus)

    /** 受控指数退避重试；可注入 delayFn 便于零耗时单元测试。 */
    suspend fun <T> executeWithControlledRetry(
        maxRetries: Int = ImageGenerationErrorClassifier.DEFAULT_MAX_RETRIES,
        delayFn: (suspend (Long) -> Unit)? = null,
        block: suspend () -> T
    ): T = ImageGenerationErrorClassifier.executeWithPolicy(maxRetries, delayFn, block)

    /**
     * 下载生成图片并在可安全重发的失败（429/5xx、连接建立前失败）上做受控退避。
     * 保持既有 [download] 行为不变，由需要自动重试的调用方显式选用。
     */
    suspend fun downloadWithPolicy(
        client: OkHttpClient,
        url: okhttp3.HttpUrl,
        authHeader: String? = null,
        maxRetries: Int = ImageGenerationErrorClassifier.DEFAULT_MAX_RETRIES,
        delayFn: (suspend (Long) -> Unit)? = null
    ): ByteArray = executeWithControlledRetry(maxRetries, delayFn) {
        download(client, url, authHeader)
    }

    suspend fun download(
        client: OkHttpClient,
        url: okhttp3.HttpUrl,
        authHeader: String? = null
    ): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "image/*")
            .apply { authHeader?.let { header("Authorization", it) } }
            .get()
            .build()
        val response = try {
            client.newCall(request).execute()
        } catch (error: Throwable) {
            throw mapTransportError(error)
        }
        response.use {
            if (!it.isSuccessful) throw httpError(it.code, "下载生成图片失败")
            val declared = it.body.contentLength()
            require(declared < 0 || declared <= MAX_IMAGE_BYTES) { "生成图片超过 30 MB，已取消保存" }
            val bytes = it.body.byteStream().use(::readLimited)
            if (bytes.isEmpty()) throw AiClientException.Empty()
            require(looksLikeImage(bytes)) { "生图 API 返回了结果，但下载内容不是可识别的图片" }
            bytes
        }
    }

    fun readLimited(input: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= MAX_IMAGE_BYTES) { "生成图片超过 30 MB，已取消保存" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    /**
     * NovelAI 单侧提示词约 225 token（实测 1200 字符可通过、1357 字符报"单侧 token 超限"）。
     * 超长时按逗号截断，避免把半个 tag 发出去。
     */
    fun clampNovelAiPrompt(text: String, maxChars: Int = 1_000): String {
        val clean = text.trim()
        if (clean.length <= maxChars) return clean
        val safeMax = maxChars.coerceAtLeast(1)
        val rawCut = findSafeNonSplittingCut(clean, safeMax)
        var truncated = clean.substring(0, rawCut).trim().trimEnd(',').trim()
        // If we had to fall back inside a single unclosed bracket/weight block without a comma,
        // close or drop the incomplete delimiter so syntax never breaks mid-token.
        val delimiterCount = Regex("::").findAll(truncated).count()
        if (delimiterCount % 2 == 1) {
            val danglingOpener = Regex(""",?\s*-?\d+(?:\.\d+)?::$""")
            truncated = if (danglingOpener.containsMatchIn(truncated)) {
                truncated.replace(danglingOpener, "").trimEnd(',', ' ')
            } else {
                val body = truncated.trimEnd(',', ' ', ':')
                if (body.isEmpty() || Regex("""^-?\d+(?:\.\d+)?$""").matches(body)) "" else "$body::"
            }
        }
        return closeOrDropUnbalancedWrappers(truncated)
    }

    private fun findSafeNonSplittingCut(text: String, maxChars: Int): Int {
        // Avoid slicing inside `1.2::tag::`, `[artist]`, `{tag}`, or `(tag)`, preferring top-level commas.
        var i = 0
        var lastSafeComma = 0
        var lastSafeOutside = 0
        var weighted = false
        var paren = 0
        var bracket = 0
        var brace = 0
        while (i < text.length && i <= maxChars) {
            if (text.startsWith("::", i)) {
                val opener = i > 0 && isWeightOpenerBefore(text, i)
                if (!weighted && opener && hasClosingDoubleColon(text, i + 2)) {
                    weighted = true
                } else if (weighted) {
                    weighted = false
                    if (paren == 0 && bracket == 0 && brace == 0 && i + 2 <= maxChars) {
                        lastSafeOutside = i + 2
                    }
                }
                i += 2
                continue
            }
            when (text[i]) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
            }
            if (!weighted && paren == 0 && bracket == 0 && brace == 0) {
                if (text[i] == ',') lastSafeComma = i
                else if (text[i].isWhitespace()) lastSafeOutside = i
            }
            i++
        }
        if (lastSafeComma > 0) return lastSafeComma
        if (lastSafeOutside > 0) return lastSafeOutside
        val fallbackComma = text.lastIndexOf(',', maxChars)
        if (fallbackComma > 0) return fallbackComma
        // Single unbroken tag longer than maxChars: fall back to safe char cut not splitting `::`.
        var cut = maxChars.coerceAtMost(text.length)
        if (cut in 1 until text.length && text[cut - 1] == ':' && text[cut] == ':') cut--
        return cut
    }

    private fun closeOrDropUnbalancedWrappers(raw: String): String {
        var text = raw.trim().trimEnd(',').trim()
        val pairs = listOf('[' to ']', '{' to '}', '(' to ')')
        for ((open, close) in pairs) {
            val openCount = text.count { it == open }
            val closeCount = text.count { it == close }
            if (openCount > closeCount) {
                // If an incomplete wrapper sits at the end (no content closed), drop from its start if safe.
                val missing = openCount - closeCount
                val trailingStart = findTrailingUnclosedOpen(text, open, close)
                val before = if (trailingStart > 0) text.substring(0, trailingStart).trimEnd(',', ' ') else ""
                text = if (before.isNotEmpty() && text.substring(trailingStart).length <= 16) {
                    before
                } else {
                    text + close.toString().repeat(missing)
                }
            }
        }
        return text.trim().trimEnd(',').trim()
    }

    private fun findTrailingUnclosedOpen(text: String, open: Char, close: Char): Int {
        var depth = 0
        val stack = ArrayDeque<Int>()
        for (i in text.indices) {
            when (text[i]) {
                open -> { depth++; stack.addLast(i) }
                close -> if (depth > 0) { depth--; if (stack.isNotEmpty()) stack.removeLast() }
            }
        }
        return stack.firstOrNull() ?: -1
    }

    private fun isWeightOpenerBefore(text: String, colonIdx: Int): Boolean {
        var start = colonIdx
        while (start > 0 && (text[start - 1].isDigit() || text[start - 1] == '.' || text[start - 1] == '-')) {
            start--
        }
        if (start == colonIdx) return false
        val num = text.substring(start, colonIdx)
        if (!Regex("""^-?\d+(?:\.\d+)?$""").matches(num)) return false
        return start == 0 || text[start - 1] in charArrayOf(' ', '\t', '\n', '\r', ',', '，', ';')
    }

    private fun hasClosingDoubleColon(text: String, fromIndex: Int): Boolean =
        text.indexOf("::", fromIndex) >= 0

    /** NovelAI 方言只吃英文 tags；中文直发会被中转以 400 "Han 字符" 拒绝。 */
    fun requireEnglishTags(prompt: String, fieldLabel: String = "提示词") {
        if (prompt.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }) {
            throw AiClientException.Unsupported(
                "当前生图模型要求英文$fieldLabel；文本中仍有中文，已停止请求且未自动删除。" +
                    "请重新整理为英文提示词，或手动编辑后再生成。"
            )
        }
    }

    /**
     * Splits comma/newline-separated tags without breaking `weight::a, b::` blocks.
     */
    fun splitWeightAwareTags(prompt: String): List<String> {
        val parts = ArrayList<String>()
        var start = 0
        var weighted = false
        var index = 0
        while (index < prompt.length) {
            if (prompt.startsWith("::", index)) {
                if (!weighted) {
                    // Only enter weighted mode when a closing `::` actually exists downstream,
                    // preventing a single stray `::` from swallowing every remaining tag.
                    if (hasClosingDoubleColon(prompt, index + 2) && isWeightOpenerBefore(prompt, index)) {
                        weighted = true
                    }
                } else {
                    weighted = false
                }
                index += 2
                continue
            }
            val ch = prompt[index]
            if (!weighted && (ch == ',' || ch == '，' || ch == '\n' || ch == '\r')) {
                parts += prompt.substring(start, index)
                start = index + 1
            }
            index++
        }
        parts += prompt.substring(start)
        return parts
    }

    /**
     * 对话模型偶尔会在英文 tags 中夹带中文标题或解释。逐段移除含 Han 的内容，
     * 保留仍可用的英文 tags 与 NovelAI `weight::...::` 权重语法，避免整次生图被一条中文备注打断。
     */
    fun sanitizeEnglishTags(prompt: String, fieldLabel: String = "提示词"): String {
        val withoutMacroShells = StJsonRoleCallExpander.stripMacroResidueForSanitize(prompt)
        val clean = splitWeightAwareTags(withoutMacroShells)
            .mapNotNull(::sanitizeWeightAwareSegment)
            .distinct()
            .joinToString(", ")
        if (clean.isBlank() && prompt.isNotBlank()) {
            throw AiClientException.Unsupported(
                "当前生图模型只接受英文$fieldLabel（检测到中文或其他非英文字符）。" +
                    "请在「设置 → 生图 API」填写英文 tags，" +
                    "或到「设置 → AI 服务 → 模型分配 → 生图提示词」分配一个模型，用于自动把中文选段转换成英文提示词"
            )
        }
        return clean
    }

    private fun sanitizeWeightAwareSegment(segment: String): String? {
        val weightMatch = WEIGHT_BLOCK_REGEX.matchEntire(segment.trim())
        if (weightMatch != null) {
            val prefix = weightMatch.groupValues[1]
            val inner = weightMatch.groupValues[2]
            val sanitizedInner = inner.split(',', '，')
                .mapNotNull(::sanitizePlainSegment)
                .distinct()
                .joinToString(", ")
            return if (sanitizedInner.isEmpty()) null else "$prefix$sanitizedInner::"
        }
        return sanitizePlainSegment(segment)
    }

    private fun sanitizePlainSegment(segment: String): String? {
        val ascii = segment.filterNot { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
            .filter { it in ' '..'~' }
            .replace(Regex("\\s+"), " ")
            .let(::trimSegmentPunctuation)
        val body = ascii
            .replace(Regex("""^-?\d+(?:\.\d+)?::"""), "")
            .replace("::", "")
        return ascii.takeIf { body.any(Char::isLetterOrDigit) }
    }

    private val WEIGHT_BLOCK_REGEX = Regex("""^(-?\d+(?:\.\d+)?::)([\s\S]*?)::$""")

    private fun trimSegmentPunctuation(raw: String): String {
        var text = raw.trim().trim(',', '，', '.', ';', '：')
        while (text.endsWith(":") && !text.endsWith("::")) {
            text = text.dropLast(1).trimEnd()
        }
        while (text.startsWith(":") && !text.startsWith("::")) {
            text = text.drop(1).trimStart()
        }
        return text
    }

    /**
     * 部分 NovelAI 中转会对带权重、换行或大量 tags 的请求返回 500。
     * 回退请求只保留最稳定的英文 tag 子集，避免再次触发同一处解析错误。
     */
    fun simplifyEnglishTags(
        prompt: String,
        maxTags: Int = 24,
        maxChars: Int = 500
    ): String {
        val normalized = prompt
            .replace('\n', ',')
            .replace(Regex("""-?\d+(?:\.\d+)?::"""), " ")
            .replace("::", " ")
            .replace(Regex("""[()\[\]{}]"""), " ")
            .replace(Regex(""":\s*\d+(?:\.\d+)?"""), " ")
        val tags = normalized.split(',', '，', ';')
            .map { part ->
                part.filter { it in ' '..'~' }
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                    .trim(',', '，', '.', ';', ':', '-')
            }
            .filter { part -> part.any(Char::isLetterOrDigit) }
            .distinctBy { it.lowercase() }
            .take(maxTags.coerceAtLeast(1))
            .joinToString(", ")
        return clampNovelAiPrompt(tags, maxChars.coerceAtLeast(1))
    }
}
