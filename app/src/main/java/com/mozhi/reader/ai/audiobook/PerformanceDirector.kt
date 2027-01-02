package com.mozhi.reader.ai.audiobook

import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.FishModelTier
import com.mozhi.reader.core.speech.FishTtsModels
import com.mozhi.reader.core.speech.NarrationStyle

/**
 * Free-form natural language performance director.
 * Strictly separates novel text from acting cues and inline metadata so instructions are never
 * spoken aloud, and translates directions into each TTS provider's strongest prosody format.
 */
object PerformanceDirector {
    private val STYLE_PREFIX_REGEX = Regex("^(?:\\s*(?:\\[style:(NATURAL|THEATER)]|\\[events:[^\\]]*]))+\\s*", RegexOption.IGNORE_CASE)
    private val STYLE_TAG_ANY_REGEX = Regex("\\s*\\[style:(?:NATURAL|THEATER)]\\s*", RegexOption.IGNORE_CASE)
    private val STYLE_FIND_REGEX = Regex("\\[style:(NATURAL|THEATER)]", RegexOption.IGNORE_CASE)
    private val BRACKET_TAG_STRIP = Regex("[\\[\\]()<>【】（）《》「」『』\\r\\n]+")
    private val MULTI_SPACE = Regex("\\s{2,}")

    /** Attaches the current delivery style into the direction string while preserving `[events:...]` metadata. */
    fun encodeWithStyle(instruction: String?, style: NarrationStyle = ActiveNarrationStyle.current): String? {
        val events = InlineVoiceEventCodec.decode(instruction)
        val clean = stripStylePrefix(instruction)
        if (clean.isEmpty() && events.isEmpty() && style == NarrationStyle.NATURAL) return null
        val parts = buildList {
            add("[style:${style.name}]")
            if (events.isNotEmpty()) add(InlineVoiceEventCodec.formatBlock(events))
            if (clean.isNotEmpty()) add(clean)
        }
        return parts.joinToString(" ").trim()
    }

    fun decodeStyle(instruction: String?): NarrationStyle {
        val raw = instruction.orEmpty()
        val leading = STYLE_PREFIX_REGEX.find(raw)?.value ?: raw
        return STYLE_FIND_REGEX.find(leading)
            ?.groupValues?.getOrNull(1)
            ?.let { token -> NarrationStyle.entries.firstOrNull { it.name.equals(token, true) } }
            ?: ActiveNarrationStyle.current
    }

    /** Strips both `[style:...]` and `[events:...]` metadata markers, returning only free-form direction text. */
    fun stripStylePrefix(instruction: String?): String =
        stripStyleTags(InlineVoiceEventCodec.stripEventsMetadata(instruction))

    /** Decodes inline events stored in [instruction] and removes banned tags. */
    fun decodeEvents(
        instruction: String?,
        bannedTags: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags()
    ): List<InlineVoiceEvent> = TtsDeliverySanitizer.filterEvents(
        InlineVoiceEventCodec.decode(instruction),
        bannedTags
    )

    /**
     * Converts free-form performance direction to Fish Audio S2 leading control tags.
     * Legacy S1 models only receive fixed emotion keywords to prevent reading directions aloud.
     */
    fun toFishTags(
        emotion: String?,
        instruction: String?,
        legacyModel: Boolean,
        emotionMap: Map<String, String>,
        bannedTags: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags()
    ): List<String> {
        val style = decodeStyle(instruction)
        val cleanCue = stripStylePrefix(instruction)
        val cueAllowed = cleanCue.isNotBlank() && !TtsDeliverySanitizer.isTagBanned(cleanCue, bannedTags)
        val allowedEmotion = TtsDeliverySanitizer.filterTone(emotion, bannedTags)
        val effectiveEmotion = allowedEmotion?.takeIf { it != "中性" && it != "auto" }
        if (legacyModel) {
            val legacyTags = buildList {
                allowedEmotion?.let { emotionMap[it] }?.let(::add)
                if (cueAllowed) inferFishEmotionKeyword(cleanCue)?.let(::add)
            }.distinct().filter { it in TtsDeliverySanitizer.SAFE_FISH_S1_TAGS }
            return TtsDeliverySanitizer.filterTags(legacyTags, bannedTags).take(2)
        }
        val mapped = buildList {
            effectiveEmotion?.let { raw ->
                add(emotionMap[raw] ?: cleanTag(raw))
            }
            if (cueAllowed) {
                val cues = translateSemanticCuesForFish(cleanCue, style)
                if (cues.isNotEmpty()) {
                    addAll(cues)
                } else {
                    add(cleanTag(cleanCue).take(60))
                }
                if (style == NarrationStyle.THEATER && cleanCue.containsAny("停顿", "稍停", "沉默", "半拍", "慢")) {
                    add("short pause")
                }
            } else if (style == NarrationStyle.THEATER && effectiveEmotion == null && cleanCue.isBlank()) {
                add("expressive")
            }
        }.filter(String::isNotBlank).distinct()
        val filtered = TtsDeliverySanitizer.filterTags(mapped, bannedTags)
        return if (style == NarrationStyle.NATURAL) filtered.take(2) else filtered.take(4)
    }

    /**
     * Formats outbound Fish Audio text according to model capability tier:
     * - `drama-3` / `s3-pro`: keeps bilingual `[tone]` + inline `[tag]` markers and half-width punctuation.
     * - `s2.1-pro` / `s2-pro` / `s2*`: prefers English `[tag]` markers.
     * - `s1` / `speech-*`: only safe English `(keyword)` whitelist tags.
     */
    fun toFishStyledText(
        text: String,
        modelName: String,
        emotion: String?,
        instruction: String?,
        emotionMap: Map<String, String>,
        bannedTags: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags(),
        convertFullWidth: Boolean = ActiveVoiceDeliveryPrefs.current.fishFullWidthToHalfWidth
    ): String {
        val tier = FishTtsModels.tier(modelName)
        val cleanText = sanitizeSpokenText(text)
        val events = decodeEvents(instruction, bannedTags)
        val allowedEmotion = TtsDeliverySanitizer.filterTone(emotion, bannedTags)
        val cleanCue = stripStylePrefix(instruction)
        return when (tier) {
            FishModelTier.DRAMA_OR_S3 -> {
                val toneTags = buildList {
                    allowedEmotion?.takeIf { it != "中性" && it != "auto" }?.let { add(cleanTag(it)) }
                    if (cleanCue.isNotBlank() && !TtsDeliverySanitizer.isTagBanned(cleanCue, bannedTags)) {
                        val safeCue = cleanTag(cleanCue).let { cue ->
                            if (convertFullWidth) TtsDeliverySanitizer.fullWidthToHalfWidth(cue) else cue
                        }.take(60)
                        if (safeCue.isNotBlank() && safeCue != allowedEmotion) add(safeCue)
                    }
                }.let { TtsDeliverySanitizer.filterTags(it, bannedTags) }.distinct().take(2)
                val body = applyInlineEventsWithPunctuation(cleanText, events, convertFullWidth) { event ->
                    val tag = if (convertFullWidth) TtsDeliverySanitizer.fullWidthToHalfWidth(event.tag) else event.tag
                    "[${cleanTag(tag)}]"
                }
                val filteredLeading = toneTags.filterNot { body.startsWith("[$it]") }
                if (filteredLeading.isEmpty()) body
                else {
                    val prefix = filteredLeading.joinToString("") { "[$it]" }
                    val separator = if (events.isNotEmpty() && body.isNotEmpty()) " " else ""
                    "$prefix$separator$body"
                }
            }
            FishModelTier.S2 -> {
                val leadingTags = toFishTags(emotion, instruction, legacyModel = false, emotionMap, bannedTags)
                val body = applyInlineEventsWithPunctuation(cleanText, events, convertFullWidth) { event ->
                    val mapped = TtsDeliverySanitizer.toFishEnglishTag(event.tag) ?: cleanTag(event.tag)
                    val clean = mapped.replace(Regex("[\\[\\]()]"), " ").trim()
                    if (clean.isEmpty() || TtsDeliverySanitizer.isTagBanned(clean, bannedTags)) null else "[$clean]"
                }
                val filteredLeading = leadingTags
                    .map { it.replace(Regex("[\\[\\]()]"), " ").trim() }
                    .filter { it.isNotEmpty() && !body.startsWith("[$it]") }
                if (filteredLeading.isEmpty()) body
                else filteredLeading.joinToString("") { "[$it]" } + body
            }
            FishModelTier.LEGACY_S1 -> {
                val leadingTags = toFishTags(emotion, instruction, legacyModel = true, emotionMap, bannedTags)
                val body = applyInlineEventsWithPunctuation(cleanText, events, convertFullWidth) { event ->
                    val safe = TtsDeliverySanitizer.toSafeFishS1Tag(event.tag) ?: return@applyInlineEventsWithPunctuation null
                    if (TtsDeliverySanitizer.isTagBanned(safe, bannedTags)) null else "($safe)"
                }
                val filteredLeading = leadingTags
                    .map { it.replace(Regex("[\\[\\]()]"), " ").trim() }
                    .filter { it.isNotEmpty() && !body.startsWith("($it)") }
                if (filteredLeading.isEmpty()) body
                else filteredLeading.joinToString("") { "($it)" } + body
            }
        }
    }

    /** Formats direction separately for Gemini / MiMo style channels (never merged into text). */
    fun toStylePrompt(
        emotion: String?,
        instruction: String?,
        english: Boolean,
        bannedTags: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags()
    ): String {
        val style = decodeStyle(instruction)
        val cleanCue = stripStylePrefix(instruction)
        val allowedEmotion = TtsDeliverySanitizer.filterTone(emotion, bannedTags)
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
            if (cleanCue.isNotBlank() && !TtsDeliverySanitizer.isTagBanned(cleanCue, bannedTags)) add(cleanCue)
            allowedEmotion?.takeIf { it != "auto" && it != "中性" }?.let {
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

    /**
     * Ensures no `[style:...]` prefix or `[events:...]` metadata marker ever leaks into spoken novel text.
     */
    fun sanitizeSpokenText(text: String): String =
        stripStyleTags(InlineVoiceEventCodec.stripEventsMetadata(text))

    private fun stripStyleTags(text: String): String =
        text.replace(STYLE_TAG_ANY_REGEX) { match ->
            if (match.range.first == 0 || match.range.last == text.lastIndex) ""
            else if (match.value.first().isWhitespace() || match.value.last().isWhitespace()) " "
            else ""
        }
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()

    /**
     * Inserts inline events against the original unmodified anchors and optionally converts only
     * the original spoken-text segments (not the inserted control tags) to half-width punctuation.
     */
    internal fun applyInlineEventsWithPunctuation(
        cleanText: String,
        events: List<InlineVoiceEvent>,
        convertFullWidth: Boolean,
        formatter: (InlineVoiceEvent) -> String?
    ): String {
        val transform: (String) -> String = if (convertFullWidth) {
            TtsDeliverySanitizer::fullWidthToHalfWidth
        } else {
            { it }
        }
        return InlineVoiceEventCodec.applyInlineEventsTransformed(
            text = cleanText,
            events = events,
            textTransform = transform,
            formatter = formatter
        )
    }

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
