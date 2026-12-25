package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.StylePreset as ArtStylePreset
import com.mozhi.reader.core.illustration.vision.composeStyleNegative
import com.mozhi.reader.core.illustration.vision.composeStylePrompt

/** Framing presets supported by one-tap character anchor portrait generation. */
enum class AnchorPortraitFraming(
    val width: Int,
    val height: Int,
    val framingTags: String,
    val naturalFraming: String,
    val framingNegativeTags: String
) {
    /** Upper-body clear front face portrait, recommended for face-lock stability. */
    BUST_FACE_LOCK(
        width = CharacterAnchorPortraitPrompts.DEFAULT_WIDTH,
        height = CharacterAnchorPortraitPrompts.DEFAULT_HEIGHT,
        framingTags = "portrait, upper body, bust shot, facing viewer, looking at viewer, straight-on, front view, clear face, sharp focus, centered",
        naturalFraming = "upper-body front portrait, facing viewer directly, clear focused face, centered composition",
        framingNegativeTags = "from behind, back view, profile, side view, looking away, face obscured, cut off head"
    ),

    /** Full-body neutral standing reference sheet. */
    FULL_BODY_STANDING(
        width = CharacterAnchorPortraitPrompts.DEFAULT_WIDTH,
        height = CharacterAnchorPortraitPrompts.DEFAULT_HEIGHT,
        framingTags = "full body, standing, neutral pose, facing viewer, looking at viewer, straight-on, front view, arms at sides, centered, head to toe",
        naturalFraming = "full-body standing character reference, neutral front-facing pose, head to toe fully visible, centered composition",
        framingNegativeTags = "from behind, back view, profile, side view, looking away, cropped legs, cut off feet, out of frame head"
    );

    val sizeString: String
        get() = "${width}x${height}"
}

/** Result of compiling a clean character anchor reference portrait prompt. */
data class CompiledAnchorPortraitPrompt(
    val framing: AnchorPortraitFraming,
    val positive: String,
    val negative: String,
    val size: String,
    val usedChineseFallback: Boolean = false,
    val strippedTokens: List<String> = emptyList()
)

/**
 * Compiles clean, single-subject, front-facing character anchor portrait prompts from
 * [LookSpec] permanent traits and the book's active [StylePreset].
 *
 * Strips story-specific actions, multi-character interactions, conflicting camera angles,
 * and busy scenery while preserving permanent identity traits (hair, eyes, face marks, build).
 */
object CharacterAnchorPortraitPrompts {
    const val DEFAULT_WIDTH = 832
    const val DEFAULT_HEIGHT = 1216
    const val DEFAULT_SIZE = "${DEFAULT_WIDTH}x${DEFAULT_HEIGHT}"

    private const val CLEAN_BACKGROUND_TAGS =
        "simple background, plain background, light neutral background, soft even lighting, clean studio lighting, no shadows on face"
    private const val CLEAN_BACKGROUND_NATURAL =
        "plain clean light neutral background, soft even studio lighting, clear facial detail, no clutter"

    const val DEFAULT_CLEAN_NEGATIVE =
        "multiple people, 2girls, 2boys, multiple girls, multiple boys, crowd, duo, couple, group, " +
            "background characters, complex background, busy background, cluttered background, " +
            "harsh shadows, dramatic dark lighting, motion blur, blurry face, out of focus, cropped head, " +
            "bad anatomy, bad proportions, bad hands, extra digits, missing fingers, fused fingers, " +
            "extra limbs, missing limbs, malformed limbs, deformed, watermark, text, signature, logo, " +
            "speech bubble, comic, panel, border, frame, lowres, worst quality, bad quality, jpeg artifacts"

    /**
     * Compiles a portrait prompt, invoking [translateToEnglishTags] only when the character has
     * no usable English [LookSpec.tags] and has a Chinese description in [LookSpec.natural].
     */
    suspend fun compileWithTranslator(
        look: LookSpec,
        framing: AnchorPortraitFraming = AnchorPortraitFraming.BUST_FACE_LOCK,
        stylePreset: ArtStylePreset? = null,
        defaultOutfit: String = "",
        gender: String = CharacterCardMeta.GENDER_UNSPECIFIED,
        useTagDialect: Boolean = true,
        requestedSize: String = framing.sizeString,
        translateToEnglishTags: suspend (LookSpec) -> String
    ): CompiledAnchorPortraitPrompt {
        val existingTags = look.tags.trim()
        val hasEnglishTags = existingTags.isNotBlank() && !existingTags.containsHan()
        val translated = if (!hasEnglishTags && (look.natural.containsHan() || existingTags.containsHan())) {
            val lookupLook = if (look.natural.containsHan()) look else look.copy(natural = existingTags)
            translateToEnglishTags(lookupLook).trim()
        } else {
            ""
        }
        return compile(
            look = look,
            framing = framing,
            stylePreset = stylePreset,
            defaultOutfit = defaultOutfit,
            gender = gender,
            translatedAppearanceTags = translated,
            useTagDialect = useTagDialect,
            requestedSize = requestedSize
        )
    }

    /** Pure synchronous prompt compilation, safe for JVM unit tests without network or Android. */
    fun compile(
        look: LookSpec,
        framing: AnchorPortraitFraming = AnchorPortraitFraming.BUST_FACE_LOCK,
        stylePreset: ArtStylePreset? = null,
        defaultOutfit: String = "",
        gender: String = CharacterCardMeta.GENDER_UNSPECIFIED,
        translatedAppearanceTags: String = "",
        useTagDialect: Boolean = true,
        requestedSize: String = framing.sizeString
    ): CompiledAnchorPortraitPrompt {
        val existingTags = look.tags.trim()
        val translated = translatedAppearanceTags.trim()
        val natural = look.natural.trim()

        val chosenAppearance: String
        val usedChineseFallback: Boolean
        when {
            existingTags.isNotBlank() && !existingTags.containsHan() -> {
                chosenAppearance = existingTags
                usedChineseFallback = false
            }
            translated.isNotBlank() && !translated.containsHan() -> {
                chosenAppearance = translated
                usedChineseFallback = false
            }
            existingTags.isNotBlank() -> {
                chosenAppearance = existingTags
                usedChineseFallback = existingTags.containsHan()
            }
            else -> {
                chosenAppearance = natural
                usedChineseFallback = natural.containsHan()
            }
        }

        val (cleanAppearance, strippedFromLook) = stripStoryNoise(chosenAppearance)
        val (cleanOutfit, strippedFromOutfit) = if (defaultOutfit.isNotBlank() && !defaultOutfit.containsHan()) {
            stripStoryNoise(defaultOutfit)
        } else {
            "" to emptyList()
        }
        val effectiveOutfit = when {
            cleanOutfit.isNotBlank() -> cleanOutfit
            defaultOutfit.isNotBlank() && useTagDialect.not() -> stripStoryNoise(defaultOutfit).first
            else -> ""
        }

        val stylePrefix = stylePreset?.let(::composeStylePrompt).orEmpty()
        val styleNegative = stylePreset?.let(::composeStyleNegative).orEmpty()
        val subjectTag = subjectTagsFor(gender)
        val effectiveSize = requestedSize.trim().ifBlank { DEFAULT_SIZE }

        val positive = if (useTagDialect) {
            val sanitizedAppearance = sanitizeIfEnglish(cleanAppearance)
            val sanitizedOutfit = sanitizeIfEnglish(effectiveOutfit)
            ImagePromptQuality.mergeUniqueTags(
                stylePrefix,
                subjectTag,
                framing.framingTags,
                sanitizedAppearance,
                sanitizedOutfit,
                CLEAN_BACKGROUND_TAGS
            )
        } else {
            listOf(
                stylePrefix.takeIf(String::isNotBlank)?.let { "Style: $it" }.orEmpty(),
                "Single character reference sheet ($subjectTag)",
                framing.naturalFraming,
                cleanAppearance,
                effectiveOutfit.takeIf(String::isNotBlank)?.let { "Default outfit: $it" }.orEmpty(),
                CLEAN_BACKGROUND_NATURAL
            ).filter(String::isNotBlank).joinToString(", ")
        }

        val negative = ImagePromptQuality.mergeUniqueTags(
            DEFAULT_CLEAN_NEGATIVE,
            framing.framingNegativeTags,
            styleNegative
        )

        return CompiledAnchorPortraitPrompt(
            framing = framing,
            positive = positive,
            negative = negative,
            size = effectiveSize,
            usedChineseFallback = usedChineseFallback,
            strippedTokens = (strippedFromLook + strippedFromOutfit).distinct()
        )
    }

    /**
     * Removes story actions, multi-character interaction words, conflicting camera angles,
     * and busy background/weather tokens while preserving permanent appearance descriptors.
     *
     * Respects `::...::` NovelAI weight blocks and supports both English and CJK delimiters.
     */
    fun stripStoryNoise(raw: String): Pair<String, List<String>> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "" to emptyList()
        val tokens = splitAppearanceTokens(trimmed)
        val kept = mutableListOf<String>()
        val stripped = mutableListOf<String>()
        for (token in tokens) {
            if (isStoryNoiseToken(token)) {
                stripped += token
            } else {
                kept += token
            }
        }
        return kept.joinToString(", ") to stripped
    }

    private fun sanitizeIfEnglish(text: String): String {
        val clean = text.trim()
        if (clean.isEmpty() || clean.containsHan()) return clean
        return runCatching { ImageClientSupport.sanitizeEnglishTags(clean) }.getOrDefault(clean)
    }

    private fun subjectTagsFor(gender: String): String = when (gender.trim().uppercase()) {
        CharacterCardMeta.GENDER_FEMALE -> "1girl, solo"
        CharacterCardMeta.GENDER_MALE -> "1boy, solo"
        else -> "solo"
    }

    private fun splitAppearanceTokens(input: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var weighted = false
        var index = 0
        while (index < input.length) {
            if (input.startsWith("::", index)) {
                weighted = !weighted
                current.append("::")
                index += 2
                continue
            }
            val ch = input[index]
            if (!weighted && ch in SPLIT_DELIMITERS) {
                val piece = current.toString().trim()
                if (piece.isNotEmpty()) parts += piece
                current.clear()
            } else {
                current.append(ch)
            }
            index++
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty()) parts += tail
        return parts
    }

    private fun isStoryNoiseToken(token: String): Boolean {
        val normalized = token.trim()
            .replace(WEIGHT_PREFIX_REGEX, "")
            .replace("::", "")
            .trim()
            .lowercase()
        if (normalized.isEmpty()) return true
        if (MULTI_CHAR_COUNT_REGEX.containsMatchIn(normalized)) return true
        if (ENGLISH_NOISE_PHRASES.any { it in normalized }) return true
        if (ENGLISH_NOISE_WORD_REGEX.containsMatchIn(normalized)) return true
        if (CJK_NOISE_KEYWORDS.any { it in normalized }) return true
        return false
    }

    private val SPLIT_DELIMITERS = charArrayOf(',', '，', '、', ';', '；', '\n', '\r')
    private val WEIGHT_PREFIX_REGEX = Regex("^(?:[-+]?\\d+(?:\\.\\d+)?\\s*::\\s*)+")
    private val MULTI_CHAR_COUNT_REGEX = Regex("\\b(?:[2-9]|\\d{2,})\\s*(?:girls?|boys?|others?|people|persons?|characters?)\\b")

    private val ENGLISH_NOISE_PHRASES = listOf(
        "multiple girls", "multiple boys", "multiple people", "multiple characters",
        "multiple views", "background characters", "holding hands", "looking back",
        "turning around", "from behind", "from above", "from below", "from side",
        "dutch angle", "wide shot", "long shot", "establishing shot", "medium shot",
        "bird's eye", "worm's eye", "close-up", "extreme close-up", "closeup",
        "upper body", "full body", "cowboy shot", "headshot", "face focus",
        "side view", "back view", "dynamic pose", "action pose", "battle scene",
        "running away", "lying down", "on bed", "on floor", "on ground",
        "in forest", "in rain", "in snow", "in crowd", "at night", "dark alley",
        "speech bubble", "comic panel", "split screen"
    )

    private val ENGLISH_NOISE_WORD_REGEX = Regex(
        "\\b(?:" +
            "crowd|duo|couple|group|everyone|together|hugging|kissing|embracing|cuddling|" +
            "running|sprinting|walking|jumping|leaping|flying|falling|chasing|dodging|" +
            "fighting|attacking|slashing|shooting|aiming|casting|kneeling|crouching|" +
            "squatting|lying|sleeping|reclining|crying|weeping|screaming|shouting|" +
            "wounded|bleeding|combat|battle|explosion|rainy|snowing|blizzard|" +
            "portrait|pov|blurry|motion_blur|backlighting|silhouette" +
            ")\\b"
    )

    private val CJK_NOISE_KEYWORDS = listOf(
        "多人", "人群", "两人", "二人", "拥抱", "牵手", "亲吻", "相拥", "打斗", "对峙",
        "奔跑", "快跑", "跳跃", "跃起", "飞翔", "坠落", "跌倒", "战斗", "攻击", "挥剑",
        "拔刀", "射击", "施法", "追逐", "躲避", "哭泣", "流泪", "尖叫", "大喊", "跪着",
        "蹲着", "躺着", "卧床", "睡着", "回头", "背影", "背对", "侧脸", "俯视", "仰视",
        "远景", "全景", "特写", "全身", "半身", "肖像", "受伤", "流血", "鲜血", "爆炸",
        "暴雨", "风雪", "人群中", "黑夜中", "战斗姿态", "动态姿势"
    )
}
