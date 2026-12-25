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
    private val NO_HUMANS_REGEX = Regex("""^no\s+humans?$""", RegexOption.IGNORE_CASE)
    private val SOLO_TAG_REGEX = Regex("""^solo$""", RegexOption.IGNORE_CASE)
    private val GIRL_HINT_REGEX = Regex("""\b(girl|girls|female|woman|women)\b""", RegexOption.IGNORE_CASE)
    private val BOY_HINT_REGEX = Regex("""\b(boy|boys|male|men|man)\b""", RegexOption.IGNORE_CASE)
    private val RATING_TAG_SET = setOf("sfw", "nsfw", "general", "sensitive", "questionable", "explicit")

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
        var declaredPeople = 0
        var hasNoHumans = false
        var hasSolo = false
        var firstDeclaredGender: SlotGender? = null

        tags.forEachIndexed { idx, tag ->
            val clean = tag.trim()
            val match = COUNT_TAG_REGEX.matchEntire(clean)
            if (match != null) {
                val count = match.groupValues[1].toIntOrNull() ?: 0
                declaredPeople += count
                countTagIndices += idx
                if (firstDeclaredGender == null) {
                    firstDeclaredGender = when (match.groupValues[2].lowercase()) {
                        "girl", "girls" -> SlotGender.GIRL
                        "boy", "boys" -> SlotGender.BOY
                        else -> SlotGender.OTHER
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
            if (countTagIndices.isEmpty()) return positive to false
            val filtered = tags.filterIndexed { idx, tag ->
                idx !in countTagIndices && !SOLO_TAG_REGEX.matches(tag.trim())
            }.toMutableList()
            if (!hasNoHumans) {
                val insertAt = insertPositionAfterRating(filtered, countTagIndices.first())
                filtered.add(insertAt, "no humans")
            }
            return filtered.joinToString(", ") to true
        }

        // Only rewrite when explicit headcount tags disagree with the effective slot count.
        val conflict = (countTagIndices.isNotEmpty() && declaredPeople != slotCount) ||
            (hasNoHumans && slotCount > 0) ||
            (hasSolo && slotCount > 1)
        if (!conflict) return positive to false

        val resolvedGenders = slotGenders.map { gender ->
            if (gender == SlotGender.OTHER && firstDeclaredGender != null) firstDeclaredGender!!
            else gender
        }
        val replacementTags = formatCountTags(resolvedGenders)
        val filtered = ArrayList<String>(tags.size + replacementTags.size)
        var inserted = false
        val firstAnchor = countTagIndices.firstOrNull()
        tags.forEachIndexed { idx, tag ->
            val clean = tag.trim()
            val drop = idx in countTagIndices ||
                NO_HUMANS_REGEX.matches(clean) ||
                (slotCount > 1 && SOLO_TAG_REGEX.matches(clean))
            if (drop) {
                if (!inserted && (idx == firstAnchor || firstAnchor == null)) {
                    filtered.addAll(replacementTags)
                    inserted = true
                }
            } else {
                filtered += tag
            }
        }
        if (!inserted) {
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
        var others = 0
        for (gender in genders) {
            when (gender) {
                SlotGender.GIRL -> girls++
                SlotGender.BOY -> boys++
                SlotGender.OTHER -> others++
            }
        }
        val out = ArrayList<String>(3)
        if (girls == 1) out += "1girl" else if (girls > 1) out += "${girls}girls"
        if (boys == 1) out += "1boy" else if (boys > 1) out += "${boys}boys"
        if (others == 1) out += "1other" else if (others > 1) out += "${others}others"
        return if (out.isEmpty()) listOf("no humans") else out
    }

    private fun resolveGender(explicitGender: String, prompt: String): SlotGender {
        val raw = explicitGender.trim().lowercase()
        if (raw.isNotEmpty()) {
            if (GIRL_HINT_REGEX.containsMatchIn(raw) || raw.contains("女")) return SlotGender.GIRL
            if (BOY_HINT_REGEX.containsMatchIn(raw) || raw.contains("男")) return SlotGender.BOY
        }
        val lowerPrompt = prompt.lowercase()
        val hasGirl = GIRL_HINT_REGEX.containsMatchIn(lowerPrompt)
        val hasBoy = BOY_HINT_REGEX.containsMatchIn(lowerPrompt)
        return when {
            hasGirl && !hasBoy -> SlotGender.GIRL
            hasBoy && !hasGirl -> SlotGender.BOY
            else -> SlotGender.OTHER
        }
    }
}
