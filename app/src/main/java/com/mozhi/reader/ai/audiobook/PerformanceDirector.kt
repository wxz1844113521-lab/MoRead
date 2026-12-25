package com.mozhi.reader.ai.audiobook

import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.NarrationStyle

/**
 * Free-form natural language performance director.
 * Strictly separates novel text from acting cues so instructions are never spoken aloud,
 * and translates directions into each TTS provider's strongest prosody format.
 */
object PerformanceDirector {
    private val STYLE_PREFIX_REGEX = Regex("^(?:\\s*\\[style:(NATURAL|THEATER)])+\\s*", RegexOption.IGNORE_CASE)
    private val BRACKET_TAG_STRIP = Regex("[\\[\\]()<>【】（）《》「」『』\\r\\n]+")
    private val MULTI_SPACE = Regex("\\s{2,}")

    /** Attaches the current delivery style into the direction string for cache keying and mapping. */
    fun encodeWithStyle(instruction: String?, style: NarrationStyle = ActiveNarrationStyle.current): String? {
        val clean = stripStylePrefix(instruction).trim()
        if (clean.isEmpty() && style == NarrationStyle.NATURAL) return null
        return "[style:${style.name}] $clean".trim()
    }

    fun decodeStyle(instruction: String?): NarrationStyle =
        STYLE_PREFIX_REGEX.find(instruction.orEmpty())
            ?.groupValues?.getOrNull(1)
            ?.let { raw -> NarrationStyle.entries.firstOrNull { it.name.equals(raw, true) } }
            ?: ActiveNarrationStyle.current

    fun stripStylePrefix(instruction: String?): String =
        instruction.orEmpty().replace(STYLE_PREFIX_REGEX, "").trim()

    /**
     * Converts free-form performance direction to Fish Audio S2 inline control tags.
     * Legacy S1 models only receive fixed emotion keywords to prevent reading directions aloud.
     */
    fun toFishTags(
        emotion: String?,
        instruction: String?,
        legacyModel: Boolean,
        emotionMap: Map<String, String>
    ): List<String> {
        val style = decodeStyle(instruction)
        val cleanCue = stripStylePrefix(instruction)
        if (legacyModel) {
            return buildList {
                emotion?.trim()?.let { emotionMap[it] }?.let(::add)
                inferFishEmotionKeyword(cleanCue)?.let(::add)
            }.distinct().take(2)
        }
        val mapped = buildList {
            emotion?.trim()?.takeIf { it.isNotBlank() && it != "中性" }?.let { raw ->
                add(emotionMap[raw] ?: cleanTag(raw))
            }
            if (cleanCue.isNotBlank()) {
                val cues = translateSemanticCuesForFish(cleanCue, style)
                if (cues.isNotEmpty()) {
                    addAll(cues)
                } else {
                    add(cleanTag(cleanCue).take(60))
                }
            } else if (style == NarrationStyle.THEATER) {
                add("expressive")
            }
            if (style == NarrationStyle.THEATER) {
                if (cleanCue.containsAny("停顿", "稍停", "沉默", "半拍", "慢")) add("short pause")
            }
        }.filter(String::isNotBlank).distinct()
        return if (style == NarrationStyle.NATURAL) mapped.take(2) else mapped.take(4)
    }

    /** Formats direction separately for Gemini / MiMo style channels (never merged into text). */
    fun toStylePrompt(
        emotion: String?,
        instruction: String?,
        english: Boolean
    ): String {
        val style = decodeStyle(instruction)
        val cleanCue = stripStylePrefix(instruction)
        val tonePrefix = when (style) {
            NarrationStyle.NATURAL -> if (english) {
                "Natural, understated, easy-to-listen audiobook delivery"
            } else {
                "自然克制、流畅耐听的有声书语气，避免过度夸张"
            }
            NarrationStyle.THEATER -> if (english) {
                "Expressive audio-drama performance with clear emotional contrast and deliberate pauses"
            } else {
                "富有张力的有声剧场演绎，强化情绪起伏、重音层次与呼吸停顿"
            }
        }
        return buildList {
            add(tonePrefix)
            if (cleanCue.isNotBlank()) add(cleanCue)
            emotion?.trim()?.takeIf { it.isNotBlank() && it != "auto" && it != "中性" }?.let {
                add(if (english) "Emotion: $it" else "情绪偏向：$it")
            }
        }.joinToString(if (english) "; " else "；")
    }

    /** Adjusts MiniMax prosody intensity based on Natural vs Theater mode. */
    fun scaleMiniMaxDelta(base: Float, style: NarrationStyle): Float = when (style) {
        NarrationStyle.NATURAL -> 1f + (base - 1f) * 0.72f
        NarrationStyle.THEATER -> 1f + (base - 1f) * 1.28f
    }

    fun scaleMiniMaxPause(seconds: Float?, style: NarrationStyle): Float? = seconds?.let { value ->
        when (style) {
            NarrationStyle.NATURAL -> (value * 0.8f).coerceIn(0.18f, 0.55f)
            NarrationStyle.THEATER -> (value * 1.35f).coerceIn(0.32f, 0.85f)
        }
    }

    /** Ensures no accidental style prefix or leading control tag leaks into spoken novel text. */
    fun sanitizeSpokenText(text: String): String =
        text.replace(STYLE_PREFIX_REGEX, "").trim()

    private fun inferFishEmotionKeyword(cue: String): String? = when {
        cue.containsAny("轻声", "低声", "耳语", "呢喃", "气声") -> "whispering"
        cue.containsAny("愤怒", "怒吼", "咬牙", "质问", "大喊") -> "angry"
        cue.containsAny("悲伤", "哽咽", "泣", "凄凉", "哭") -> "sad"
        cue.containsAny("开心", "笑", "欣喜", "雀跃") -> "happy"
        cue.containsAny("惊讶", "震惊", "倒吸") -> "surprised"
        cue.containsAny("恐惧", "害怕", "发抖", "颤抖") -> "scared"
        else -> null
    }

    private fun translateSemanticCuesForFish(cue: String, style: NarrationStyle): List<String> = buildList {
        if (cue.containsAny("轻声", "低声", "耳语", "呢喃", "气声")) {
            add(if (style == NarrationStyle.THEATER) "whispering softly" else "softly")
        }
        if (cue.containsAny("激动", "高声", "大喊", "怒吼", "高涨")) {
            add(if (style == NarrationStyle.THEATER) "passionate, louder" else "energetic")
        }
        if (cue.containsAny("缓慢", "慢顿", "放慢", "迟疑", "犹豫")) {
            add("slowly, hesitant")
        }
        if (cue.containsAny("急促", "快速", "紧张", "喘")) {
            add("hurried, breathless")
        }
        if (cue.containsAny("颤抖", "发颤", "哽咽")) {
            add("trembling voice")
        }
        if (cue.containsAny("平静", "克制", "冷静", "淡然")) {
            add("calm, steady")
        }
        if (cue.containsAny("嘲讽", "冷笑", "讥讽")) {
            add("sarcastic")
        }
        if (cue.containsAny("温柔", "轻柔", "宠溺")) {
            add("gentle, warm")
        }
        if (cue.containsAny("停顿", "稍停", "沉默", "半拍", "留白")) {
            add(if (style == NarrationStyle.THEATER) "pause" else "short pause")
        }
    }

    private fun cleanTag(raw: String): String =
        raw.replace(BRACKET_TAG_STRIP, " ").replace(MULTI_SPACE, " ").trim()

    private fun String.containsAny(vararg keywords: String): Boolean = keywords.any(::contains)
}
