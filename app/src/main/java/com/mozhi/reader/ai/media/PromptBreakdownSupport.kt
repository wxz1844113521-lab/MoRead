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

    fun parse(
        rawPrompt: String,
        recipeJson: String? = null,
        extraStylePrefixes: List<String> = emptyList()
    ): PromptBreakdown {
        val recipe = recipeJson?.takeIf(String::isNotBlank)?.let {
            runCatching { ImageRecipeCodec.decode(it) }.getOrNull()
        }
        val basePrompt = rawPrompt.trim().ifBlank { recipe?.promptOverride.orEmpty().trim() }
        val configuredPrefixRaw = buildList {
            add(DirectorPresets.DEFAULT_QUALITY_PREFIX)
            if (recipe != null) {
                add(recipe.style.fixedPositive)
                add(recipe.style.tags)
                add(recipe.style.natural)
            }
            addAll(extraStylePrefixes)
        }.filter(String::isNotBlank)
        val configuredPrefixTokens = buildSet {
            addAll(KNOWN_QUALITY_TOKENS)
            configuredPrefixRaw.forEach { raw ->
                addAll(expandedPrefixTokens(raw))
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
        // Weight-aware split keeps `weight::ginhaha, atdan, hoprosuke::` intact as one block.
        val tokens = splitWeightAwareTokens(trimmed)
        if (tokens.size <= 1) return "" to trimmed
        val prefix = ArrayList<String>()
        val remainder = ArrayList<String>()
        var scanningPrefix = true
        for (token in tokens) {
            val isPrefix = isStyleOrQualityBlock(token, knownPrefixTokens)
            if (scanningPrefix && isPrefix) {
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

    private fun isStyleOrQualityBlock(token: String, knownPrefixTokens: Set<String>): Boolean {
        val norm = normalizeToken(token)
        if (isSingleStyleOrQualityToken(norm, knownPrefixTokens)) return true
        // For multi-artist weight blocks like `::ginhaha, atdan, hoprosuke::` or `1.2::artist:a, artist:b::`,
        // treat the entire block as style prefix if every sub-token inside it is a known prefix/artist/year tag.
        val innerParts = stripWeightWrapper(token)
            .split(',', '，')
            .map(::normalizeToken)
            .filter(String::isNotBlank)
        return innerParts.size > 1 && innerParts.all { isSingleStyleOrQualityToken(it, knownPrefixTokens) }
    }

    private fun isSingleStyleOrQualityToken(norm: String, knownPrefixTokens: Set<String>): Boolean =
        norm in knownPrefixTokens ||
            norm.startsWith("artist:") ||
            norm.contains("::artist:") ||
            norm.contains("artist_collaboration") ||
            isYearTag(norm)

    /** Expands a prefix string into normalized whole-block AND inner comma sub-tokens. */
    private fun expandedPrefixTokens(raw: String): Set<String> = buildSet {
        splitWeightAwareTokens(raw).forEach { block ->
            val normBlock = normalizeToken(block)
            if (normBlock.isNotEmpty()) add(normBlock)
            stripWeightWrapper(block)
                .split(',', '，')
                .map(::normalizeToken)
                .filter(String::isNotBlank)
                .forEach(::add)
        }
    }

    /**
     * Splits comma-separated tags without breaking `weight::a, b::` or leading `::a, b::` blocks.
     * Reuses [promptWords] so behavior stays consistent across the prompt pipeline.
     */
    private fun splitWeightAwareTokens(raw: String): List<String> =
        promptWords(raw).map { it.value.trim() }.filter(String::isNotBlank)

    private fun stripWeightWrapper(token: String): String =
        token.trim()
            .replace(Regex("^(?:-?\\d+(?:\\.\\d+)?::|::)+"), "")
            .replace(Regex("::+$"), "")
            .trim()

    private fun normalizeToken(token: String): String =
        stripWeightWrapper(token)
            .lowercase()
            .replace(Regex("^\\[+|\\]+$"), "")
            .replace(Regex("^\\(+|\\)+$"), "")
            .replace(Regex("^\\{+|\\}+$"), "")
            .replace(Regex(":\\d+(?:\\.\\d+)?$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun isYearTag(norm: String): Boolean =
        Regex("^year[\\s_]+20\\d{2}$").matches(norm)
}
