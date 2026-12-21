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
                .map { it.trim() }
                .filter { clause -> clause.isNotEmpty() && !ImagePromptQuality.isWardrobeToken(clause) }
                .joinToString(", ")
        }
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
