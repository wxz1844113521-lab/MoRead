package com.mozhi.reader.ai.audiobook

import com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs
import java.util.Locale

/**
 * Runtime preferences snapshot for TTS outbound sanitization, backed directly by
 * [ActiveTheaterVoicePrefs] so UI changes take effect immediately on the next synthesis.
 */
data class VoiceDeliveryPrefs(
    val bannedTagsRaw: String = "",
    val fishFullWidthToHalfWidth: Boolean = true
)

object ActiveVoiceDeliveryPrefs {
    var current: VoiceDeliveryPrefs
        get() = VoiceDeliveryPrefs(
            bannedTagsRaw = ActiveTheaterVoicePrefs.ttsTagBlocklist,
            fishFullWidthToHalfWidth = ActiveTheaterVoicePrefs.fishHalfwidthPunctuation
        )
        set(value) {
            ActiveTheaterVoicePrefs.ttsTagBlocklist = value.bannedTagsRaw
            ActiveTheaterVoicePrefs.fishHalfwidthPunctuation = value.fishFullWidthToHalfWidth
        }

    fun bannedTags(): Set<String> = TtsDeliverySanitizer.parseBannedTags(ActiveTheaterVoicePrefs.ttsTagBlocklist)

    /**
     * Stable cache-key suffix capturing outbound delivery prefs that change synthesized audio.
     * Returns empty string when defaults apply (empty blocklist + default Fish punctuation) so
     * existing speech caches remain 100% valid.
     */
    fun cacheSignature(isFishProvider: Boolean): String {
        val normalizedBans = bannedTags().sorted()
        val fishHalfWidth = ActiveTheaterVoicePrefs.fishHalfwidthPunctuation
        if (normalizedBans.isEmpty() && (!isFishProvider || fishHalfWidth)) return ""
        return buildString {
            append("v1|ban=").append(normalizedBans.joinToString(","))
            if (isFishProvider) append("|fishHw=").append(fishHalfWidth)
        }
    }
}

/**
 * Shared outbound TTS sanitization utilities:
 * 1. Banned voice-tag filtering (case-insensitive for English, never mutates normal dialogue words).
 * 2. Full-width Chinese punctuation to half-width ASCII punctuation (TTS payload only).
 * 3. Canonical Chinese/English voice-event mapping tables shared by all TTS model adapters.
 */
object TtsDeliverySanitizer {
    private val BAN_SPLIT_REGEX = Regex("[,，、;；\\r\\n]+")
    private val TOKEN_SPLIT_REGEX = Regex("[\\s,，、;；/\\-]+")
    private val ASCII_WORD_REGEX = Regex("^[a-z0-9_ ]+$")
    private val OUTER_BRACKETS = Regex("[\\[\\]()<>【】（）《》「」『』]+")

    private val FULL_WIDTH_TO_HALF_WIDTH = mapOf(
        '，' to ',',
        '。' to '.',
        '！' to '!',
        '？' to '?',
        '；' to ';',
        '：' to ':',
        '“' to '"',
        '”' to '"',
        '‘' to '\'',
        '’' to '\'',
        '、' to ','
    )

    private val FISH_EVENT_EN = mapOf(
        "轻笑" to "chuckle",
        "微笑" to "chuckle",
        "笑" to "chuckle",
        "嗤笑" to "snicker",
        "窃笑" to "snicker",
        "咯咯笑" to "giggle",
        "大笑" to "laughing",
        "爆笑" to "laughing",
        "叹气" to "sigh",
        "轻叹" to "sigh",
        "长叹" to "sigh",
        "耳语" to "whispering",
        "低语" to "whispering",
        "轻声" to "softly",
        "呢喃" to "whispering",
        "气声" to "breathy",
        "短暂停顿" to "short pause",
        "停顿" to "pause",
        "稍停" to "short pause",
        "长停" to "long pause",
        "强调" to "emphasis",
        "重读" to "emphasis",
        "抽泣" to "sob",
        "呜咽" to "whimper",
        "哭泣" to "crying",
        "哽咽" to "choked up",
        "喘息" to "pant",
        "喘气" to "pant",
        "倒吸" to "gasp",
        "抽气" to "gasp",
        "惊喘" to "gasp",
        "咳嗽" to "cough",
        "轻咳" to "cough",
        "清嗓" to "clear throat",
        "清嗓子" to "clear throat",
        "哈欠" to "yawn",
        "打哈欠" to "yawn",
        "冷哼" to "snort",
        "哼" to "snort",
        "低吟" to "groan",
        "呻吟" to "groan",
        "颤抖" to "trembling",
        "开心" to "happy",
        "高兴" to "happy",
        "悲伤" to "sad",
        "愤怒" to "angry",
        "生气" to "angry",
        "恐惧" to "scared",
        "害怕" to "scared",
        "惊讶" to "surprised",
        "厌恶" to "disgusted",
        "中性" to "neutral"
    )

    private val MINIMAX_28_INTERJECTIONS = mapOf(
        "轻笑" to "chuckle",
        "嗤笑" to "chuckle",
        "微笑" to "chuckle",
        "chuckle" to "chuckle",
        "chuckles" to "chuckle",
        "笑" to "laughs",
        "大笑" to "laughs",
        "爆笑" to "laughs",
        "laugh" to "laughs",
        "laughs" to "laughs",
        "laughing" to "laughs",
        "叹气" to "sigh",
        "轻叹" to "sigh",
        "长叹" to "sigh",
        "sigh" to "sigh",
        "sighs" to "sigh",
        "抽泣" to "sob",
        "呜咽" to "sob",
        "哭泣" to "sob",
        "sob" to "sob",
        "sobs" to "sob",
        "喘息" to "pant",
        "喘气" to "pant",
        "pant" to "pant",
        "pants" to "pant",
        "倒吸" to "gasp",
        "抽气" to "gasp",
        "惊喘" to "gasp",
        "gasp" to "gasp",
        "gasps" to "gasp",
        "咳嗽" to "cough",
        "轻咳" to "cough",
        "cough" to "cough",
        "coughs" to "cough",
        "清嗓" to "clear-throat",
        "清嗓子" to "clear-throat",
        "clear throat" to "clear-throat",
        "clear-throat" to "clear-throat",
        "哈欠" to "yawn",
        "打哈欠" to "yawn",
        "yawn" to "yawn",
        "yawns" to "yawn",
        "哼" to "snort",
        "冷哼" to "snort",
        "snort" to "snort",
        "snorts" to "snort",
        "低吟" to "groan",
        "呻吟" to "groan",
        "groan" to "groan",
        "groans" to "groan",
        "咯咯笑" to "giggle",
        "giggle" to "giggle",
        "snicker" to "snort",
        "吸鼻子" to "sniffs",
        "sniffs" to "sniffs"
    )

    private val ELEVENLABS_V3_TAGS = mapOf(
        "轻笑" to "chuckles",
        "笑" to "laughs",
        "大笑" to "laughs",
        "chuckle" to "chuckles",
        "chuckles" to "chuckles",
        "laugh" to "laughs",
        "laughs" to "laughs",
        "叹气" to "sighs",
        "轻叹" to "sighs",
        "长叹" to "sighs",
        "sigh" to "sighs",
        "sighs" to "sighs",
        "耳语" to "whispers",
        "低语" to "whispers",
        "whisper" to "whispers",
        "whispering" to "whispers",
        "whispers" to "whispers",
        "短暂停顿" to "pause",
        "停顿" to "pause",
        "稍停" to "pause",
        "pause" to "pause",
        "short pause" to "pause",
        "抽泣" to "sobbing",
        "哭泣" to "crying",
        "sob" to "sobbing",
        "喘息" to "panting",
        "喘气" to "panting",
        "pant" to "panting",
        "倒吸" to "gasps",
        "抽气" to "gasps",
        "gasp" to "gasps",
        "开心" to "happy",
        "悲伤" to "sad",
        "愤怒" to "angry",
        "恐惧" to "scared",
        "惊讶" to "surprised",
        "厌恶" to "disgusted",
        "强调" to "emphasized",
        "重读" to "emphasized",
        "咳嗽" to "coughs",
        "cough" to "coughs"
    )

    private val MIMO_SAFE_EVENTS = mapOf(
        "轻笑" to "轻笑",
        "微笑" to "轻笑",
        "chuckle" to "轻笑",
        "chuckles" to "轻笑",
        "笑" to "轻笑",
        "大笑" to "大笑",
        "爆笑" to "大笑",
        "laugh" to "大笑",
        "laughs" to "大笑",
        "laughing" to "大笑",
        "叹气" to "叹气",
        "轻叹" to "叹气",
        "长叹" to "叹气",
        "sigh" to "叹气",
        "sighs" to "叹气",
        "抽泣" to "抽泣",
        "呜咽" to "抽泣",
        "sob" to "抽泣",
        "sobs" to "抽泣",
        "喘息" to "喘息",
        "喘气" to "喘息",
        "pant" to "喘息",
        "咳嗽" to "咳嗽",
        "轻咳" to "咳嗽",
        "cough" to "咳嗽",
        "清嗓" to "清嗓",
        "清嗓子" to "清嗓",
        "clear throat" to "清嗓",
        "clear-throat" to "清嗓",
        "哈欠" to "哈欠",
        "打哈欠" to "哈欠",
        "yawn" to "哈欠",
        "冷哼" to "冷哼",
        "哼" to "冷哼",
        "snort" to "冷哼",
        "倒吸" to "倒吸气",
        "抽气" to "倒吸气",
        "gasp" to "倒吸气",
        "咯咯笑" to "咯咯笑",
        "giggle" to "咯咯笑"
    )

    private val EMOTION_DIALECT_ALIASES = mapOf(
        "开心" to listOf("happy", "cheerful"),
        "高兴" to listOf("happy", "cheerful"),
        "悲伤" to listOf("sad"),
        "愤怒" to listOf("angry"),
        "生气" to listOf("angry"),
        "恐惧" to listOf("scared", "fearful"),
        "害怕" to listOf("scared", "fearful"),
        "厌恶" to listOf("disgusted", "disgruntled"),
        "惊讶" to listOf("surprised", "excited"),
        "中性" to listOf("neutral", "general")
    )

    val SAFE_FISH_S1_TAGS: Set<String> = setOf(
        "happy", "sad", "angry", "scared", "disgusted", "surprised", "neutral",
        "whispering", "excited", "calm", "soft", "laughing", "chuckle", "sigh",
        "crying", "sobbing", "pause", "gasp", "pant", "sarcastic", "nervous",
        "embarrassed", "confident", "worried", "relaxed"
    )

    /** Parses comma/ideographic-comma/semicolon/newline separated banned tag terms with cross-model aliases. */
    fun parseBannedTags(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        val seeds = raw.split(BAN_SPLIT_REGEX)
            .map(::normalizeTagKey)
            .filter(String::isNotEmpty)
        if (seeds.isEmpty()) return emptySet()
        val expanded = LinkedHashSet<String>(seeds.size * 2)
        for (term in seeds) {
            expanded.add(term)
            FISH_EVENT_EN[term]?.let(expanded::add)
            MINIMAX_28_INTERJECTIONS[term]?.let(expanded::add)
            ELEVENLABS_V3_TAGS[term]?.let(expanded::add)
            MIMO_SAFE_EVENTS[term]?.let(expanded::add)
            EMOTION_DIALECT_ALIASES[term]?.forEach(expanded::add)
        }
        return expanded
    }

    /** Checks whether a voice tag or tone matches the ban list (English case-insensitive). */
    fun isTagBanned(
        tag: String?,
        banned: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags()
    ): Boolean {
        if (tag.isNullOrBlank() || banned.isEmpty()) return false
        val normalized = normalizeTagKey(tag)
        if (normalized.isEmpty()) return false
        if (normalized in banned) return true
        val tokens = normalized.split(TOKEN_SPLIT_REGEX).filter(String::isNotEmpty)
        for (ban in banned) {
            if (matchesBan(normalized, tokens, ban)) return true
        }
        return false
    }

    /** Filters banned events while leaving unmatched events intact. */
    fun filterEvents(
        events: List<InlineVoiceEvent>,
        banned: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags()
    ): List<InlineVoiceEvent> {
        if (events.isEmpty() || banned.isEmpty()) return events
        return events.filterNot { event -> isTagOrCanonicalBanned(event.tag, banned) }
    }

    /** Filters banned tag labels from a list of outbound control tags. */
    fun filterTags(
        tags: List<String>,
        banned: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags()
    ): List<String> {
        if (tags.isEmpty() || banned.isEmpty()) return tags
        return tags.filterNot { isTagOrCanonicalBanned(it, banned) }
    }

    /** Returns null when [tone] is blank or matches the ban list. */
    fun filterTone(
        tone: String?,
        banned: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags()
    ): String? {
        val clean = tone?.trim()?.takeIf(String::isNotEmpty) ?: return null
        return if (isTagOrCanonicalBanned(clean, banned)) null else clean
    }

    private fun isTagOrCanonicalBanned(tag: String, banned: Set<String>): Boolean {
        if (isTagBanned(tag, banned)) return true
        val key = normalizeTagKey(tag)
        if (key.isEmpty()) return false
        if (FISH_EVENT_EN[key]?.let { isTagBanned(it, banned) } == true) return true
        if (MINIMAX_28_INTERJECTIONS[key]?.let { isTagBanned(it, banned) } == true) return true
        if (ELEVENLABS_V3_TAGS[key]?.let { isTagBanned(it, banned) } == true) return true
        if (MIMO_SAFE_EVENTS[key]?.let { isTagBanned(it, banned) } == true) return true
        if (EMOTION_DIALECT_ALIASES[key]?.any { isTagBanned(it, banned) } == true) return true
        return false
    }

    /**
     * Converts common full-width Chinese punctuation into half-width ASCII equivalents.
     * Intended strictly for outbound TTS payloads; never mutate display text or cache keys.
     */
    fun fullWidthToHalfWidth(text: String): String {
        if (text.isEmpty()) return text
        var changed = false
        for (ch in text) {
            if (ch in FULL_WIDTH_TO_HALF_WIDTH) {
                changed = true
                break
            }
        }
        if (!changed) return text
        return buildString(text.length) {
            for (ch in text) {
                append(FULL_WIDTH_TO_HALF_WIDTH[ch] ?: ch)
            }
        }
    }

    /** Maps a Chinese or English event label to a Fish S2 English control tag if known. */
    fun toFishEnglishTag(rawTag: String): String? {
        val key = normalizeTagKey(rawTag)
        if (key.isEmpty()) return null
        FISH_EVENT_EN[key]?.let { return it }
        if (key.matches(ASCII_WORD_REGEX)) return key
        return null
    }

    /** Maps an inline event label to a MiniMax 2.8 supported interjection name, or null if unsupported. */
    fun toMiniMax28Event(rawTag: String): String? {
        val key = normalizeTagKey(rawTag)
        if (key.isEmpty()) return null
        return MINIMAX_28_INTERJECTIONS[key]
    }

    /** Maps an inline event label to an ElevenLabs v3/v4 English bracket tag, or null if unsupported. */
    fun toElevenLabsV3Tag(rawTag: String): String? {
        val key = normalizeTagKey(rawTag)
        if (key.isEmpty()) return null
        ELEVENLABS_V3_TAGS[key]?.let { return it }
        if (key.matches(ASCII_WORD_REGEX)) return key
        return null
    }

    /** Maps an inline event label to a safe MiMo paralinguistic cue, or null if unsupported. */
    fun toMimoSafeEvent(rawTag: String): String? {
        val key = normalizeTagKey(rawTag)
        if (key.isEmpty()) return null
        return MIMO_SAFE_EVENTS[key]
    }

    /** Returns true when a normalized Fish S1 English tag is inside the safe whitelist. */
    fun toSafeFishS1Tag(rawTag: String): String? {
        val mapped = toFishEnglishTag(rawTag) ?: return null
        return mapped.takeIf { it in SAFE_FISH_S1_TAGS }
    }

    private fun normalizeTagKey(raw: String): String =
        raw.replace(OUTER_BRACKETS, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.ROOT)

    private fun matchesBan(normalized: String, tokens: List<String>, ban: String): Boolean {
        if (normalized == ban) return true
        if (ban.matches(ASCII_WORD_REGEX)) {
            return tokens.any { token ->
                token == ban || (ban.length >= 4 && token.startsWith(ban))
            }
        }
        return ban.length >= 2 && normalized.contains(ban)
    }
}
