package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.media.LookSpec

/** Minimal character DNA view used by pure consistency helpers (entity-free for unit tests). */
data class DnaCharacter(
    val key: String,
    val name: String,
    val aliases: List<String>,
    val appearance: String = "",
    val appearanceLocked: Boolean = false,
    val looks: List<LookSpec> = emptyList()
)

data class AliasMergeSuggestion(val canonicalKey: String, val canonicalName: String, val alias: String)

/** Result of merging [source] into [target] in memory; [targetKey] stays the canonical character. */
data class CharacterMergeResult(
    val targetKey: String,
    val aliases: List<String>,
    val appearance: String,
    val appearanceLocked: Boolean,
    val looks: List<LookSpec>,
    val inheritedAppearance: Boolean
)

/** Splits a stored alias string into trimmed, non-empty tokens. */
fun splitAliasTokens(raw: String?): List<String> =
    raw.orEmpty().split('，', ',', '、', '；', ';').map { it.trim() }.filter { it.isNotEmpty() }

/**
 * Plans merging [source] into [target] without touching storage.
 * - [target] stays canonical; [source.name] and [source.aliases] are deduplicated into its aliases
 *   (never re-adding [target.name] itself).
 * - A locked appearance on [target] is never overwritten; a blank appearance inherits [source]'s.
 * - Looks are ordered by sinceChapter, and same-chapter conflicts keep the target's look.
 */
fun planCharacterMerge(source: DnaCharacter, target: DnaCharacter): CharacterMergeResult {
    val targetName = target.name.trim()
    val aliases = mutableListOf<String>()
    fun addAlias(raw: String) {
        val token = raw.trim()
        if (token.isNotEmpty() && token != targetName && token !in aliases) aliases += token
    }
    target.aliases.forEach(::addAlias)
    addAlias(source.name)
    source.aliases.forEach(::addAlias)
    val inherited = target.appearance.isBlank() && source.appearance.isNotBlank()
    val appearance = if (inherited) source.appearance else target.appearance
    val appearanceLocked = target.appearanceLocked || (inherited && source.appearanceLocked)
    val occupiedChapters = mutableSetOf<Int>()
    val looks = (target.looks + source.looks)
        .sortedBy { it.sinceChapter }
        .map { it.copy(characterKey = target.key, name = target.name) }
        .filter { occupiedChapters.add(it.sinceChapter) }
    return CharacterMergeResult(target.key, aliases, appearance, appearanceLocked, looks, inherited)
}

data class LookTimelinePoint(val sinceChapter: Int, val natural: String, val source: String, val referenceCount: Int, val id: String = "")

/**
 * Suggests merging a shorter similar name ("林晚" vs "林晚晚") as an alias of the longer canonical name.
 * Never suggests a token that already belongs to another character or is already an alias.
 */
fun suggestAliasMerges(characters: List<DnaCharacter>): List<AliasMergeSuggestion> {
    val result = mutableListOf<AliasMergeSuggestion>()
    for (a in characters) for (b in characters) {
        if (a.key == b.key) continue
        val aName = a.name.trim()
        val bName = b.name.trim()
        if (aName.isEmpty() || bName.isEmpty() || aName == bName) continue
        // 泛称/称谓不是具体角色，不能作为别名合并候选。
        if (isGenericAlias(aName) || isGenericAlias(bName)) continue
        if (aName.length >= bName.length) continue
        // aName is shorter than bName
        val longer = b
        val similar = bName.contains(aName) ||
            (aName.length >= 2 && bName.length >= 2 && aName.take(2) == bName.take(2))
        if (!similar) continue
        if (longer.aliases.any { it.trim() == aName }) continue
        // If the shorter character already lists the longer name as its alias, treat the longer one as canonical only once.
        if (a.aliases.any { it.trim() == bName }) continue
        result += AliasMergeSuggestion(canonicalKey = longer.key, canonicalName = longer.name, alias = aName)
    }
    return result.distinctBy { it.canonicalKey to it.alias }
}

/** Reports duplicate character names and shared name/alias tokens across different characters. */
fun detectCharacterDnaConflicts(characters: List<DnaCharacter>): List<String> {
    val issues = mutableListOf<String>()
    val duplicateNames = characters.map { it.name.trim() }
        .filter { it.isNotEmpty() && !isGenericAlias(it) }
        .groupBy { it }.filter { it.value.size > 1 }.keys
    characters.groupBy { it.name.trim() }.filter { it.key in duplicateNames }
        .forEach { (name, group) -> issues += "存在 ${group.size} 个同名角色「$name」" }
    val owners = mutableMapOf<String, MutableSet<String>>()
    characters.forEach { character ->
        (listOf(character.name) + character.aliases).map { it.trim() }
            .filter { it.isNotEmpty() && !isGenericAlias(it) }.forEach { token ->
            owners.getOrPut(token) { mutableSetOf() } += character.key
        }
    }
    owners.filter { it.value.size > 1 && it.key !in duplicateNames }.forEach { (token, keys) ->
        val names = characters.filter { it.key in keys }.joinToString("、") { it.name }
        issues += "名称/别名「$token」同时指向：$names"
    }
    return issues
}

/** Chronological outfit/appearance timeline of one character, ordered by [LookSpec.sinceChapter]. */
fun lookTimeline(looks: List<LookSpec>, characterKey: String): List<LookTimelinePoint> =
    looks.filter { it.characterKey == characterKey }
        .sortedBy { it.sinceChapter }
        .map { LookTimelinePoint(it.sinceChapter, it.natural.ifBlank { it.tags }, it.source, it.referenceIds.size, it.id) }

/** The look active at [chapterIndex] (latest look whose sinceChapter <= chapterIndex). */
fun lookAtChapter(looks: List<LookSpec>, characterKey: String, chapterIndex: Int): LookSpec? =
    looks.filter { it.characterKey == characterKey && it.sinceChapter <= chapterIndex }
        .maxByOrNull { it.sinceChapter }