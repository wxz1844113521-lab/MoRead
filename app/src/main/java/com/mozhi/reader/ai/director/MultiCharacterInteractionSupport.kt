package com.mozhi.reader.ai.director

import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.media.SlotCenter
import com.mozhi.reader.ai.media.promptWords
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lightweight per-character visual identity hints used to prevent cross-character bleeding. */
data class MultiCharacterProfile(
    val key: String = "",
    val name: String = "",
    val aliases: List<String> = emptyList(),
    val gender: String = "",
    val hairColor: String = "",
    val eyeColor: String = "",
    val outfitHint: String = "",
    val center: SlotCenter? = null
)

/** Result of refining a multi-character shot for either native slot mode or flattened prompt mode. */
data class RefinedMultiCharacterShot(
    val positive: String,
    val characters: List<String>,
    val centers: List<String>,
    val characterNegatives: List<String>,
    val warnings: List<String>,
    val countTagsNormalized: Boolean,
    val flattenedWithSegments: Boolean
)

/**
 * Deterministic sanitizer and interaction anchor helper for 2+ character scenes:
 * - Removes contradictory count tags (e.g. `2girls` + `1girl, solo` coexisting).
 * - Strips meaningless raw novel character names from English tag prompts.
 * - Assigns balanced non-overlapping horizontal slot coordinates.
 * - Adds directional `source#` / `target#` interaction tags for NovelAI V4/V4.5 native slots.
 * - Builds per-character negative isolation tags to reduce hair/eye/outfit color bleed.
 * - Emits clean positional segments when flattening onto channels without per-character slots.
 */
object MultiCharacterInteractionSupport {
    private const val MIN_CENTER_SEPARATION_X = 0.18f

    private val SOLO_TAG_REGEX = Regex("""^(?:solo|solo[ _]focus)$""", RegexOption.IGNORE_CASE)
    private val SINGULAR_COUNT_REGEX = Regex("""^1(?:girl|boy|other)$""", RegexOption.IGNORE_CASE)
    private val PLURAL_GIRL_REGEX = Regex("""^([2-9]|\d{2,})girls?$|^multiple[ _]girls$""", RegexOption.IGNORE_CASE)
    private val PLURAL_BOY_REGEX = Regex("""^([2-9]|\d{2,})boys?$|^multiple[ _]boys$""", RegexOption.IGNORE_CASE)
    private val PLURAL_OTHER_REGEX = Regex("""^([2-9]|\d{2,})others?$|^multiple[ _]others$""", RegexOption.IGNORE_CASE)
    private val OTHER_COUNT_TAG_REGEX = Regex("""^(?:\d+\s*others?|multiple[ _]others)$""", RegexOption.IGNORE_CASE)
    private val NATURAL_COUNT_TOKEN_REGEX = Regex("""\b(\d+)\s*(girls?|boys?)\b""", RegexOption.IGNORE_CASE)
    private val NATURAL_COUNT_PHRASE_REGEX = Regex(
        """\b\d+\s*(?:girls?|boys?)(?:\s*(?:,|and|&|\+)\s*\d+\s*(?:girls?|boys?))+\b""",
        RegexOption.IGNORE_CASE
    )
    private val WEIGHT_WRAPPER_REGEX = Regex("""^\s*(?:-?\d+(?:\.\d+)?\s*::\s*)?(.*?)(?:\s*::)?\s*$""")
    private val WEIGHT_BLOCK_CAPTURE_REGEX = Regex("""^(\s*-?\d+(?:\.\d+)?\s*::)(.*?)(::\s*)$""", RegexOption.DOT_MATCHES_ALL)
    private val ACTION_TAG_PREFIX_REGEX = Regex("""^(?:source|target|mutual)#""", RegexOption.IGNORE_CASE)
    private val HAN_TOKEN_REGEX = Regex("""[\p{IsHan}]+""")
    private val HAIR_COLOR_REGEX = Regex(
        """\b(?:black|white|silver|grey|gray|blonde|golden|brown|chestnut|red|crimson|pink|blue|navy|cyan|aqua|green|emerald|purple|violet|lavender|orange|ginger|auburn|platinum|indigo|turquoise|mint|teal|burgundy)\s+hair\b""",
        RegexOption.IGNORE_CASE
    )
    private val EYE_COLOR_REGEX = Regex(
        """\b(?:black|red|crimson|amber|gold|golden|yellow|blue|azure|sapphire|green|emerald|purple|violet|pink|brown|grey|gray|silver|white|heterochromia|orange|teal|aqua)\s+eyes\b""",
        RegexOption.IGNORE_CASE
    )
    private val GIRL_HINT_REGEX = Regex("""\b(?:girl|girls|female|woman|women)\b""", RegexOption.IGNORE_CASE)
    private val BOY_HINT_REGEX = Regex("""\b(?:boy|boys|male|man|men)\b""", RegexOption.IGNORE_CASE)

    private data class InteractionRule(val pattern: Regex, val sourceTag: String, val targetTag: String, val segmentCue: String)

    private val INTERACTION_RULES = listOf(
        InteractionRule(Regex("""\b(?:holding\s+hands|hold(?:s)?\s+hand|interlocked\s+fingers)\b|牵手|十指相扣|握住.*手""", RegexOption.IGNORE_CASE), "source#holding hands", "target#holding hands", "holding hands"),
        InteractionRule(Regex("""\b(?:hugging|embrace|embracing|hug\s+from\s+behind)\b|拥抱|相拥|抱住|环抱""", RegexOption.IGNORE_CASE), "source#hugging", "target#hugged", "embracing each other"),
        InteractionRule(Regex("""\b(?:kissing|kiss|deep\s+kiss)\b|亲吻|深吻|舌吻|吻住""", RegexOption.IGNORE_CASE), "source#kissing", "target#kissed", "kissing"),
        InteractionRule(Regex("""\b(?:leaning\s+on|leaning\s+against|head\s+on\s+shoulder)\b|倚靠|靠在.*肩|依偎""", RegexOption.IGNORE_CASE), "source#leaning on another", "target#supported by another", "leaning close together"),
        InteractionRule(Regex("""\b(?:whispering|whisper)\b|耳语|低语|凑近耳边""", RegexOption.IGNORE_CASE), "source#whispering", "target#listening", "whispering closely"),
        InteractionRule(Regex("""\b(?:reaching\s+(?:out|toward|for)|extending\s+hand)\b|伸手|递出|递给""", RegexOption.IGNORE_CASE), "source#reaching toward another", "target#receiving", "reaching toward each other"),
        InteractionRule(Regex("""\b(?:handing|giving\s+to|passing\s+to)\b|交给|递过""", RegexOption.IGNORE_CASE), "source#handing item", "target#receiving item", "exchanging an item"),
        InteractionRule(Regex("""\b(?:patting|headpat|stroking\s+hair)\b|摸头|轻抚|抚摸""", RegexOption.IGNORE_CASE), "source#patting head", "target#patted", "gentle touch"),
        InteractionRule(Regex("""\b(?:looking\s+at\s+(?:each\s+other|another)|eye\s+contact|gazing\s+at)\b|对视|四目相对|凝视|注视着""", RegexOption.IGNORE_CASE), "source#looking at another", "target#looking at another", "exchanging eye contact"),
        InteractionRule(Regex("""\b(?:talking|conversing|chatting)\b|交谈|对话|轻声说""", RegexOption.IGNORE_CASE), "source#talking", "target#listening", "conversing face to face"),
        InteractionRule(Regex("""\b(?:facing\s+each\s+other|face\s+to\s+face)\b|面对面|相对而立""", RegexOption.IGNORE_CASE), "source#facing another", "target#facing another", "facing each other"),
        InteractionRule(Regex("""\b(?:back\s+to\s+back)\b|背靠背""", RegexOption.IGNORE_CASE), "source#back-to-back", "target#back-to-back", "standing back-to-back")
    )

    /**
     * Full deterministic refinement pass for a compiled shot.
     * Single-character and scenery shots are left structurally untouched (except optional name cleanup).
     */
    fun refineShot(
        positive: String,
        characters: List<String>,
        centers: List<String>,
        characterNegatives: List<String> = emptyList(),
        profiles: List<MultiCharacterProfile> = emptyList(),
        interactionHint: String = "",
        perCharacterPrompt: Boolean = true,
        useTags: Boolean = true,
        multilingual: Boolean = false,
        isNsfw: Boolean = false
    ): RefinedMultiCharacterShot {
        val rawChars = characters.map(String::trim).filter(String::isNotEmpty)
        val effectiveCount = maxOf(rawChars.size, profiles.size)
        val cleanNames = !multilingual && useTags
        val cleanedPositiveNames = if (cleanNames) stripNovelNames(positive, profiles, true) else positive.trim()
        val cleanedChars = rawChars.map { ch -> if (cleanNames) stripNovelNames(ch, profiles, true) else ch }
        if (effectiveCount < 2) {
            val normalizedSingle = if (useTags && cleanedPositiveNames.isNotBlank()) {
                stripContradictoryCountTags(cleanedPositiveNames, effectiveCount, profiles.map { it.gender }, true)
            } else cleanedPositiveNames
            return RefinedMultiCharacterShot(normalizedSingle, cleanedChars, centers, characterNegatives, emptyList(), normalizedSingle != cleanedPositiveNames, false)
        }

        val genders = List(effectiveCount) { idx ->
            val profileGender = profiles.getOrNull(idx)?.gender?.trim().orEmpty()
            val hasKnownGender = profileGender.isNotEmpty() &&
                !profileGender.equals("other", ignoreCase = true) &&
                !profileGender.equals("unspecified", ignoreCase = true)
            if (hasKnownGender) profileGender
            else cleanedChars.getOrNull(idx)?.let(::inferGenderFromSlot).orEmpty()
        }
        val normalizedBase = stripContradictoryCountTags(cleanedPositiveNames, effectiveCount, genders, useTags)
        val countChanged = normalizedBase != cleanedPositiveNames
        val separatedCenters = assignSeparatedCenters(cleanedChars.size.coerceAtLeast(effectiveCount), centers)
        val actionTags = buildInteractionActionTags(normalizedBase, interactionHint, effectiveCount, useTags)
        val warnings = mutableListOf<String>()
        if (countChanged) warnings += "已清理冲突人数标签（如 solo / 1girl 与多人标签并存）"

        if (perCharacterPrompt && cleanedChars.isNotEmpty()) {
            val enhancedChars = applyDirectionalInteractionTags(cleanedChars, separatedCenters, actionTags, useTags)
            val isolatedNegatives = buildPerCharacterNegativeIsolation(enhancedChars, characterNegatives, profiles, isNsfw)
            return RefinedMultiCharacterShot(normalizedBase, enhancedChars, separatedCenters, isolatedNegatives, warnings, countChanged, false)
        }

        // Non-slot fallback: keep clear positional segments so characters don't blend into a single figure.
        val segmentedPositive = if (cleanedChars.isNotEmpty()) {
            formatFlattenedSegments(normalizedBase, cleanedChars, separatedCenters, profiles, interactionHint, useTags)
        } else normalizedBase
        if (cleanedChars.isNotEmpty()) warnings += "当前通道不支持原生角色分栏，已切换为分段式位置短 tag 防串色输出"
        return RefinedMultiCharacterShot(segmentedPositive, emptyList(), emptyList(), emptyList(), warnings, countChanged, cleanedChars.isNotEmpty())
    }

    /** Removes contradictory count tags (`solo` with plurals, `1girl` with `2girls`), preserving `weight::...::`. */
    fun stripContradictoryCountTags(
        prompt: String,
        actualCharacterCount: Int,
        genders: List<String> = emptyList(),
        useTags: Boolean = true
    ): String {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty() || !useTags) return trimmed
        val words = promptWords(trimmed).map { it.value.trim() }.filter(String::isNotEmpty)
        if (words.isEmpty()) return trimmed

        val cores = words.map { stripWeightWrapper(it).lowercase() }
        val naturalPhraseTotal = cores.sumOf { core ->
            if (NATURAL_COUNT_PHRASE_REGEX.containsMatchIn(core)) {
                NATURAL_COUNT_TOKEN_REGEX.findAll(core).sumOf { m -> m.groupValues[1].toIntOrNull() ?: 0 }
            } else 0
        }
        val hasConsistentNaturalPhrase = actualCharacterCount >= 2 && naturalPhraseTotal == actualCharacterCount
        val hasPluralGirl = cores.any { PLURAL_GIRL_REGEX.matches(it) }
        val hasPluralBoy = cores.any { PLURAL_BOY_REGEX.matches(it) }
        val hasPluralOther = cores.any { PLURAL_OTHER_REGEX.matches(it) }
        val mixedSingular = listOf("1girl", "1boy").count { it in cores } >= 2
        val isMulti = actualCharacterCount >= 2 || hasPluralGirl || hasPluralBoy || hasPluralOther || mixedSingular || naturalPhraseTotal >= 2
        val genderCounts = countGenders(genders)

        val filtered = words.filterIndexed { index, _ ->
            val core = cores[index]
            when {
                OTHER_COUNT_TAG_REGEX.matches(core) -> false
                isMulti && SOLO_TAG_REGEX.matches(core) -> false
                hasConsistentNaturalPhrase -> true
                hasPluralGirl && core == "1girl" -> false
                hasPluralBoy && core == "1boy" -> false
                hasPluralOther && core == "1other" -> false
                actualCharacterCount >= 2 && SINGULAR_COUNT_REGEX.matches(core) && !hasPluralGirl && !hasPluralBoy && !hasPluralOther ->
                    !((core == "1girl" && genderCounts.girls >= 2) || (core == "1boy" && genderCounts.boys >= 2))
                else -> true
            }
        }

        if (actualCharacterCount >= 2 && genders.size >= 2 && !hasConsistentNaturalPhrase) {
            val existingCores = filtered.map { stripWeightWrapper(it).lowercase() }.toSet()
            val missing = buildList {
                appendMissingCount(this, genderCounts.girls, "1girl", "girls", PLURAL_GIRL_REGEX, existingCores)
                appendMissingCount(this, genderCounts.boys, "1boy", "boys", PLURAL_BOY_REGEX, existingCores)
            }
            if (missing.isNotEmpty()) {
                return ImagePromptQuality.mergeUniqueTags(missing.joinToString(", "), filtered.joinToString(", "))
            }
        }
        return filtered.joinToString(", ")
    }

    /** Strips raw Chinese novel character names / aliases that do not belong in English Danbooru tag prompts. */
    fun stripNovelNames(text: String, profiles: List<MultiCharacterProfile>, useTags: Boolean = true): String {
        val raw = text.trim()
        if (raw.isEmpty() || profiles.isEmpty() || !useTags) return raw
        val blockedNames = profiles.flatMap { listOf(it.name, it.key) + it.aliases }
            .map(String::trim)
            .filter { it.isNotEmpty() && it.containsHan() }
            .map(String::lowercase)
            .toSet()
        if (blockedNames.isEmpty()) return raw
        return promptWords(raw)
            .map { it.value.trim() }
            .filterNot { stripWeightWrapper(it).lowercase() in blockedNames }
            .map { word -> stripBlockedNamesFromToken(word, blockedNames) }
            .filter(String::isNotEmpty)
            .joinToString(", ")
    }

    private fun stripBlockedNamesFromToken(word: String, blockedNames: Set<String>): String {
        if (!HAN_TOKEN_REGEX.containsMatchIn(word)) return word
        val weightMatch = WEIGHT_BLOCK_CAPTURE_REGEX.matchEntire(word)
        if (weightMatch != null) {
            val prefix = weightMatch.groupValues[1].trim()
            val inner = weightMatch.groupValues[2]
            val cleanedInner = stripBlockedNamesFromPlain(inner, blockedNames)
            return if (cleanedInner.isEmpty()) "" else "$prefix$cleanedInner::"
        }
        return stripBlockedNamesFromPlain(word, blockedNames)
    }

    private fun stripBlockedNamesFromPlain(raw: String, blockedNames: Set<String>): String {
        var cleaned = raw
        var changed = false
        for (name in blockedNames) {
            if (cleaned.contains(name, ignoreCase = true) && HAN_TOKEN_REGEX.containsMatchIn(cleaned)) {
                val next = cleaned.replace(Regex(Regex.escape(name), RegexOption.IGNORE_CASE), "").trim()
                if (next != cleaned) {
                    cleaned = next
                    changed = true
                }
            }
        }
        return if (changed) cleaned.trim(' ', ':', '：', '-', '|', ',', '，') else raw
    }

    /** Assigns separated left/right/balanced horizontal anchors whenever coordinates are blank or collide. */
    fun assignSeparatedCenters(count: Int, existingCenters: List<String>): List<String> {
        if (count <= 0) return emptyList()
        if (count == 1) {
            val single = parseCenter(existingCenters.firstOrNull())
            return listOf(single?.let(::formatCenter) ?: "0.5,0.5")
        }
        val parsed = (0 until count).map { idx -> parseCenter(existingCenters.getOrNull(idx)) }
        val nonNull = parsed.filterNotNull()
        val hasCollision = nonNull.size < count || nonNull.indices.any { i ->
            (i + 1 until nonNull.size).any { j -> abs(nonNull[i].x - nonNull[j].x) < MIN_CENTER_SEPARATION_X }
        }
        if (!hasCollision) return nonNull.map(::formatCenter)
        return ImagePromptQuality.defaultCentersFor(count).mapIndexed { idx, defaultCenter ->
            formatCenter(SlotCenter(defaultCenter.x.coerceIn(0.1f, 0.9f), (parsed.getOrNull(idx)?.y ?: defaultCenter.y).coerceIn(0.1f, 0.9f)))
        }
    }

    /** Detects relationship/action cues and produces NovelAI V4/V4.5 directional `source#` / `target#` tags. */
    fun buildInteractionActionTags(scenePrompt: String, interactionHint: String = "", characterCount: Int, useTags: Boolean = true): List<String> {
        if (characterCount < 2 || !useTags) return emptyList()
        val blob = listOf(scenePrompt, interactionHint).filter(String::isNotBlank).joinToString(" , ")
        if (blob.isBlank() || ACTION_TAG_PREFIX_REGEX.containsMatchIn(blob)) return emptyList()
        val matched = INTERACTION_RULES.firstOrNull { it.pattern.containsMatchIn(blob) }
            ?: return listOf("source#looking at another", "target#looking at another")
        return listOf(matched.sourceTag, matched.targetTag)
    }

    /** Generates per-character negative isolation tags to suppress other characters' hair/eye/outfit bleed. */
    fun buildPerCharacterNegativeIsolation(
        characters: List<String>,
        existingNegatives: List<String>,
        profiles: List<MultiCharacterProfile> = emptyList(),
        isNsfw: Boolean = false
    ): List<String> {
        if (characters.size < 2) return existingNegatives
        val extractedTraits = characters.mapIndexed { index, slot -> extractDistinctTraits(slot, profiles.getOrNull(index)) }
        return characters.indices.map { index ->
            val ownTraits = extractedTraits[index].mapTo(mutableSetOf()) { it.lowercase() }
            val foreignTraits = LinkedHashSet<String>()
            extractedTraits.forEachIndexed { otherIndex, traits ->
                if (otherIndex != index) traits.forEach { if (it.lowercase() !in ownTraits) foreignTraits += it }
            }
            val merged = ImagePromptQuality.mergeUniqueTags(existingNegatives.getOrNull(index).orEmpty().trim(), foreignTraits.joinToString(", "))
            if (isNsfw) NsfwPromptSanitizer.sanitizeNegativePrompt(merged) else merged
        }
    }

    /** Formats a non-slot multi-character prompt into segmented positional clauses with interaction cues. */
    fun formatFlattenedSegments(
        positive: String,
        characters: List<String>,
        centers: List<String>,
        profiles: List<MultiCharacterProfile> = emptyList(),
        interactionHint: String = "",
        useTags: Boolean = true
    ): String {
        if (characters.isEmpty()) return positive.trim()
        val separated = assignSeparatedCenters(characters.size, centers)
        val interactionCue = INTERACTION_RULES.firstOrNull { it.pattern.containsMatchIn("$positive $interactionHint") }?.segmentCue
            ?: if (characters.size >= 2) "interacting together" else ""
        val segments = characters.mapIndexed { idx, slot ->
            val posLabel = positionLabel(parseCenter(separated.getOrNull(idx))?.x ?: 0.5f, idx, characters.size)
            val cleanedSlot = if (useTags) {
                promptWords(stripNovelNames(slot, profiles, true))
                    .map { it.value.trim() }
                    .filterNot { word ->
                        val core = stripWeightWrapper(word).lowercase()
                        SOLO_TAG_REGEX.matches(core) || ACTION_TAG_PREFIX_REGEX.containsMatchIn(core)
                    }
                    .joinToString(", ")
            } else slot.trim()
            if (useTags) "$posLabel: $cleanedSlot" else "($posLabel) $cleanedSlot"
        }
        val cleanBase = stripContradictoryCountTags(positive, characters.size, profiles.map { it.gender }, useTags)
        return buildList {
            if (cleanBase.isNotBlank()) add(cleanBase)
            addAll(segments)
            if (interactionCue.isNotBlank() && !cleanBase.contains(interactionCue, ignoreCase = true)) add(interactionCue)
        }.joinToString(if (useTags) ", " else "\n")
    }

    private fun applyDirectionalInteractionTags(
        characters: List<String>,
        centers: List<String>,
        actionTags: List<String>,
        useTags: Boolean
    ): List<String> {
        if (!useTags || characters.size < 2) return characters
        return characters.mapIndexed { index, slot ->
            val cleanSlot = promptWords(slot).map { it.value.trim() }
                .filterNot { SOLO_TAG_REGEX.matches(stripWeightWrapper(it)) }.joinToString(", ")
            val posX = parseCenter(centers.getOrNull(index))?.x ?: 0.5f
            val anchor = when {
                posX <= 0.35f -> "on left"
                posX >= 0.65f -> "on right"
                else -> "centered"
            }
            val directionalTag = if (ACTION_TAG_PREFIX_REGEX.containsMatchIn(cleanSlot)) "" else actionTags.getOrNull(index).orEmpty()
            ImagePromptQuality.mergeUniqueTags(cleanSlot, anchor, directionalTag)
        }
    }

    private fun appendMissingCount(
        out: MutableList<String>,
        count: Int,
        singular: String,
        pluralSuffix: String,
        pluralRegex: Regex,
        existingCores: Set<String>
    ) {
        if (count >= 2 && existingCores.none { pluralRegex.matches(it) }) out += "$count$pluralSuffix"
        else if (count == 1 && singular !in existingCores && existingCores.none { pluralRegex.matches(it) }) out += singular
    }

    private fun extractDistinctTraits(slot: String, profile: MultiCharacterProfile?): List<String> = buildList {
        profile?.hairColor?.trim()?.takeIf(String::isNotEmpty)?.let { add(it.lowercase()) }
        profile?.eyeColor?.trim()?.takeIf(String::isNotEmpty)?.let { add(it.lowercase()) }
        profile?.outfitHint?.trim()?.takeIf(String::isNotEmpty)?.let { add(it.lowercase()) }
        HAIR_COLOR_REGEX.findAll(slot).forEach { add(it.value.lowercase().replace(Regex("""\s+"""), " ")) }
        EYE_COLOR_REGEX.findAll(slot).forEach { add(it.value.lowercase().replace(Regex("""\s+"""), " ")) }
    }.distinct()

    private val INTERACTION_TARGET_GENDER_REGEX = Regex(
        """\b(?:looking|gazing|staring|smiling|whispering|talking|reaching|leaning|hugging|kissing|holding|touching|patting|facing)\s+(?:at|to|toward|towards|with|on|against)?\s*(?:a|the|another)?\s*(?:girl|girls|woman|women|female|boy|boys|man|men|male)\b""",
        RegexOption.IGNORE_CASE
    )

    private fun inferGenderFromSlot(slot: String): String {
        val stripped = INTERACTION_TARGET_GENDER_REGEX.replace(slot, " ")
        val candidate = stripped.ifBlank { slot }
        val girlMatch = GIRL_HINT_REGEX.find(candidate)
        val boyMatch = BOY_HINT_REGEX.find(candidate)
        return when {
            girlMatch != null && boyMatch != null ->
                if (boyMatch.range.first < girlMatch.range.first) "boy" else "girl"
            girlMatch != null -> "girl"
            boyMatch != null -> "boy"
            else -> "other"
        }
    }

    private data class GenderCounts(val girls: Int, val boys: Int, val others: Int)

    private fun countGenders(genders: List<String>): GenderCounts {
        var girls = 0; var boys = 0; var others = 0
        for (raw in genders) {
            val g = raw.trim().lowercase()
            when {
                GIRL_HINT_REGEX.containsMatchIn(g) || g.contains("女") -> girls++
                BOY_HINT_REGEX.containsMatchIn(g) || g.contains("男") -> boys++
                else -> others++
            }
        }
        return GenderCounts(girls, boys, others)
    }

    private fun positionLabel(x: Float, index: Int, total: Int): String = when {
        x <= 0.35f -> "left character"
        x >= 0.65f -> "right character"
        total == 2 -> if (index == 0) "left character" else "right character"
        else -> "center character"
    }

    private fun parseCenter(raw: String?): SlotCenter? {
        val parts = raw?.trim().orEmpty().split(',', '，', ' ').map(String::trim).filter(String::isNotEmpty)
        if (parts.size < 2) return null
        val x = parts[0].toFloatOrNull()?.takeIf(Float::isFinite) ?: return null
        val y = parts[1].toFloatOrNull()?.takeIf(Float::isFinite) ?: return null
        return SlotCenter(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
    }

    private fun formatCenter(center: SlotCenter): String {
        fun fmt(v: Float): String {
            val tenths = (v.coerceIn(0.1f, 0.9f) * 10f).roundToInt().coerceIn(1, 9)
            return "${tenths / 10}.${tenths % 10}"
        }
        return "${fmt(center.x)},${fmt(center.y)}"
    }

    private fun stripWeightWrapper(token: String): String =
        WEIGHT_WRAPPER_REGEX.matchEntire(token.trim())?.groupValues?.get(1)?.trim() ?: token.trim()
}
