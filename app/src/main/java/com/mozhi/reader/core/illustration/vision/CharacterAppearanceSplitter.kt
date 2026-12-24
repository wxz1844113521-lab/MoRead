package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.media.ImagePromptQuality
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Splits a combined character appearance description into permanent physical traits
 * (hair, eyes, face, build, unique marks) and everyday default outfit / accessories.
 */
object CharacterAppearanceSplitter {
    private val EXTRA_CJK_OUTFIT_KEYWORDS = listOf(
        "身着", "身穿", "穿着", "披着", "戴着", "脚踩", "脚穿", "手持", "手拿", "背着", "腰佩", "腰间挂",
        "发饰", "发簪", "发卡", "发带", "头饰", "耳环", "耳坠", "项链", "颈饰", "项圈", "手链", "手镯", "戒指",
        "胸针", "领结", "领带", "披肩", "马甲", "背心", "腰带", "束腰", "袖", "襟", "袍", "裙", "衫", "衣",
        "裤", "鞋", "靴", "袜", "帽", "巾", "铠", "甲", "扇", "剑", "刀", "杖", "伞", "眼镜", "墨镜", "面具"
    )

    private val EXTRA_EN_OUTFIT_REGEX = Regex(
        """\b(hairpin|ribbon|hair\s+ornament|earring|earrings|necklace|choker|bracelet|ring|brooch|tie|bowtie|belt|corset|cape|cloak|robe|dress|gown|skirt|shirt|blouse|coat|jacket|vest|uniform|armor|armour|suit|pants|trousers|jeans|shorts|stockings|tights|socks|boots|shoes|heels|hat|cap|hood|scarf|gloves|holding|carrying|glasses|sunglasses|mask|sword|staff|umbrella|fan|bag|pouch|outfit|attire|clothes|clothing|wearing|dressed)\b""",
        RegexOption.IGNORE_CASE
    )

    /** Result of splitting a legacy free-text appearance string. */
    data class SplitResult(
        val permanentAppearance: String,
        val defaultOutfit: String
    )

    /**
     * Separates permanent physical appearance from everyday outfit/accessory clauses.
     * Guarantees [permanentAppearance] falls back to the raw input only when every clause would
     * otherwise be classified away (so characters never silently lose their identity traits).
     */
    fun split(raw: String): SplitResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return SplitResult("", "")
        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val permanentParts = mutableListOf<String>()
        val outfitParts = mutableListOf<String>()
        for (line in lines) {
            val clauses = line.split(',', '，', ';', '；', '、', '。')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (clauses.isEmpty()) continue
            val separator = if (line.contains('，') || line.contains('；') || line.contains('。')) "，" else ", "
            val linePerm = mutableListOf<String>()
            val lineOutfit = mutableListOf<String>()
            for (clause in clauses) {
                if (isOutfitClause(clause)) lineOutfit += clause else linePerm += clause
            }
            if (linePerm.isNotEmpty()) permanentParts += linePerm.joinToString(separator)
            if (lineOutfit.isNotEmpty()) outfitParts += lineOutfit.joinToString(separator)
        }
        val permanent = permanentParts.joinToString("\n").trim()
        val outfit = outfitParts.joinToString("\n").trim()
        return SplitResult(permanent, outfit)
    }

    /** Returns true when [clause] primarily describes clothing, headwear accessories, or held props. */
    fun isOutfitClause(clause: String): Boolean {
        val text = clause.trim()
        if (text.isEmpty()) return false
        if (ImagePromptQuality.isWardrobeToken(text)) return true
        if (EXTRA_EN_OUTFIT_REGEX.containsMatchIn(text)) return true
        // Preserve hair/eye traits unless the clause explicitly starts with a clothing verb.
        val hasClothingVerb = text.startsWith("身穿") || text.startsWith("身着") ||
            text.startsWith("穿着") || text.startsWith("披着") || text.startsWith("戴着") ||
            text.startsWith("脚踩") || text.startsWith("脚穿") || text.startsWith("手持") ||
            text.startsWith("手拿") || text.startsWith("背着")
        if (hasClothingVerb) return true
        val looksLikeHairOrEye = (text.contains("发") && !text.contains("发饰") && !text.contains("发簪") &&
            !text.contains("发卡") && !text.contains("发带")) ||
            text.contains("瞳") || text.contains("眼") || text.contains("眉") || text.contains("唇") ||
            text.contains("肤") || text.contains("脸") || text.contains("五官") || text.contains("身材") ||
            text.contains("体态") || text.contains("印记") || text.contains("泪痣") || text.contains("伤疤")
        if (looksLikeHairOrEye && EXTRA_CJK_OUTFIT_KEYWORDS.none { it in setOf("发饰", "发簪", "发卡", "发带") && text.contains(it) }) {
            return false
        }
        return EXTRA_CJK_OUTFIT_KEYWORDS.any { text.contains(it) }
    }

    /**
     * Combines permanent appearance and default outfit for display or prompt injection.
     * When [includeOutfit] is false (NSFW or explicit outfit clear), only permanent traits are returned.
     */
    fun combine(permanentAppearance: String, defaultOutfit: String, includeOutfit: Boolean = true): String {
        val perm = permanentAppearance.trim()
        if (!includeOutfit) return perm
        val outfit = defaultOutfit.trim()
        return listOf(perm, outfit).filter(String::isNotBlank).joinToString("\n")
    }

    /** True when the card has activated physical permanent/outfit split fields. */
    fun isSplitActive(meta: CharacterCardMeta?): Boolean {
        if (meta == null) return false
        return meta.permanentAppearance.isNotBlank() || meta.defaultOutfit.isNotBlank() || meta.outfitCleared
    }

    /**
     * Resolves the effective character appearance string for image generation.
     * - Split active + NSFW or [outfitCleared]: strictly returns `permanentAppearance` (never strips hair/eyes).
     * - Split active + normal: returns `permanentAppearance` + `defaultOutfit`.
     * - Legacy unsplit + NSFW: returns null so caller uses `NsfwPromptSanitizer` fallback.
     */
    fun resolvePromptAppearance(
        legacyAppearance: String,
        meta: CharacterCardMeta?,
        isNsfw: Boolean
    ): ResolvedAppearance {
        if (isSplitActive(meta) && meta != null) {
            val includeOutfit = !isNsfw && !meta.outfitCleared
            val permanent = meta.permanentAppearance.trim()
            val outfit = if (includeOutfit) meta.defaultOutfit.trim() else ""
            val combined = combine(permanent, outfit, includeOutfit = includeOutfit)
            return ResolvedAppearance(
                text = combined,
                permanentOnly = permanent,
                outfit = outfit,
                splitActive = true,
                outfitCleared = meta.outfitCleared
            )
        }
        return ResolvedAppearance(
            text = legacyAppearance.trim(),
            permanentOnly = "",
            outfit = "",
            splitActive = false,
            outfitCleared = false
        )
    }
}

/** Resolved character appearance bundle passed into host character mapping and NSFW routing. */
data class ResolvedAppearance(
    val text: String,
    val permanentOnly: String,
    val outfit: String,
    val splitActive: Boolean,
    val outfitCleared: Boolean
)

/** Portable JSON bundle for exporting and importing a book's unified character cards. */
@Serializable
data class CharacterCardPack(
    val schemaVersion: Int = SCHEMA_VERSION,
    val bookTitle: String = "",
    val exportedAt: Long = 0L,
    val cards: List<CharacterCardPackEntry> = emptyList()
) {
    companion object {
        const val SCHEMA_VERSION = 1
        private val codec = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

        fun encode(pack: CharacterCardPack): String = codec.encodeToString(pack)

        fun decode(raw: String): CharacterCardPack = codec.decodeFromString(raw)
    }
}

@Serializable
data class CharacterCardPackEntry(
    val characterKey: String = "",
    val name: String,
    val aliases: String = "",
    val gender: String = "UNSPECIFIED",
    val permanentAppearance: String = "",
    val defaultOutfit: String = "",
    val outfitCleared: Boolean = false,
    val appearanceLocked: Boolean = false,
    val referenceIds: List<String> = emptyList(),
    val voiceEngine: String = "",
    val voiceId: String = ""
)
