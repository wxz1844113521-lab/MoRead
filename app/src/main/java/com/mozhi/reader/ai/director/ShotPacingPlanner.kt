package com.mozhi.reader.ai.director

import com.mozhi.reader.ai.media.ImagePromptQuality

/** Broad cinematic shot-scale buckets used to keep consecutive chapter illustrations visually varied. */
enum class ShotScale(val labelZh: String) {
    /** Face, eye, lip, hand, or prop detail framing. */
    CLOSE_UP("特写"),

    /** Waist-up / cowboy / two-shot interaction framing. */
    MEDIUM_INTERACTION("中景互动"),

    /** Establishing wide/long environmental atmosphere shot. */
    WIDE_ATMOSPHERE("广角氛围"),

    /** Over-the-shoulder, low/high angle, Dutch angle, back or side-profile dynamic framing. */
    DYNAMIC_ANGLE("动态俯仰/过肩")
}

/** Recorded composition metadata for one planned shot inside a chapter. */
data class ShotPacingRecord(
    val scale: ShotScale,
    val rawComposition: String = "",
    val isFrontStanding: Boolean = false
)

/** Gentle next-shot framing suggestion derived from the previous 1-2 shots in the same chapter. */
data class ShotPacingSuggestion(
    val preferredScale: ShotScale,
    val avoidedScales: Set<ShotScale>,
    val guideTags: String,
    val guideNatural: String,
    val guideZh: String,
    val reason: String
)

/**
 * Tracks shot scales sequentially within a single chapter so consecutive illustrations rotate between
 * close-up, medium interaction, dynamic angle, and wide atmosphere rather than repeating front-facing
 * standing portraits.
 */
class ShotPacingTracker(private val maxHistory: Int = 8) {
    private val lock = Any()
    private val history = ArrayList<ShotPacingRecord>()
    private var currentChapterKey: String? = null

    fun recent(): List<ShotPacingRecord> = synchronized(lock) { history.toList() }

    /** Clears recorded shot scales whenever the caller switches to a different chapter. */
    fun ensureChapter(chapterKey: String) = synchronized(lock) {
        if (currentChapterKey != chapterKey) {
            history.clear()
            currentChapterKey = chapterKey
        }
    }

    fun reset() = synchronized(lock) {
        history.clear()
        currentChapterKey = null
    }

    fun record(compositionText: String, explicitScale: ShotScale? = null): ShotPacingRecord? {
        val scale = explicitScale ?: ShotPacingPlanner.classify(compositionText) ?: return null
        val entry = ShotPacingRecord(
            scale = scale,
            rawComposition = compositionText.trim(),
            isFrontStanding = ShotPacingPlanner.isFrontStandingPose(compositionText)
        )
        synchronized(lock) {
            history += entry
            while (history.size > maxHistory.coerceAtLeast(1)) {
                history.removeAt(0)
            }
        }
        return entry
    }

    fun recordScale(scale: ShotScale, rawComposition: String = "", isFrontStanding: Boolean = false): ShotPacingRecord {
        val entry = ShotPacingRecord(scale, rawComposition.trim(), isFrontStanding)
        synchronized(lock) {
            history += entry
            while (history.size > maxHistory.coerceAtLeast(1)) {
                history.removeAt(0)
            }
        }
        return entry
    }

    fun suggestNext(
        hasMultipleCharacters: Boolean = false,
        explicitUserInstruction: String = ""
    ): ShotPacingSuggestion? = ShotPacingPlanner.suggestNext(
        recent = recent(),
        hasMultipleCharacters = hasMultipleCharacters,
        explicitUserInstruction = explicitUserInstruction
    )

    fun previousCompositionSummaries(limit: Int = 6): List<String> = synchronized(lock) {
        history.takeLast(limit.coerceAtLeast(1)).map { record ->
            ShotPacingPlanner.summarizeComposition(record.scale, record.rawComposition)
        }
    }
}

/**
 * Pure, zero-LLM shot-pacing planner shared by the built-in multi-shot runner, ST director host,
 * and single-shot director prompt builder. Always defers to explicit user composition requests.
 */
object ShotPacingPlanner {
    internal const val GUIDANCE_MARKER = "分镜呼吸感建议"

    private val DYNAMIC_ANGLE_REGEX = Regex(
        """(?<![A-Za-z])(?:over[- ]the[- ]shoulder|dutch\s+angle|tilted\s+frame|low[- ]angle|high[- ]angle|from\s+below|from\s+above|from\s+behind|from\s+side|side\s+profile|side\s+view|bird'?s[- ]eye|worm'?s[- ]eye|foreshortening|dynamic\s+angle|dynamic\s+perspective|back\s+view)(?![A-Za-z])|过肩|俯拍|仰拍|低角度|高角度|斜构图|侧脸|侧面|背影|回眸|俯视|仰视""",
        RegexOption.IGNORE_CASE
    )

    private val WIDE_ATMOSPHERE_REGEX = Regex(
        """(?<![A-Za-z])(?:wide\s+shot|long\s+shot|extreme\s+wide|establishing\s+shot|full\s+scene|panoramic|scenery|landscape|distant\s+view|far\s+away|very\s+wide\s+shot|environmental\s+shot)(?![A-Za-z])|广角|远景|全景|大景|氛围空镜|空镜|环境景|建立镜头""",
        RegexOption.IGNORE_CASE
    )

    private val CLOSE_UP_REGEX = Regex(
        """(?<![A-Za-z])(?:close[- ]?up|extreme\s+close[- ]?up|face\s+focus|eye\s+focus|hand\s+focus|macro|headshot|tight\s+framing|bust\s+shot|portrait)(?![A-Za-z])|特写|近景|大头|眼部特写|手部特写|面部特写|肖像""",
        RegexOption.IGNORE_CASE
    )

    private val MEDIUM_INTERACTION_REGEX = Regex(
        """(?<![A-Za-z])(?:medium\s+shot|medium\s+close[- ]?up|upper\s+body|cowboy\s+shot|waist[- ]?up|two[- ]?shot|half[- ]?body|three[- ]?quarter\s+view|interacting|facing\s+each\s+other)(?![A-Za-z])|中景|半身|腰上|双人互动|对手戏|中近景""",
        RegexOption.IGNORE_CASE
    )

    private val FRONT_STANDING_REGEX = Regex(
        """(?<![A-Za-z])(?:front\s+view|straight[- ]on|facing\s+viewer|looking\s+at\s+viewer|standing\s+still|standing\s+straight|idle\s+pose|character\s+sheet)(?![A-Za-z])|正面|站桩|站立不动|直视镜头|正面半身|正面站姿""",
        RegexOption.IGNORE_CASE
    )

    private val DYNAMIC_POSE_OVERRIDE_REGEX = Regex(
        """(?<![A-Za-z])(?:over[- ]the[- ]shoulder|from\s+below|from\s+above|from\s+behind|from\s+side|side\s+view|dutch\s+angle|running|walking|sitting|kneeling|lying|leaning|hugging|kissing|fighting|reaching)(?![A-Za-z])|过肩|俯拍|仰拍|侧身|背影|奔跑|行走|坐着|跪着|躺着|倚靠|拥抱|亲吻""",
        RegexOption.IGNORE_CASE
    )

    private val DEFAULT_ROTATION = listOf(
        ShotScale.MEDIUM_INTERACTION,
        ShotScale.DYNAMIC_ANGLE,
        ShotScale.WIDE_ATMOSPHERE,
        ShotScale.CLOSE_UP
    )

    /** Classifies free-form framing/camera text into one of the four pacing buckets, or null if unspecified. */
    fun classify(compositionText: String): ShotScale? {
        val text = compositionText.trim()
        if (text.isEmpty()) return null
        return when {
            DYNAMIC_ANGLE_REGEX.containsMatchIn(text) -> ShotScale.DYNAMIC_ANGLE
            WIDE_ATMOSPHERE_REGEX.containsMatchIn(text) -> ShotScale.WIDE_ATMOSPHERE
            CLOSE_UP_REGEX.containsMatchIn(text) -> ShotScale.CLOSE_UP
            MEDIUM_INTERACTION_REGEX.containsMatchIn(text) -> ShotScale.MEDIUM_INTERACTION
            else -> null
        }
    }

    /** True when the description reads like a static front-facing standing portrait. */
    fun isFrontStandingPose(compositionText: String): Boolean {
        val text = compositionText.trim()
        if (text.isEmpty()) return false
        if (DYNAMIC_POSE_OVERRIDE_REGEX.containsMatchIn(text)) return false
        if (FRONT_STANDING_REGEX.containsMatchIn(text)) return true
        val lower = text.lowercase()
        val hasStanding = lower.contains("standing") || text.contains("站立") || text.contains("站着")
        val hasPortraitScale = lower.contains("upper body") || lower.contains("portrait") ||
            text.contains("半身") || text.contains("肖像")
        return hasStanding && hasPortraitScale
    }

    /** True when user instructions or an existing prompt already specify explicit framing/camera composition. */
    fun hasExplicitFraming(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        return classify(trimmed) != null ||
            Regex("""(?<![A-Za-z])(?:full\s+body|camera\s+angle|framing|composition)(?![A-Za-z])|构图|机位|景别|全身""", RegexOption.IGNORE_CASE)
                .containsMatchIn(trimmed)
    }

    /**
     * Suggests a complementary shot scale based on the previous 1-2 shots in the same chapter.
     * Returns null when [explicitUserInstruction] already dictates framing, preserving user control.
     */
    fun suggestNext(
        recent: List<ShotPacingRecord>,
        hasMultipleCharacters: Boolean = false,
        explicitUserInstruction: String = ""
    ): ShotPacingSuggestion? {
        if (hasExplicitFraming(explicitUserInstruction)) return null
        if (recent.isEmpty()) return null

        val last = recent.last()
        val lastTwo = recent.takeLast(2)
        val lastThree = recent.takeLast(3)
        val avoided = LinkedHashSet<ShotScale>()
        avoided += last.scale
        // If any scale appeared twice in the last 3 shots, strongly avoid it again.
        lastThree.groupingBy { it.scale }.eachCount()
            .filterValues { it >= 2 }
            .keys
            .forEach { avoided += it }

        val candidateOrder = candidateOrderAfter(last, lastTwo, hasMultipleCharacters)
        val preferred = candidateOrder.firstOrNull { it !in avoided }
            ?: candidateOrder.firstOrNull { it != last.scale }
            ?: DEFAULT_ROTATION.first { it != last.scale }

        val reason = when {
            last.isFrontStanding -> "上一镜偏正面站姿，建议切换景别与机位以增加呼吸感"
            last.scale == ShotScale.CLOSE_UP -> "上一镜为特写，建议拉开至${preferred.labelZh}"
            last.scale == ShotScale.WIDE_ATMOSPHERE -> "上一镜为广角氛围，建议切回${preferred.labelZh}"
            last.scale == ShotScale.MEDIUM_INTERACTION -> "上一镜为中景互动，建议错开至${preferred.labelZh}"
            else -> "上一镜为动态角度，建议过渡到${preferred.labelZh}"
        }
        val cues = cuesFor(preferred, hasMultipleCharacters)
        return ShotPacingSuggestion(
            preferredScale = preferred,
            avoidedScales = avoided,
            guideTags = cues.tags,
            guideNatural = cues.natural,
            guideZh = cues.zh,
            reason = reason
        )
    }

    /** Formats a gentle Chinese pacing hint for LLM director prompts; returns "" when [suggestion] is null. */
    fun buildGuidanceBlock(
        suggestion: ShotPacingSuggestion?,
        recent: List<ShotPacingRecord> = emptyList()
    ): String {
        if (suggestion == null) return ""
        val avoidedText = suggestion.avoidedScales.joinToString("、") { it.labelZh }
        val historyText = recent.takeLast(2).joinToString(" → ") { it.scale.labelZh }
        return buildString {
            append("【").append(GUIDANCE_MARKER).append("】")
            if (historyText.isNotBlank()) {
                append("前序景别：").append(historyText).append("。")
            }
            append(suggestion.reason).append("（推荐：").append(suggestion.guideZh)
            if (avoidedText.isNotBlank()) {
                append("；尽量避开连续重复：").append(avoidedText)
            }
            append("）。如原文动作或用户明确指定构图，请优先尊重原文与用户要求，并避免无故正面站桩直视镜头。")
        }
    }

    /** Appends pacing guidance to an instruction idempotently without overriding explicit framing. */
    fun appendGuidance(
        instruction: String,
        suggestion: ShotPacingSuggestion?,
        recent: List<ShotPacingRecord> = emptyList()
    ): String {
        val base = instruction.trim()
        if (suggestion == null || hasExplicitFraming(base) || base.contains(GUIDANCE_MARKER)) return base
        val block = buildGuidanceBlock(suggestion, recent)
        if (block.isBlank()) return base
        return listOf(base, block).filter(String::isNotBlank).joinToString("\n\n")
    }

    /**
     * Gently injects framing diversity cues directly into a compiled prompt ONLY when neither the
     * user prompt nor the compiled prompt already defines a shot scale or camera angle.
     * Existing `weight::...::` blocks are preserved untouched via [ImagePromptQuality.mergeUniqueTags].
     */
    fun injectGentleTags(
        prompt: String,
        suggestion: ShotPacingSuggestion?,
        useTags: Boolean = true,
        explicitUserPrompt: String = ""
    ): String {
        val clean = prompt.trim()
        if (clean.isEmpty() || suggestion == null) return clean
        if (hasExplicitFraming(explicitUserPrompt) || hasExplicitFraming(clean)) return clean
        return if (useTags) {
            ImagePromptQuality.mergeUniqueTags(clean, suggestion.guideTags)
        } else {
            val suffix = suggestion.guideNatural.trim()
            if (suffix.isEmpty()) clean
            else if (clean.endsWith('.') || clean.endsWith('!') || clean.endsWith('?')) "$clean $suffix."
            else "$clean, $suffix"
        }
    }

    /** Builds a concise summary label for `BuiltinPlanRequest.previousCompositions`. */
    fun summarizeComposition(scale: ShotScale, raw: String): String {
        val cleaned = raw.trim().replace(Regex("""\s+"""), " ")
        return if (cleaned.isBlank()) scale.name.lowercase()
        else "${scale.name.lowercase()} ($cleaned)"
    }

    private fun candidateOrderAfter(
        last: ShotPacingRecord,
        lastTwo: List<ShotPacingRecord>,
        hasMultipleCharacters: Boolean
    ): List<ShotScale> {
        val recentSet = lastTwo.mapTo(mutableSetOf()) { it.scale }
        val baseOrder = when (last.scale) {
            ShotScale.CLOSE_UP -> if (hasMultipleCharacters) {
                listOf(ShotScale.MEDIUM_INTERACTION, ShotScale.DYNAMIC_ANGLE, ShotScale.WIDE_ATMOSPHERE)
            } else {
                listOf(ShotScale.WIDE_ATMOSPHERE, ShotScale.DYNAMIC_ANGLE, ShotScale.MEDIUM_INTERACTION)
            }
            ShotScale.MEDIUM_INTERACTION -> listOf(
                ShotScale.DYNAMIC_ANGLE,
                ShotScale.WIDE_ATMOSPHERE,
                ShotScale.CLOSE_UP
            )
            ShotScale.WIDE_ATMOSPHERE -> if (hasMultipleCharacters) {
                listOf(ShotScale.MEDIUM_INTERACTION, ShotScale.CLOSE_UP, ShotScale.DYNAMIC_ANGLE)
            } else {
                listOf(ShotScale.CLOSE_UP, ShotScale.DYNAMIC_ANGLE, ShotScale.MEDIUM_INTERACTION)
            }
            ShotScale.DYNAMIC_ANGLE -> if (hasMultipleCharacters) {
                listOf(ShotScale.WIDE_ATMOSPHERE, ShotScale.MEDIUM_INTERACTION, ShotScale.CLOSE_UP)
            } else {
                listOf(ShotScale.WIDE_ATMOSPHERE, ShotScale.CLOSE_UP, ShotScale.MEDIUM_INTERACTION)
            }
        }
        // Prefer scales not seen in either of the last two shots first, then preserve natural rhythm.
        val fresh = baseOrder.filterNot { it in recentSet }
        val fallback = baseOrder.filter { it in recentSet }
        return fresh + fallback
    }

    private data class ScaleCues(val tags: String, val natural: String, val zh: String)

    private fun cuesFor(scale: ShotScale, hasMultipleCharacters: Boolean): ScaleCues = when (scale) {
        ShotScale.CLOSE_UP -> ScaleCues(
            tags = "close-up, expressive focus, shallow depth of field",
            natural = "intimate close-up framing with shallow depth of field focusing on expression or key gesture",
            zh = "特写/细节焦点"
        )
        ShotScale.MEDIUM_INTERACTION -> if (hasMultipleCharacters) {
            ScaleCues(
                tags = "medium shot, cowboy shot, dynamic interaction, side-by-side depth",
                natural = "medium two-shot capturing natural physical interaction and eye contact between characters",
                zh = "双人/多人中景互动"
            )
        } else {
            ScaleCues(
                tags = "medium shot, upper body, candid pose, off-center composition",
                natural = "medium off-center framing showing natural posture and surrounding props",
                zh = "中景自然动作"
            )
        }
        ShotScale.WIDE_ATMOSPHERE -> ScaleCues(
            tags = "wide shot, establishing shot, rich background, atmospheric perspective",
            natural = "wide atmospheric shot framing the characters within the broader environment and lighting",
            zh = "广角环境氛围"
        )
        ShotScale.DYNAMIC_ANGLE -> ScaleCues(
            tags = if (hasMultipleCharacters) "over-the-shoulder, dynamic angle, depth of field"
            else "from side, low angle, dynamic angle, depth of field",
            natural = if (hasMultipleCharacters) {
                "over-the-shoulder dynamic perspective creating cinematic depth across the scene"
            } else {
                "cinematic side profile or subtle low-angle perspective avoiding a flat front-facing pose"
            },
            zh = if (hasMultipleCharacters) "过肩/动态透视" else "侧视角/俯仰动态机位"
        )
    }
}
