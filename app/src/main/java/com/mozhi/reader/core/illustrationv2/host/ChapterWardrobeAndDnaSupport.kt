package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.containsHan

/**
 * Shared helpers for keeping English outfit/DNA tags intact when Chinese descriptions coexist,
 * pre-resolving character appearances before synchronous `$` marker expansion, and consulting
 * VN wardrobe outfits during chapter auto-illustration.
 */
internal object ChapterWardrobeAndDnaSupport {

    /**
     * Picks the best outfit prompt for [outfit]:
     * - Multilingual backends can use [HostOutfit.detail] directly.
     * - English-only backends prefer [HostOutfit.positive] when non-blank and free of Han chars,
     *   falling back to [HostOutfit.detail] only when it contains no Han chars.
     */
    fun resolveOutfitEnglishPrompt(outfit: HostOutfit, multilingual: Boolean): String {
        if (multilingual) {
            return outfit.detail.trim().ifBlank { outfit.positive.trim() }
        }
        val pos = outfit.positive.trim()
        if (pos.isNotEmpty() && !pos.containsHan()) return pos
        val detail = outfit.detail.trim()
        if (detail.isNotEmpty() && !detail.containsHan()) return detail
        // Extract non-Han comma-separated fragments from positive/detail only if positive was mixed.
        return extractEnglishTags(pos.ifBlank { "" })
    }

    /** Extracts pure ASCII/non-Han comma-separated tags without touching Chinese prose. */
    fun extractEnglishTags(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.split(',', '，', '\n')
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.containsHan() }
            .joinToString(", ")
    }

    /**
     * Pre-resolves Han character appearances via [BuiltinCharacterDnaSupport] inside a suspend
     * context so synchronous `expandDollarMarkers` never silently drops Chinese DNA.
     */
    suspend fun preResolveEnglishAppearances(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        characters: List<HostCharacter>,
        selections: List<HostCharacterSelection>,
        multilingual: Boolean
    ): Map<String, String> {
        if (multilingual || characters.isEmpty()) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (character in characters) {
            val selectedAppearanceId = selections.firstOrNull { it.characterKey == character.key }?.appearanceId
            val look = character.appearances.firstOrNull { it.id == selectedAppearanceId }
                ?: character.appearances.firstOrNull() ?: continue
            val existingTags = look.tags.trim()
            if (existingTags.isNotBlank() && !existingTags.containsHan()) {
                out[character.key] = existingTags
                continue
            }
            val resolved = runCatching {
                BuiltinCharacterDnaSupport.resolveEnglishAppearanceTags(runtime, bookId, character.key, look)
            }.getOrDefault("").trim()
            if (resolved.isNotEmpty() && !resolved.containsHan()) {
                out[character.key] = resolved
            }
        }
        return out
    }

    /**
     * Resolves VN wardrobe outfit fallbacks for characters in [characters] when no explicit outfit
     * is selected and NSFW mode is off. Safe against missing/mocked consistency repositories.
     */
    suspend fun resolveWardrobeFallbacks(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        chapterIndex: Int,
        characters: List<HostCharacter>,
        selections: List<HostCharacterSelection>,
        sourceText: String,
        chapterTitle: String,
        isNsfw: Boolean,
        multilingual: Boolean
    ): Map<String, String> {
        if (isNsfw || characters.isEmpty()) return emptyMap()
        val selectionByKey = selections.associateBy { it.characterKey }
        val out = linkedMapOf<String, String>()
        for (character in characters) {
            if (selectionByKey[character.key]?.outfitId != null) continue
            val raw = runCatching {
                runtime.consistency.wardrobeOutfitPrompt(
                    bookId, chapterIndex, character.key, character.name, sourceText, chapterTitle
                )
            }.getOrNull().orEmpty().trim()
            if (raw.isEmpty()) continue
            val usable = if (multilingual) raw else raw.takeUnless { it.containsHan() }.orEmpty()
            if (usable.isNotEmpty()) out[character.key] = usable
        }
        return out
    }

    /** Resolves one character's active outfit (explicit selection preferred, VN wardrobe fallback otherwise). */
    suspend fun resolveCharacterOutfit(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        chapterIndex: Int,
        character: HostCharacter,
        selectedOutfit: HostOutfit?,
        sourceText: String,
        chapterTitle: String,
        isNsfw: Boolean,
        multilingual: Boolean
    ): String {
        if (isNsfw) return ""
        if (selectedOutfit != null) {
            val fromSelected = resolveOutfitEnglishPrompt(selectedOutfit, multilingual)
            if (fromSelected.isNotEmpty()) return fromSelected
        }
        val raw = runCatching {
            runtime.consistency.wardrobeOutfitPrompt(
                bookId, chapterIndex, character.key, character.name, sourceText, chapterTitle
            )
        }.getOrNull().orEmpty().trim()
        return if (multilingual) raw else raw.takeUnless { it.containsHan() }.orEmpty()
    }
}
