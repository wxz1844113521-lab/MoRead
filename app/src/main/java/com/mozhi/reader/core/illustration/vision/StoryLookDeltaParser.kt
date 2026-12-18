package com.mozhi.reader.core.illustration.vision

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal data class ParsedStoryLookDelta(
    val characterKey: String,
    val add: List<StoryLookTag>,
    val drop: List<String>,
    val note: String
)

@Serializable
private data class RawStoryLookFile(val characters: List<RawStoryLookDelta> = emptyList())

@Serializable
private data class RawStoryLookDelta(
    val name: String = "",
    val add: List<RawStoryLookTag> = emptyList(),
    val drop: List<String> = emptyList(),
    val note: String = ""
)

@Serializable
private data class RawStoryLookTag(val en: String = "", val zh: String = "", val k: String = "look")

private val deltaJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val thinkBlock = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
private val thinkOpen = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)
private val fence = Regex("```(?:json)?", RegexOption.IGNORE_CASE)
private val englishTag = Regex("^[A-Za-z0-9][A-Za-z0-9 _\\-'./()&+]*$")
private val baseSplit = Regex("[,，、;；\\n\\r]+")
private val whitespace = Regex("\\s+")

internal fun isEnglishStoryLookTag(value: String): Boolean =
    value.length in 1..80 && englishTag.matches(value) && value.any { it.isLetter() }

/**
 * Tolerant parser for one model reply: strips `<think>` blocks and code fences, extracts the first
 * JSON object, ignores non-English `add` tags and drops that are absent from the original base look.
 */
internal fun parseStoryLookDeltas(raw: String, characters: List<StoryLookCharacterInput>): List<ParsedStoryLookDelta> {
    val cleaned = fence.replace(thinkOpen.replace(thinkBlock.replace(raw, ""), ""), "").trim()
    val start = cleaned.indexOf('{')
    val end = cleaned.lastIndexOf('}')
    if (start < 0 || end <= start) return emptyList()
    val parsed = runCatching {
        deltaJson.decodeFromString(RawStoryLookFile.serializer(), cleaned.substring(start, end + 1))
    }.getOrNull() ?: return emptyList()
    val byKey = characters.associateBy { it.characterKey }
    val byName = characters.associateBy { it.name.trim().lowercase() }
    val results = linkedMapOf<String, ParsedStoryLookDelta>()
    parsed.characters.forEach { item ->
        val name = item.name.trim()
        val input = byKey[name] ?: byName[name.lowercase()] ?: return@forEach
        if (input.characterKey in results) return@forEach
        val baseTokens = input.baseAppearance.split(baseSplit).map(::normalizeStoryLookToken)
            .filter { it.isNotEmpty() }.toSet()
        val addSeen = mutableSetOf<String>()
        val add = item.add.mapNotNull { tag ->
            val en = tag.en.trim()
            if (!isEnglishStoryLookTag(en)) return@mapNotNull null
            if (!addSeen.add(normalizeStoryLookToken(en))) return@mapNotNull null
            val kind = if (tag.k.trim().equals("outfit", ignoreCase = true)) StoryLookKind.OUTFIT else StoryLookKind.LOOK
            StoryLookTag(en = en, zh = tag.zh.trim().take(40), kind = kind)
        }.take(StoryLookAutoUpdater.MAX_ADD_PER_CHARACTER)
        val dropSeen = mutableSetOf<String>()
        val drop = item.drop.mapNotNull { token ->
            val clean = token.trim()
            val normalized = normalizeStoryLookToken(clean)
            if (normalized.isEmpty() || normalized !in baseTokens || !dropSeen.add(normalized)) return@mapNotNull null
            clean
        }.take(StoryLookAutoUpdater.MAX_DROP_PER_CHARACTER)
        val note = item.note.trim().replace(whitespace, " ").take(80)
        if (add.isEmpty() && drop.isEmpty() && note.isEmpty()) return@forEach
        results[input.characterKey] = ParsedStoryLookDelta(input.characterKey, add, drop, note)
    }
    return results.values.toList()
}

internal fun mergeStoryLookPatch(
    input: StoryLookCharacterInput,
    delta: ParsedStoryLookDelta,
    chapterIndex: Int
): StoryLookPatch? {
    val existing = input.existingPatch
    val addSeen = mutableSetOf<String>()
    val add = (existing?.add.orEmpty() + delta.add)
        .filter { it.en.isNotBlank() && addSeen.add(normalizeStoryLookToken(it.en)) }
        .take(StoryLookAutoUpdater.MAX_ADD_PER_CHARACTER)
    val dropSeen = mutableSetOf<String>()
    val drop = (existing?.drop.orEmpty() + delta.drop)
        .map { it.trim() }.filter { it.isNotEmpty() && dropSeen.add(normalizeStoryLookToken(it)) }
        .take(StoryLookAutoUpdater.MAX_DROP_PER_CHARACTER)
    val note = delta.note.ifBlank { existing?.note.orEmpty() }
    if (add.isEmpty() && drop.isEmpty() && note.isBlank()) return null
    return StoryLookPatch(
        characterKey = input.characterKey,
        add = add,
        drop = drop,
        note = note,
        updatedChapter = chapterIndex,
        updatedAt = existing?.updatedAt ?: 0L
    )
}