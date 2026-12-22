package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.director.DirectorPresets

/**
 * Splits a persisted illustration prompt + recipe into human-readable categories so the prompt
 * viewer dialog highlights the model-generated scene/character prompts while collapsing fixed
 * quality/artist prefixes and negative prompts.
 */
data class PromptBreakdown(
    val scenePrompt: String,
    val characterPrompts: List<String>,
    val stylePrefix: String,
    val negativePrompt: String,
    val modelLabel: String = "",
    val sizeLabel: String = "",
    val seedLabel: String = ""
)

object PromptBreakdownSupport {
    private val KNOWN_QUALITY_TOKENS = setOf(
        "masterpiece", "best quality", "very aesthetic", "absurdres",
        "amazing quality", "high quality", "newest", "detailed",
        "ultra detailed", "extremely detailed", "highres"
    )

    fun parse(rawPrompt: String, recipeJson: String? = null): PromptBreakdown {
        val recipe = recipeJson?.takeIf(String::isNotBlank)?.let {
            runCatching { ImageRecipeCodec.decode(it) }.getOrNull()
        }
        val basePrompt = rawPrompt.trim().ifBlank { recipe?.promptOverride.orEmpty().trim() }
        val configuredPrefixTokens = buildSet {
            addAll(splitTokens(DirectorPresets.DEFAULT_QUALITY_PREFIX).map(::normalizeToken))
            addAll(KNOWN_QUALITY_TOKENS)
            if (recipe != null) {
                addAll(splitTokens(recipe.style.fixedPositive).map(::normalizeToken))
                addAll(splitTokens(recipe.style.tags).map(::normalizeToken))
                addAll(splitTokens(recipe.style.natural).map(::normalizeToken))
            }
        }
        val (stylePrefix, scenePrompt) = splitPrefixAndScene(basePrompt, configuredPrefixTokens)
        val characterPrompts = recipe?.frozenCharacterPrompts
            .orEmpty()
            .map(String::trim)
            .filter(String::isNotBlank)
        val negativePrompt = recipe?.style?.negative.orEmpty().trim()
        val modelLabel = recipe?.backend.orEmpty().trim()
        val sizeLabel = recipe?.size.orEmpty().trim()
        val seedLabel = recipe?.seed?.toString().orEmpty()
        return PromptBreakdown(
            scenePrompt = scenePrompt,
            characterPrompts = characterPrompts,
            stylePrefix = stylePrefix,
            negativePrompt = negativePrompt,
            modelLabel = modelLabel,
            sizeLabel = sizeLabel,
            seedLabel = seedLabel
        )
    }

    private fun splitPrefixAndScene(raw: String, knownPrefixTokens: Set<String>): Pair<String, String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "" to ""
        // Natural-language prose without commas is kept whole as scene prompt.
        val tokens = splitTokens(trimmed)
        if (tokens.size <= 1) return "" to trimmed
        val prefix = ArrayList<String>()
        val remainder = ArrayList<String>()
        var scanningPrefix = true
        for (token in tokens) {
            val norm = normalizeToken(token)
            val isArtistOrQuality = norm in knownPrefixTokens ||
                norm.startsWith("artist:") ||
                norm.contains("::artist:") ||
                norm.contains("artist_collaboration") ||
                isYearTag(norm)
            if (scanningPrefix && isArtistOrQuality) {
                prefix += token
            } else {
                scanningPrefix = false
                remainder += token
            }
        }
        // Never leave the scene prompt completely empty when every token matched a style prefix.
        if (remainder.isEmpty()) return "" to trimmed
        return prefix.joinToString(", ") to remainder.joinToString(", ")
    }

    private fun splitTokens(raw: String): List<String> =
        raw.split(',', '，').map(String::trim).filter(String::isNotBlank)

    private fun normalizeToken(token: String): String =
        token.lowercase()
            .replace(Regex("^-?\\d+(?:\\.\\d+)?::"), "")
            .replace(Regex("::$"), "")
            .replace(Regex("^\\(+|\\)+$"), "")
            .replace(Regex(":\\d+(?:\\.\\d+)?$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun isYearTag(norm: String): Boolean =
        Regex("^year\\s+20\\d{2}$").matches(norm)
}
