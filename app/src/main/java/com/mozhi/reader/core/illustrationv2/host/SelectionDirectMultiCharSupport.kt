package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.NsfwPromptSanitizer

/** Result of splitting a multi-character selection-direct shot into native per-character slots. */
internal data class SplitMultiCharResult(
    val characterPrompts: List<String>,
    val characterCenters: List<String>,
    val characterNegativePrompts: List<String>
)

/**
 * Splits multi-character selection-direct shots into native NovelAI/compatible character prompt
 * slots with balanced horizontal center coordinates so two or more characters do not bleed traits.
 */
internal object SelectionDirectMultiCharSupport {
    private val CHARACTER_LINE_REGEX = Regex("""^(?:CHARACTER|CHAR)\s*\d*\s*[:：]\s*(.+)$""", RegexOption.IGNORE_CASE)

    fun split(
        scene: String,
        characters: List<CharacterSnapshot>,
        capabilities: ImageCapabilities,
        isNsfw: Boolean,
        useTags: Boolean
    ): SplitMultiCharResult {
        if (!capabilities.perCharacterPrompt || characters.size < 2 || capabilities.maxCharacters < 2) {
            return SplitMultiCharResult(emptyList(), emptyList(), emptyList())
        }
        val active = characters.take(capabilities.maxCharacters.coerceAtLeast(2))
        val explicitSlots = extractExplicitCharacterLines(scene, active.size)
        val rawPrompts = if (explicitSlots.size >= 2) {
            explicitSlots
        } else {
            active.map { snapshot -> buildSnapshotSlot(snapshot, isNsfw, useTags, capabilities.multilingual) }
        }
        val cleaned = rawPrompts.map { raw -> sanitizeSlot(raw, capabilities, useTags) }
        if (cleaned.count(String::isNotBlank) < 2) {
            return SplitMultiCharResult(emptyList(), emptyList(), emptyList())
        }
        val finalPrompts = cleaned.filter(String::isNotBlank).take(capabilities.maxCharacters)
        val centers = balancedCenters(finalPrompts.size)
        return SplitMultiCharResult(
            characterPrompts = finalPrompts,
            characterCenters = centers,
            characterNegativePrompts = emptyList()
        )
    }

    internal fun balancedCenters(count: Int): List<String> = when {
        count <= 0 -> emptyList()
        count == 1 -> listOf("0.5,0.5")
        count == 2 -> listOf("0.3,0.5", "0.7,0.5")
        count == 3 -> listOf("0.2,0.5", "0.5,0.5", "0.8,0.5")
        else -> (0 until count).map { idx ->
            val x = 0.15 + (0.70 * idx / (count - 1).coerceAtLeast(1))
            "%.1f,0.5".format(java.util.Locale.ROOT, x)
        }
    }

    private fun extractExplicitCharacterLines(scene: String, maxCount: Int): List<String> =
        scene.lineSequence()
            .mapNotNull { line -> CHARACTER_LINE_REGEX.find(line.trim())?.groupValues?.get(1)?.trim() }
            .filter(String::isNotBlank)
            .take(maxCount)
            .toList()

    private fun buildSnapshotSlot(
        snapshot: CharacterSnapshot,
        isNsfw: Boolean,
        useTags: Boolean,
        multilingual: Boolean
    ): String {
        val baseApp = when {
            isNsfw && snapshot.outfitSplitActive -> snapshot.permanentAppearance.ifBlank { snapshot.appearance }
            isNsfw -> NsfwPromptSanitizer.stripWardrobeTokens(snapshot.appearance, tags = useTags && !snapshot.appearance.containsHan())
            else -> snapshot.appearance
        }.trim()
        val wardrobe = if (isNsfw) "" else snapshot.wardrobe.trim()
        val parts = listOf(baseApp, wardrobe).filter { it.isNotBlank() && (multilingual || !it.containsHan()) }
        return parts.joinToString(", ")
    }

    private fun sanitizeSlot(raw: String, capabilities: ImageCapabilities, useTags: Boolean): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val sanitized = if (!capabilities.multilingual) {
            if (useTags) runCatching { ImageClientSupport.sanitizeEnglishTags(trimmed) }.getOrDefault("")
            else trimmed.takeUnless { it.containsHan() }.orEmpty()
        } else trimmed
        val limit = capabilities.maxCharacterPromptChars
        return if (limit != null && sanitized.length > limit) sanitized.take(limit).trimEnd(',', ' ') else sanitized
    }
}
