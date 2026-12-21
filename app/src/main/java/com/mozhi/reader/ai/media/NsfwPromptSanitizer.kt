package com.mozhi.reader.ai.media

/**
 * Sanitizes character base traits and negative prompts for NSFW illustration scenes:
 * 1. Strips everyday clothing/wardrobe tokens from character base appearance so the uncensored
 *    scene prompt controls nudity/undressing/lingerie without conflicting outfits.
 * 2. Strips accidental censorship negative words (`nsfw`, `nude`, `naked`, `explicit`, etc.) while
 *    preserving all quality and anatomy protection negatives.
 */
object NsfwPromptSanitizer {
    private val NSFW_NEGATIVE_TOKENS = setOf(
        "nsfw", "r18", "r-18", "explicit", "nude", "naked", "nudity", "topless", "bottomless",
        "lewd", "erotic", "hentai", "porn", "pornographic", "uncensored", "sexual", "sex",
        "adult", "mature", "questionable", "18+", "nipples", "pussy", "penis", "breasts"
    )

    private val NSFW_SIGNAL_REGEX = Regex(
        """\b(nsfw|r-?18|explicit|nude|naked|nudity|topless|bottomless|erotic|lewd|uncensored|18\+)\b""",
        RegexOption.IGNORE_CASE
    )

    private val WEIGHT_WRAPPER_REGEX = Regex("""^\s*(?:\d+(?:\.\d+)?\s*::\s*)?(.*?)(?:\s*::)?\s*$""")

    private val CJK_CLOTHING_NOUN =
        "(?:连衣裙|长裙|短裙|裙子|衬衫|外套|大衣|斗篷|披风|长袍|和服|汉服|制服|校服|西装|铠甲|毛衣|卫衣|长裤|短裤|睡衣|泳装|围巾|手套|丝袜|长靴|鞋子|帽子|兜帽|服装|服饰|衣裙)"

    private val CJK_WARDROBE_PHRASE_REGEX = Regex(
        """(?:身着|身穿|穿着|披着|戴着|脚踩|脚穿)[^，,;；。！？\n]*?$CJK_CLOTHING_NOUN(?:(?:与|和|及|、|配)[^，,;；。！？\n]*?(?:$CJK_CLOTHING_NOUN|袜|靴|鞋))*的?"""
    )

    private val ENGLISH_CLOTHING_NOUN =
        "(?:dress|gown|skirt|shirt|blouse|coat|jacket|cloak|cape|robe|kimono|hanfu|yukata|uniform|suit|armor|armour|sweater|hoodie|vest|pants|trousers|jeans|shorts|pajamas|nightgown|bikini|swimsuit|apron|scarf|gloves|stockings|tights|socks|boots|shoes|heels|hat|hood|veil|outfit|clothes|clothing|attire)"

    private val ENGLISH_WARDROBE_PHRASE_REGEX = Regex(
        """\b(?:wearing|dressed\s+in)\s+(?:(?:a|an|the)\s+)?[^,.;\n]*?\b$ENGLISH_CLOTHING_NOUN\b(?:\s*(?:and|with)\s+(?:(?:a|an|the)\s+)?[^,.;\n]*?\b$ENGLISH_CLOTHING_NOUN\b)*""",
        RegexOption.IGNORE_CASE
    )

    fun containsNsfwSignal(text: String): Boolean =
        text.isNotBlank() && NSFW_SIGNAL_REGEX.containsMatchIn(text)

    /** Removes everyday clothing tokens from [prompt] while keeping hair, eyes, face and physique. */
    fun stripWardrobeTokens(prompt: String, tags: Boolean = true): String {
        val raw = prompt.trim()
        if (raw.isEmpty()) return ""
        return if (tags) {
            promptWords(raw)
                .map { it.value.trim() }
                .filter { token -> token.isNotEmpty() && !ImagePromptQuality.isWardrobeToken(stripWeightWrapper(token)) }
                .joinToString(", ")
        } else {
            raw.split(',', '，', ';', '；', '\n', '\r')
                .mapNotNull { clause -> cleanProseClause(clause) }
                .joinToString(", ")
        }
    }

    private fun cleanProseClause(clause: String): String? {
        val trimmed = clause.trim()
        if (trimmed.isEmpty()) return null
        if (!ImagePromptQuality.isWardrobeToken(trimmed)) return trimmed
        val stripped = CJK_WARDROBE_PHRASE_REGEX.replace(trimmed, "")
            .let { ENGLISH_WARDROBE_PHRASE_REGEX.replace(it, "") }
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .trim('的', '与', '和', '及', '、', ',', '，', ';', '；', ' ')
            .trim()
        if (stripped.isEmpty()) return null
        return stripped.takeUnless { ImagePromptQuality.isWardrobeToken(it) }
    }

    /** Removes NSFW-blocking tokens from [negative] while preserving quality and anatomy negatives. */
    fun sanitizeNegativePrompt(negative: String): String {
        val raw = negative.trim()
        if (raw.isEmpty()) return ""
        return promptWords(raw)
            .map { it.value.trim() }
            .filterNot { token ->
                val core = stripWeightWrapper(token).lowercase()
                core in NSFW_NEGATIVE_TOKENS ||
                    core.removePrefix("no ").trim() in NSFW_NEGATIVE_TOKENS
            }
            .joinToString(", ")
    }

    private fun stripWeightWrapper(token: String): String {
        val match = WEIGHT_WRAPPER_REGEX.matchEntire(token.trim()) ?: return token.trim()
        return match.groupValues[1].trim()
    }
}
