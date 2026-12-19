package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity

/** One display row for pending suggestions; [ids] keeps every stored duplicate folded into it. */
internal data class CharacterSuggestionGroup(
    val primary: CharacterSuggestion,
    val ids: List<String>
) {
    val duplicateCount: Int get() = ids.size.coerceAtLeast(1)
}

private data class SuggestionGroupKey(
    val character: String,
    val field: String,
    val start: Int,
    val end: Int
)

/**
 * Folds suggestions that point at the same character, chapter span and field into one
 * display group. The first suggestion stays the representative so the list order is stable.
 */
internal fun groupCharacterSuggestions(
    suggestions: List<CharacterSuggestion>
): List<CharacterSuggestionGroup> {
    val groups = LinkedHashMap<SuggestionGroupKey, MutableList<CharacterSuggestion>>()
    suggestions.forEach { suggestion ->
        val key = SuggestionGroupKey(
            character = suggestion.characterKey?.trim()?.takeIf { it.isNotEmpty() }
                ?: "name:${suggestion.name.trim()}",
            field = suggestion.field.trim(),
            start = suggestion.sourceChapterStart,
            end = suggestion.sourceChapterEnd
        )
        groups.getOrPut(key) { mutableListOf() } += suggestion
    }
    return groups.values.map { members ->
        CharacterSuggestionGroup(
            primary = members.first(),
            ids = members.map { it.id }.distinct()
        )
    }
}

/** 1-based chapter span; a single-chapter source collapses to one chapter instead of "4–4". */
internal data class SuggestionChapterSpan(
    val startChapter: Int,
    val endChapter: Int,
    val isSingle: Boolean
)

internal fun suggestionChapterSpan(sourceChapterStart: Int, sourceChapterEnd: Int): SuggestionChapterSpan {
    val start = sourceChapterStart.coerceAtLeast(0) + 1
    val end = maxOf(start, sourceChapterEnd.coerceAtLeast(0) + 1)
    return SuggestionChapterSpan(start, end, start == end)
}

/**
 * Counts distinct existing characters that already have appearance text and are targeted by an
 * appearance suggestion, i.e. the characters whose fixed appearance a bulk accept may overwrite.
 */
internal fun countExistingFixedAppearanceCharacters(
    suggestions: List<CharacterSuggestion>,
    characters: List<NovelWorkbenchCharacterEntity>
): Int = suggestions.asSequence()
    .filter { it.field == SuggestionFields.APPEARANCE }
    .mapNotNull { suggestion ->
        val key = suggestion.characterKey?.trim().orEmpty()
        val name = suggestion.name.trim()
        characters.firstOrNull { key.isNotEmpty() && it.characterKey == key }
            ?: characters.firstOrNull { name.isNotEmpty() && it.name.trim() == name }
    }
    .filter { it.appearance.isNotBlank() }
    .map { it.characterKey }
    .distinct()
    .count()

/** Card-facing split: one concise Chinese appearance sentence plus collapsed prompt tags. */
internal data class AppearancePresentation(
    val main: String,
    val promptTags: String
)

private val appearanceSeparators = Regex("""[\r\n]+|(?<=[。！？!?；;])""")
private val asciiTagLike = Regex("""^[\x20-\x7E·,;:/()\[\]{}_\-+*#]+$""")

private fun containsHan(text: String): Boolean =
    text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }

internal fun appearancePresentation(raw: String): AppearancePresentation {
    val text = raw.trim()
    if (text.isEmpty()) return AppearancePresentation("", "")
    val segments = text.split(appearanceSeparators).map { it.trim() }.filter { it.isNotEmpty() }
    val main = mutableListOf<String>()
    val tags = mutableListOf<String>()
    segments.forEach { segment ->
        when {
            containsHan(segment) -> main += segment
            segment.any { it.isLetter() } && asciiTagLike.matches(segment) -> tags += segment
            else -> main += segment
        }
    }
    if (main.isEmpty()) return AppearancePresentation(text, "")
    return AppearancePresentation(
        main = main.first(),
        promptTags = tags.joinToString(", ").trim()
    )
}