package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.SlotCenter

/**
 * Pre-flight normalization and friendly error mapping for NovelAI's native protocol.
 * Kept separate from [NovelAiImageClient] so each file stays within the repository line budget.
 */
internal object NovelAiPromptGuard {
    const val FREE_TIER_MAX_STEPS = 28
    const val FREE_TIER_MAX_VIBES = 4
    const val MIN_CENTER = 0.1f
    const val MAX_CENTER = 0.9f

    const val RECAPTCHA_USER_MESSAGE =
        "NovelAI 拒绝了本次免费/试用生图请求（需要 Recaptcha 人机验证）：通常是 Anlas 点数耗尽、" +
            "超出 Opus 免费档范围，或 V5 周免费额度已用完。请登录 NovelAI 官网确认账户额度，" +
            "或在「设置 → 生图 API」调整免费档限制后再试。"

    private val NUMERIC_WEIGHT_SUFFIX = Regex("""([A-Za-z_\]})])(\d+(?:\.\d+)?)::""")
    private val YEAR_WEIGHT_SUFFIX = Regex("""(\s)(\d{4})::""")
    private val ONE_GIRL = Regex("""\b1girl\b""", RegexOption.IGNORE_CASE)
    private val ONE_BOY = Regex("""\b1boy\b""", RegexOption.IGNORE_CASE)

    /**
     * `as109::` / `year 2025::` look like the start of a weight block to NovelAI's parser; insert a
     * space before the trailing `::` so the tag text stays intact. Real weight openers such as
     * `1.2::tag::` or `(masterpiece:1.2)` are left untouched.
     */
    fun fixNumericWeightSpacing(text: String): String {
        val attached = NUMERIC_WEIGHT_SUFFIX.replace(text) {
            "${it.groupValues[1]}${it.groupValues[2]} ::"
        }
        return YEAR_WEIGHT_SUFFIX.replace(attached) {
            "${it.groupValues[1]}${it.groupValues[2]} ::"
        }
    }

    /** NovelAI character caption slots reject `1girl` / `1boy`; singular subjects become plain tags. */
    fun cleanCharacterCaption(text: String): String =
        ONE_GIRL.replace(ONE_BOY.replace(text, "boy"), "girl")

    /** Normalizes non-standard line breaks, repeated commas and stray leading/trailing separators. */
    fun normalizePromptDelimiters(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace("\r\n", ", ")
            .replace('\r', ',')
            .replace('\n', ',')
            .replace(Regex("""[ \t]+"""), " ")
            .replace(Regex("""\s*,\s*"""), ", ")
            .replace(Regex("""(?:,\s*){2,}"""), ", ")
            .trim()
            .trim(',')
            .trim()
    }

    fun clampCenter(center: SlotCenter): SlotCenter = SlotCenter(
        x = if (center.x.isFinite()) center.x.coerceIn(MIN_CENTER, MAX_CENTER) else 0.5f,
        y = if (center.y.isFinite()) center.y.coerceIn(MIN_CENTER, MAX_CENTER) else 0.5f
    )

    fun mergeCharacterPrompts(prompt: String, characterPrompts: List<String>): String =
        (listOf(prompt) + characterPrompts)
            .map { it.trim().trim(',') }
            .filter(String::isNotBlank)
            .joinToString(", ")

    /** Candidate native endpoints for third-party sites that expose NovelAI's v4 protocol. */
    fun candidateNativeUrls(base: String): List<String> {
        val root = base.trim().trimEnd('/')
        val urls = mutableListOf(
            "$root/ai/generate-image",
            "$root/api/ai/generate-image",
            "$root/v1/ai/generate-image"
        )
        // 部分自定义反代直接把原生端点挂在根路径上；仅当 root 非空且不重复时作为末位兜底。
        if (root.isNotEmpty() && root !in urls) urls += root
        return urls.distinct()
    }

    fun looksLikeHtml(bytes: ByteArray): Boolean {
        val text = bytes.copyOfRange(0, minOf(bytes.size, 512)).toString(Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .lowercase()
        return text.startsWith("<") || "<!doctype html" in text || "<html" in text
    }

    fun sniffMediaType(bytes: ByteArray): String = when {
        bytes.startsWith(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) -> "image/png"
        bytes.startsWith(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())) -> "image/jpeg"
        bytes.size >= 12 && bytes.startsWith("RIFF".toByteArray(Charsets.US_ASCII)) &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
        else -> "image/png"
    }

    fun isRecaptchaDetail(raw: String): Boolean {
        val lower = raw.lowercase()
        return "recaptcha" in lower && ("required" in lower || "trial" in lower ||
            "token" in lower || "人机验证" in raw || "anlas" in lower)
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        for (i in prefix.indices) if (this[i] != prefix[i]) return false
        return true
    }
}