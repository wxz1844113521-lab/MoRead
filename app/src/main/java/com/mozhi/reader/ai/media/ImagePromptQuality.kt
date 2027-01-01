package com.mozhi.reader.ai.media

import kotlinx.serialization.Serializable

/** Normalized [0..1] focal point for per-character spatial placement (e.g. NovelAI v4 `centers`). */
@Serializable
data class SlotCenter(val x: Float = 0.5f, val y: Float = 0.5f) {
    fun clamped(): SlotCenter = SlotCenter(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

/**
 * Per-character scene slot separated from immutable archive identity so multi-character scenes
 * keep each person's pose, outfit, expression, props and screen position cleanly isolated.
 */
@Serializable
data class CharacterSlot(
    val characterKey: String,
    val appearanceDelta: String = "",
    val wardrobe: String = "",
    val pose: String = "",
    val action: String = "",
    val expression: String = "",
    val center: SlotCenter? = null
) {
    fun hasContent(): Boolean =
        listOf(appearanceDelta, wardrobe, pose, action, expression).any(String::isNotBlank)
}

enum class ModelFamily {
    NOVELAI_V4,
    NOVELAI_LEGACY,
    SDXL_ILLUSTRIOUS,
    GENERIC_TAGS,
    NATURAL_LANGUAGE
}

/**
 * Model-family layered anatomy and quality presets.
 * Presets are merged with user negatives unless the user explicitly enables `exactPrompts`/`exactRequest`.
 */
object ImagePromptQuality {
    const val NEGATIVE_NOVELAI_V4 =
        "nsfw, lowres, artistic error, film grain, scan artifacts, worst quality, bad quality, " +
            "jpeg artifacts, very displeasing, chromatic aberration, dithering, halftone, screentone, " +
            "multiple views, logo, too many watermarks, negative space, blank page, " +
            "bad anatomy, bad hands, extra digits, fewer digits, missing fingers, fused fingers, " +
            "extra limbs, missing limbs, malformed limbs, mutated hands, deformed"

    const val NEGATIVE_NOVELAI_V4_SAFE =
        "lowres, artistic error, film grain, scan artifacts, worst quality, bad quality, " +
            "jpeg artifacts, very displeasing, chromatic aberration, dithering, halftone, screentone, " +
            "multiple views, logo, too many watermarks, watermark, text, blurry, " +
            "bad anatomy, bad hands, extra digits, fewer digits, missing fingers, fused fingers, " +
            "extra limbs, missing limbs, malformed limbs, mutated hands, deformed"

    const val NEGATIVE_SDXL_ILLUSTRIOUS =
        "worst quality, low quality, normal quality, lowres, bad anatomy, bad hands, " +
            "missing fingers, extra digit, fewer digits, fused fingers, extra limbs, missing limbs, " +
            "malformed limbs, mutated hands, deformed, text, watermark, signature, logo, jpeg artifacts, blurry"

    const val NEGATIVE_GENERIC_TAGS =
        "lowres, bad anatomy, bad hands, extra digits, fewer digits, extra limbs, missing limbs, " +
            "deformed, worst quality, low quality, watermark, text, blurry"

    fun defaultNegativeFor(family: ModelFamily): String = when (family) {
        ModelFamily.NOVELAI_V4 -> NEGATIVE_NOVELAI_V4_SAFE
        ModelFamily.NOVELAI_LEGACY -> NEGATIVE_GENERIC_TAGS
        ModelFamily.SDXL_ILLUSTRIOUS -> NEGATIVE_SDXL_ILLUSTRIOUS
        ModelFamily.GENERIC_TAGS -> NEGATIVE_GENERIC_TAGS
        ModelFamily.NATURAL_LANGUAGE -> ""
    }

    /**
     * Removes default negative tokens that directly fight explicit positive style cues
     * (e.g. stripping `negative space` for ink-wash/watercolor, `film grain` for vintage/analog).
     * Leaves unrelated negatives and weighted `::...::` blocks untouched.
     */
    fun stripStyleConflictingNegatives(negative: String, positive: String): String {
        if (negative.isBlank() || positive.isBlank()) return negative
        val pos = positive.lowercase()
        val banned = linkedSetOf<String>()
        if (listOf("film grain", "analog", "35mm", "vintage", "retro").any { it in pos }) {
            banned += listOf("film grain", "scan artifacts")
        }
        if (listOf("screentone", "manga", "halftone", "comic", "monochrome").any { it in pos }) {
            banned += listOf("screentone", "halftone", "dithering")
        }
        if (listOf("negative space", "minimalist", "ink wash", "xieyi", "sumi-e", "watercolor", "留白").any { it in pos }) {
            banned += listOf("negative space", "blank page")
        }
        if (listOf("chromatic aberration", "glitch", "cyberpunk").any { it in pos }) {
            banned += "chromatic aberration"
        }
        if (banned.isEmpty()) return negative
        return promptWords(negative)
            .map { it.value.trim() }
            .filter { token -> token.isNotEmpty() && canonicalTagKey(token) !in banned }
            .joinToString(", ")
    }

    /**
     * Split comma-delimited tags without breaking weighted `::...::` groups, deduplicating
     * with normalized keys (case, whitespace, weight formatting, and bare duplicates of a
     * single-tag weighted block) while preserving the first occurrence and its original casing.
     */
    fun mergeUniqueTags(vararg parts: String): String {
        val seenFull = LinkedHashSet<String>()
        val seenWeightedSingle = HashSet<String>()
        val result = ArrayList<String>()
        for (part in parts) {
            if (part.isBlank()) continue
            for (word in promptWords(part)) {
                val value = word.value.trim()
                if (value.isEmpty()) continue
                val key = canonicalTagKey(value)
                if (key.isEmpty() || key in seenFull) continue
                val weightedInner = singleWeightedInnerKey(value)
                if (weightedInner == null && key in seenWeightedSingle) continue
                seenFull += key
                if (weightedInner != null) seenWeightedSingle += weightedInner
                result += value
            }
        }
        return result.joinToString(", ")
    }

    /** Normalized comparison key for tag deduplication (whitespace, casing, numeric weight formatting). */
    fun canonicalTagKey(raw: String): String {
        val trimmed = raw.trim().replace(Regex("""\s+"""), " ")
        if (trimmed.isEmpty()) return ""
        val match = WEIGHT_TAG_REGEX.matchEntire(trimmed)
        if (match != null) {
            val weight = normalizeWeightNumber(match.groupValues[1])
            val inner = match.groupValues[2]
                .split(',', '，')
                .map { normalizePlainTagKey(it) }
                .filter(String::isNotEmpty)
                .joinToString(", ")
            return "$weight::$inner::"
        }
        return normalizePlainTagKey(trimmed)
    }

    private fun singleWeightedInnerKey(raw: String): String? {
        val match = WEIGHT_TAG_REGEX.matchEntire(raw.trim()) ?: return null
        val inner = match.groupValues[2].trim()
        if (inner.isEmpty() || ',' in inner || '，' in inner) return null
        return normalizePlainTagKey(inner).takeIf(String::isNotEmpty)
    }

    private fun normalizePlainTagKey(raw: String): String = raw
        .replace(Regex("""\s*:\s*"""), ":")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .lowercase()

    private fun normalizeWeightNumber(raw: String): String {
        val num = raw.toDoubleOrNull() ?: return raw
        return num.toBigDecimal().stripTrailingZeros().toPlainString()
    }

    private val WEIGHT_TAG_REGEX = Regex("""^(-?\d+(?:\.\d+)?)\s*::\s*([\s\S]*?)\s*::$""")

    /**
     * Merge immutable archive traits with explicit scene-level state.
     * When the passage/slot provides explicit wardrobe, archive clothing tags are dropped to
     * prevent fused/conflicting outfits (e.g. "long dress" + "white pajamas").
     */
    fun mergeCharacterDescription(
        look: LookSpec,
        slot: CharacterSlot?,
        tags: Boolean
    ): String {
        val baseRaw = if (tags) look.tags.ifBlank { look.natural } else look.natural.ifBlank { look.tags }
        if (slot == null) return baseRaw.trim()
        val hasSceneWardrobe = slot.wardrobe.isNotBlank()
        val hasSceneHairState = hairStateHints.any { slot.appearanceDelta.contains(it, ignoreCase = true) }
        val poseAndAction = "${slot.pose} ${slot.action}"
        val hasScenePose = poseKeywords.any { poseAndAction.contains(it, ignoreCase = true) }
        val hasSceneFraming = framingKeywords.any { poseAndAction.contains(it, ignoreCase = true) }
        val filteredBase = if (tags && (hasSceneWardrobe || hasSceneHairState || hasScenePose || hasSceneFraming)) {
            promptWords(baseRaw)
                .map { it.value }
                .filterNot { token ->
                    (hasSceneWardrobe && isWardrobeToken(token)) ||
                        (hasSceneHairState && isHairStateToken(token)) ||
                        (hasScenePose && isPoseToken(token)) ||
                        (hasSceneFraming && isFramingToken(token))
                }
                .joinToString(", ")
        } else {
            baseRaw
        }
        return if (tags) {
            mergeUniqueTags(
                filteredBase,
                slot.appearanceDelta,
                slot.wardrobe,
                slot.pose,
                slot.action,
                slot.expression
            )
        } else {
            buildList {
                if (filteredBase.isNotBlank()) add(filteredBase.trim())
                if (slot.appearanceDelta.isNotBlank()) add(slot.appearanceDelta.trim())
                if (slot.wardrobe.isNotBlank()) add("wearing ${slot.wardrobe.trim()}")
                if (slot.pose.isNotBlank()) add("pose: ${slot.pose.trim()}")
                if (slot.action.isNotBlank()) add(slot.action.trim())
                if (slot.expression.isNotBlank()) add("expression: ${slot.expression.trim()}")
            }.joinToString("; ")
        }
    }

    /** Auto-assign balanced horizontal centers when a multi-character V4 scene lacks explicit coordinates. */
    fun defaultCentersFor(count: Int): List<SlotCenter> = when {
        count <= 0 -> emptyList()
        count == 1 -> listOf(SlotCenter(0.5f, 0.5f))
        count == 2 -> listOf(SlotCenter(0.30f, 0.50f), SlotCenter(0.70f, 0.50f))
        else -> (0 until count).map { i ->
            val margin = 0.16f
            val span = 1f - margin * 2f
            SlotCenter((margin + span * i / (count - 1)).coerceIn(0f, 1f), 0.50f)
        }
    }

    fun isWardrobeToken(token: String): Boolean {
        if (token.isBlank()) return false
        return englishWardrobeRegex.containsMatchIn(token) ||
            cjkWardrobeKeywords.any { token.contains(it) }
    }

    private fun isHairStateToken(token: String): Boolean {
        val lower = token.lowercase()
        return hairStateHints.any { lower.contains(it) }
    }

    private fun isPoseToken(token: String): Boolean {
        val lower = token.lowercase()
        return poseKeywords.any { lower.contains(it) }
    }

    private fun isFramingToken(token: String): Boolean {
        val lower = token.lowercase()
        return framingKeywords.any { lower.contains(it) }
    }

    private val poseKeywords = listOf(
        "standing", "sitting", "seated", "lying", "reclining", "kneeling", "crouching",
        "squatting", "running", "walking", "jumping", "leaning", "bending", "sleeping",
        "floating", "falling", "flying", "fighting", "aiming", "hugging", "looking back",
        "站立", "坐着", "躺着", "跪着", "蹲着", "奔跑", "行走", "倚靠", "睡着"
    )

    private val framingKeywords = listOf(
        "full body", "upper body", "cowboy shot", "close-up", "closeup", "portrait",
        "headshot", "face focus", "wide shot", "long shot", "medium shot", "from above",
        "from below", "from behind", "from side", "全身", "半身", "特写", "肖像", "远景", "近景"
    )

    private val englishWardrobeKeywords = listOf(
        "dress", "gown", "skirt", "shirt", "blouse", "coat", "jacket", "cloak", "cape",
        "robe", "kimono", "hanfu", "yukata", "uniform", "suit", "armor", "armour",
        "sweater", "hoodie", "vest", "pants", "trousers", "jeans", "shorts", "pajamas",
        "nightgown", "bikini", "swimsuit", "apron", "scarf", "gloves", "stockings",
        "tights", "socks", "boots", "shoes", "heels", "hat", "hood", "veil", "outfit",
        "clothes", "clothing", "attire", "wearing"
    )

    private val cjkWardrobeKeywords = listOf(
        "长裙", "连衣裙", "短裙", "衬衫", "外套", "大衣", "斗篷", "披风", "长袍",
        "和服", "汉服", "制服", "校服", "西装", "铠甲", "毛衣", "卫衣", "长裤",
        "短裤", "睡衣", "泳装", "围巾", "手套", "丝袜", "长靴", "鞋子", "帽子",
        "兜帽", "服装", "穿着"
    )

    private val englishWardrobeRegex = Regex(
        """(?<![A-Za-z0-9])(?:${englishWardrobeKeywords.joinToString("|") { Regex.escape(it) }})(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    private val hairStateHints = listOf(
        "ponytail", "twintails", "twin tails", "braid", "braided", "bun", "updo",
        "hair down", "loose hair", "messy hair", "wet hair", "tied hair", "short hair",
        "long hair", "bob cut", "马尾", "双马尾", "编发", "辫子", "盘发", "丸子头", "披发", "湿发", "散开"
    )
}
