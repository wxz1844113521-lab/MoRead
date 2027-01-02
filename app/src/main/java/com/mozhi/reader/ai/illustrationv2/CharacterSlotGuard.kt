package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.NovelAiPromptBudgeter

/** Aligned, deduplicated, and headcount-consistent character slots produced by [CharacterSlotGuard]. */
data class GuardedCharacterSlots(
    val positive: String,
    val characterPrompts: List<String>,
    val characterCenters: List<String>,
    val characterKeys: List<String>,
    val droppedBlankSlots: Int = 0,
    val droppedDuplicates: Int = 0,
    val adjustedCountTags: Boolean = false
) {
    /** Distinct non-blank character keys preserved in slot order (omits unregistered empty keys). */
    val nonBlankCharacterKeys: List<String>
        get() = characterKeys.filter(String::isNotBlank).distinct()
}

/**
 * Validates and repairs multi-character `char_captions` / `characterCenters` / `characterKeys`
 * slot alignment so empty slots, duplicate character keys, scenery shots, and mismatched headcount
 * tags never leak into NovelAI payloads.
 */
object CharacterSlotGuard {
    private const val DEFAULT_CENTER = "0.5,0.5"
    private val COUNT_TAG_REGEX = Regex("""^(\d+)\s*(girl|girls|boy|boys|other|others)$""", RegexOption.IGNORE_CASE)
    private val OTHER_COUNT_TAG_REGEX = Regex("""^(?:\d+\s*others?|multiple[ _]others)$""", RegexOption.IGNORE_CASE)
    private val NATURAL_COUNT_TOKEN_REGEX = Regex("""\b(\d+)\s*(girl|girls|boy|boys)\b""", RegexOption.IGNORE_CASE)
    private val NATURAL_COUNT_PHRASE_REGEX = Regex(
        """\b\d+\s*(?:girls?|boys?)(?:\s*(?:,|and|&|\+)\s*\d+\s*(?:girls?|boys?))+\b""",
        RegexOption.IGNORE_CASE
    )
    private val NO_HUMANS_REGEX = Regex("""^no\s+humans?$""", RegexOption.IGNORE_CASE)
    private val SOLO_TAG_REGEX = Regex("""^solo$""", RegexOption.IGNORE_CASE)
    private val GIRL_HINT_REGEX = Regex("""\b(girl|girls|female|woman|women)\b""", RegexOption.IGNORE_CASE)
    private val BOY_HINT_REGEX = Regex("""\b(boy|boys|male|men|man)\b""", RegexOption.IGNORE_CASE)
    private val INTERACTION_OBJECT_REGEX = Regex(
        """\b(?:looking\s+at|gazing\s+at|staring\s+at|glancing\s+at|facing|beside|next\s+to|holding|carrying|embracing|hugging|kissing|talking\s+to|leaning\s+against|behind|in\s+front\s+of|with)\b.*$""",
        RegexOption.IGNORE_CASE
    )
    private val RATING_TAG_SET = setOf(
        "sfw", "nsfw", "general", "sensitive", "questionable", "explicit",
        "rating:general", "rating:sensitive", "rating:questionable", "rating:explicit"
    )

    private enum class SlotGender { GIRL, BOY, OTHER }

    /**
     * Aligns and sanitizes character slots together with base prompt headcount tags.
     *
     * @param castSize Optional authoritative cast size from the planned shot; when `0`, all
     * character slots are forcibly cleared (pure scenery / empty shot).
     */
    fun guard(
        positive: String,
        characterPrompts: List<String>,
        characterCenters: List<String>,
        characterKeys: List<String>,
        castSize: Int? = null,
        useTags: Boolean = true,
        preferredGenders: List<String> = emptyList()
    ): GuardedCharacterSlots {
        if (castSize != null && castSize <= 0) {
            val (reconciled, changed) = if (useTags) {
                reconcileHeadcountTags(positive, slotPrompts = emptyList(), slotGenders = emptyList())
            } else {
                positive to false
            }
            return GuardedCharacterSlots(
                positive = reconciled,
                characterPrompts = emptyList(),
                characterCenters = emptyList(),
                characterKeys = emptyList(),
                droppedBlankSlots = characterPrompts.size,
                adjustedCountTags = changed
            )
        }

        val keptPrompts = ArrayList<String>(characterPrompts.size)
        val keptCenters = ArrayList<String>(characterPrompts.size)
        val keptKeys = ArrayList<String>(characterPrompts.size)
        val keptGenders = ArrayList<SlotGender>(characterPrompts.size)
        val seenKeys = HashSet<String>()
        var droppedBlank = 0
        var droppedDuplicates = 0

        for (index in characterPrompts.indices) {
            val prompt = characterPrompts[index].trim()
            if (prompt.isEmpty()) {
                droppedBlank++
                continue
            }
            val key = characterKeys.getOrNull(index)?.trim().orEmpty()
            if (key.isNotEmpty() && !seenKeys.add(key.lowercase())) {
                droppedDuplicates++
                continue
            }
            val center = characterCenters.getOrNull(index)?.trim().orEmpty().ifBlank { DEFAULT_CENTER }
            keptPrompts += prompt
            keptCenters += center
            keptKeys += key
            keptGenders += resolveGender(preferredGenders.getOrNull(index).orEmpty(), prompt)
        }

        val (finalPositive, adjusted) = if (useTags) {
            reconcileHeadcountTags(positive, keptPrompts, keptGenders)
        } else {
            positive to false
        }

        return GuardedCharacterSlots(
            positive = finalPositive,
            characterPrompts = keptPrompts,
            characterCenters = keptCenters,
            characterKeys = keptKeys,
            droppedBlankSlots = droppedBlank,
            droppedDuplicates = droppedDuplicates,
            adjustedCountTags = adjusted
        )
    }

    private fun reconcileHeadcountTags(
        positive: String,
        slotPrompts: List<String>,
        slotGenders: List<SlotGender>
    ): Pair<String, Boolean> {
        val tags = NovelAiPromptBudgeter.splitTopLevelTags(positive)
        if (tags.isEmpty()) return positive to false

        val countTagIndices = ArrayList<Int>()
        val otherCountIndices = ArrayList<Int>()
        var declaredPeople = 0
        var hasNoHumans = false
        var hasSolo = false
        var firstDeclaredGender: SlotGender? = null

        tags.forEachIndexed { idx, tag ->
            val clean = tag.trim()
            val match = COUNT_TAG_REGEX.matchEntire(clean)
            if (match != null) {
                val label = match.groupValues[2].lowercase()
                if (label.startsWith("other")) {
                    otherCountIndices += idx
                } else {
                    val count = match.groupValues[1].toIntOrNull() ?: 0
                    declaredPeople += count
                    countTagIndices += idx
                    if (firstDeclaredGender == null) {
                        firstDeclaredGender = if (label.startsWith("girl")) SlotGender.GIRL else SlotGender.BOY
                    }
                }
            } else if (OTHER_COUNT_TAG_REGEX.matches(clean)) {
                otherCountIndices += idx
            } else if (NATURAL_COUNT_PHRASE_REGEX.containsMatchIn(clean)) {
                val matches = NATURAL_COUNT_TOKEN_REGEX.findAll(clean).toList()
                val sum = matches.sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
                if (sum > 0) {
                    declaredPeople += sum
                    countTagIndices += idx
                    if (firstDeclaredGender == null) {
                        val label = matches.first().groupValues[2].lowercase()
                        firstDeclaredGender = if (label.startsWith("girl")) SlotGender.GIRL else SlotGender.BOY
                    }
                }
            } else if (NO_HUMANS_REGEX.matches(clean)) {
                hasNoHumans = true
            } else if (SOLO_TAG_REGEX.matches(clean)) {
                hasSolo = true
            }
        }

        val slotCount = slotPrompts.size
        if (slotCount == 0) {
            if (countTagIndices.isEmpty() && otherCountIndices.isEmpty()) return positive to false
            val filtered = tags.filterIndexed { idx, tag ->
                idx !in countTagIndices && idx !in otherCountIndices && !SOLO_TAG_REGEX.matches(tag.trim())
            }.toMutableList()
            if (!hasNoHumans) {
                val anchor = (countTagIndices + otherCountIndices).minOrNull() ?: 0
                val insertAt = insertPositionAfterRating(filtered, anchor)
                filtered.add(insertAt, "no humans")
            }
            return filtered.joinToString(", ") to true
        }

        val countMatchesSlots = countTagIndices.isNotEmpty() && declaredPeople == slotCount
        // Only rewrite when explicit headcount tags disagree with the effective slot count,
        // or contradictory `solo` / `no humans` / forbidden `other` count tags appear.
        val conflict = (countTagIndices.isNotEmpty() && !countMatchesSlots) ||
            otherCountIndices.isNotEmpty() ||
            (hasNoHumans && slotCount > 0) ||
            (hasSolo && slotCount > 1)
        if (!conflict) return positive to false

        val resolvedGenders = slotGenders.map { gender ->
            if (gender == SlotGender.OTHER && firstDeclaredGender != null) firstDeclaredGender!!
            else gender
        }
        val replacementTags = if (countMatchesSlots) emptyList() else formatCountTags(resolvedGenders)
        val filtered = ArrayList<String>(tags.size + replacementTags.size)
        var inserted = false
        val firstAnchor = countTagIndices.firstOrNull()
        tags.forEachIndexed { idx, tag ->
            val clean = tag.trim()
            val drop = idx in otherCountIndices ||
                (!countMatchesSlots && idx in countTagIndices) ||
                NO_HUMANS_REGEX.matches(clean) ||
                (slotCount > 1 && SOLO_TAG_REGEX.matches(clean))
            if (drop) {
                if (!inserted && replacementTags.isNotEmpty() && (idx == firstAnchor || firstAnchor == null)) {
                    filtered.addAll(replacementTags)
                    inserted = true
                }
            } else {
                filtered += tag
            }
        }
        if (!inserted && replacementTags.isNotEmpty()) {
            val insertAt = insertPositionAfterRating(filtered, 0)
            filtered.addAll(insertAt, replacementTags)
        }
        return filtered.joinToString(", ") to true
    }

    private fun insertPositionAfterRating(tags: List<String>, preferredIndex: Int): Int {
        if (tags.isEmpty()) return 0
        val ratingIdx = tags.indexOfFirst { it.trim().lowercase() in RATING_TAG_SET }
        val base = if (ratingIdx >= 0) ratingIdx + 1 else 0
        return preferredIndex.coerceIn(base, tags.size)
    }

    private fun formatCountTags(genders: List<SlotGender>): List<String> {
        var girls = 0
        var boys = 0
        for (gender in genders) {
            when (gender) {
                SlotGender.GIRL -> girls++
                SlotGender.BOY -> boys++
                SlotGender.OTHER -> Unit
            }
        }
        val out = ArrayList<String>(2)
        if (girls == 1) out += "1girl" else if (girls > 1) out += "${girls}girls"
        if (boys == 1) out += "1boy" else if (boys > 1) out += "${boys}boys"
        return out
    }

    private fun resolveGender(explicitGender: String, prompt: String): SlotGender {
        val raw = explicitGender.trim().lowercase()
        if (raw.isNotEmpty()) {
            if (GIRL_HINT_REGEX.containsMatchIn(raw) || raw.contains("女")) return SlotGender.GIRL
            if (BOY_HINT_REGEX.containsMatchIn(raw) || raw.contains("男")) return SlotGender.BOY
        }
        val subjectTags = NovelAiPromptBudgeter.splitTopLevelTags(prompt)
            .map { tag -> INTERACTION_OBJECT_REGEX.replace(tag, "").trim().lowercase() }
            .filter(String::isNotBlank)
        for (tag in subjectTags) {
            val hasGirl = GIRL_HINT_REGEX.containsMatchIn(tag)
            val hasBoy = BOY_HINT_REGEX.containsMatchIn(tag)
            if (hasGirl && !hasBoy) return SlotGender.GIRL
            if (hasBoy && !hasGirl) return SlotGender.BOY
        }
        val cleaned = subjectTags.joinToString(", ")
        val hasGirl = GIRL_HINT_REGEX.containsMatchIn(cleaned)
        val hasBoy = BOY_HINT_REGEX.containsMatchIn(cleaned)
        return when {
            hasGirl && !hasBoy -> SlotGender.GIRL
            hasBoy && !hasGirl -> SlotGender.BOY
            else -> SlotGender.OTHER
        }
    }
}
