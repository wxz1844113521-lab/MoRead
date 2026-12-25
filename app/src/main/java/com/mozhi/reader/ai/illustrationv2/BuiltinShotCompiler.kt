package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.stpreset.StImageReplyParser
import com.mozhi.reader.ai.stpreset.StShotAnchorMapper
import kotlin.math.abs
import kotlin.math.roundToInt

/** Deterministic local compilation result of one planned shot (no extra LLM calls). */
data class CompiledBuiltinPrompt(
    val positive: String,
    val characterPrompts: List<String>,
    val characterCenters: List<String>,
    val characterKeys: List<String>,
    val size: String,
    val rating: String,
    val anchorText: String
)

/** Compiled shot bound to its exact UTF-16 UTF-16 passage in the chapter body. */
data class CompiledBuiltinShot(
    val order: Int,
    val passage: SelectedPassage,
    val anchorText: String,
    val title: String,
    val summary: String,
    val rating: String,
    val size: String,
    val positive: String,
    val characterPrompts: List<String>,
    val characterCenters: List<String>,
    val characterKeys: List<String>,
    val planned: BuiltinPlannedShot
)

data class CompiledBuiltinBatch(
    val shots: List<CompiledBuiltinShot>,
    val lastStart: Int
)

/**
 * Zero-cost local compiler turning [BuiltinPlannedShot]s into NovelAI-ready scene/character prompts:
 * count words, rating prefix, snapped 5x5 positions, registered-cast appearance/outfit injection,
 * autonomous WxH extraction/stripping, and flexible anchor mapping through [StShotAnchorMapper].
 */
object BuiltinShotCompiler {
    const val DEFAULT_SIZE = "832x1216"
    const val DEFAULT_RATING = "sfw"

    private val GRID = listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)
    private val SIZE_REGEX = Regex("""(?<![0-9A-Za-z])(\d{2,5})\s*[xX×]\s*(\d{2,5})(?![0-9A-Za-z])""")
    private val NUDE_REGEX = Regex("""\b(nude|naked|topless)\b""", RegexOption.IGNORE_CASE)
    private val NAME_NOTE_REGEX = Regex("""[（(【\[][^）)】\]]*[）)】\]]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val EMPTY_LABEL_REGEX = Regex("""^(?:size|resolution|aspect(?:\s*ratio)?)\s*:?\s*$""", RegexOption.IGNORE_CASE)
    private val GIRL_REGEX = Regex("""\b(girl|girls|female|woman|women)\b""", RegexOption.IGNORE_CASE)
    private val BOY_REGEX = Regex("""\b(boy|boys|male|men|man)\b""", RegexOption.IGNORE_CASE)
    private val NSFW_HINTS = listOf("nsfw", "explicit", "r18", "r-18", "adult", "questionable", "mature", "18+")
    private const val MIN_SIZE = 64
    private const val MAX_SIZE = 8192

    private enum class GenderKind { GIRL, BOY, OTHER }

    private data class CompiledCharacter(
        val prompt: String,
        val center: String,
        val key: String,
        val gender: String
    )

    fun normalizeCharacterName(name: String): String {
        var value = name.trim()
        while (NAME_NOTE_REGEX.containsMatchIn(value)) {
            value = NAME_NOTE_REGEX.replace(value, "")
        }
        return WHITESPACE_REGEX.replace(value, " ").trim()
    }

    fun snapCoordinate(value: Float): Float {
        if (!value.isFinite()) return 0.5f
        val clamped = value.coerceIn(0f, 1f)
        return GRID.minByOrNull { abs(it - clamped) } ?: 0.5f
    }

    fun positionWordFor(x: Float): String = when {
        x <= 0.3f -> "on left"
        x >= 0.7f -> "on right"
        else -> "centered"
    }

    fun normalizeRating(raw: String, fallback: String = DEFAULT_RATING): String {
        val source = raw.trim().lowercase().ifBlank { fallback.trim().lowercase() }
        return if (NSFW_HINTS.any { source.contains(it) }) "nsfw" else "sfw"
    }

    fun isNudeShot(shot: BuiltinPlannedShot): Boolean {
        val texts = buildList {
            add(shot.rating)
            add(shot.scene)
            add(shot.composition.shot)
            add(shot.composition.camera)
            add(shot.composition.layout)
            add(shot.composition.lighting)
            add(shot.interaction)
            shot.characters.forEach { character ->
                add(character.appearance)
                add(character.outfit)
                add(character.pose)
                add(character.action)
                add(character.expression)
                add(character.gaze)
                add(character.tags.joinToString(", "))
            }
        }
        return texts.any { NUDE_REGEX.containsMatchIn(it) }
    }

    fun extractSize(shot: BuiltinPlannedShot, defaultSize: String = DEFAULT_SIZE): String {
        val candidates = buildList {
            add(shot.size)
            add(shot.scene)
            add(shot.composition.shot)
            add(shot.composition.camera)
            add(shot.composition.layout)
            add(shot.composition.lighting)
            add(shot.interaction)
            shot.characters.forEach { character ->
                add(character.appearance)
                add(character.outfit)
                add(character.pose)
                add(character.action)
                add(character.expression)
                add(character.gaze)
                add(character.tags.joinToString(", "))
            }
        }
        for (candidate in candidates) {
            val match = SIZE_REGEX.find(candidate) ?: continue
            val width = match.groupValues[1].toIntOrNull() ?: continue
            val height = match.groupValues[2].toIntOrNull() ?: continue
            if (width in MIN_SIZE..MAX_SIZE && height in MIN_SIZE..MAX_SIZE) return "${width}x${height}"
        }
        return defaultSize.trim()
    }

    fun compilePrompt(
        shot: BuiltinPlannedShot,
        cast: List<BuiltinCastMember> = emptyList(),
        defaultRating: String = DEFAULT_RATING,
        defaultSize: String? = null,
        useTags: Boolean = true,
        requireEnglish: Boolean = true,
        isNsfw: Boolean = false
    ): CompiledBuiltinPrompt {
        val rating = normalizeRating(shot.rating, if (isNsfw) "nsfw" else defaultRating)
        val nude = isNudeShot(shot) || isNsfw || rating == "nsfw"
        val characters = shot.characters.mapNotNull {
            compileCharacter(it, cast, nude, useTags = useTags, requireEnglish = requireEnglish)
        }
        val positiveParts = buildList {
            if (useTags) {
                add(rating)
                addAll(subjectCountTags(characters.map { it.gender }))
            }
            add(shot.scene)
            add(shot.composition.shot)
            add(shot.composition.camera)
            add(shot.composition.layout)
            add(shot.composition.lighting)
            add(shot.interaction)
        }
        val positive = if (useTags) {
            splitTags(positiveParts).joinToString(", ")
        } else {
            positiveParts.map { SIZE_REGEX.replace(it, " ").trim() }.filter(String::isNotBlank).joinToString(", ")
        }
        val effectiveDefaultSize = defaultSize ?: if (useTags) DEFAULT_SIZE else ""
        val anchor = shot.source.trim().ifBlank { shot.moment.trim() }.ifBlank { shot.title.trim() }
        val normalizedAnchor = WHITESPACE_REGEX.replace(anchor, " ").trim()
        return CompiledBuiltinPrompt(
            positive = positive,
            characterPrompts = characters.map { it.prompt },
            characterCenters = characters.map { it.center },
            characterKeys = characters.map { it.key }.filter(String::isNotBlank).distinct(),
            size = extractSize(shot, effectiveDefaultSize),
            rating = rating,
            anchorText = normalizedAnchor
        )
    }

    fun compile(
        body: String,
        chapterIndex: Int,
        readableEnd: Int,
        shots: List<BuiltinPlannedShot>,
        cast: List<BuiltinCastMember> = emptyList(),
        stableAnchor: String = "builtin-multi",
        startOrder: Int = 0,
        defaultRating: String = DEFAULT_RATING,
        defaultSize: String? = null,
        useTags: Boolean = true,
        requireEnglish: Boolean = true,
        isNsfw: Boolean = false
    ): List<CompiledBuiltinShot> = compileWithCursor(
        body, chapterIndex, readableEnd, shots, cast, stableAnchor, startOrder,
        defaultRating, defaultSize, useTags, requireEnglish, isNsfw
    ).shots

    fun compileWithCursor(
        body: String,
        chapterIndex: Int,
        readableEnd: Int,
        shots: List<BuiltinPlannedShot>,
        cast: List<BuiltinCastMember> = emptyList(),
        stableAnchor: String = "builtin-multi",
        startOrder: Int = 0,
        defaultRating: String = DEFAULT_RATING,
        defaultSize: String? = null,
        useTags: Boolean = true,
        requireEnglish: Boolean = true,
        isNsfw: Boolean = false,
        initialLastStart: Int = -1,
        streamingOrder: Boolean = false
    ): CompiledBuiltinBatch {
        if (shots.isEmpty()) return CompiledBuiltinBatch(emptyList(), initialLastStart)
        val prompts = shots.map {
            compilePrompt(
                shot = it,
                cast = cast,
                defaultRating = defaultRating,
                defaultSize = defaultSize,
                useTags = useTags,
                requireEnglish = requireEnglish,
                isNsfw = isNsfw
            )
        }
        val images = prompts.mapIndexed { index, prompt ->
            val order = startOrder + index
            val planned = shots[index]
            StImageReplyParser.StParsedImage(
                order = order,
                regex = prompt.anchorText.ifBlank { "builtin-shot-${order + 1}" },
                titleStyled = planned.title.ifBlank { planned.moment },
                tagThink = "",
                size = prompt.size,
                sceneComposition = prompt.positive,
                characters = prompt.characterPrompts.mapIndexed { charIndex, text ->
                    StImageReplyParser.StParsedCharacter(
                        index = charIndex,
                        prompt = text,
                        centers = prompt.characterCenters.getOrElse(charIndex) { "0.5,0.5" },
                        uc = ""
                    )
                }
            )
        }
        val mapped = StShotAnchorMapper.mapWithCursor(
            chapterBody = body,
            chapterIndex = chapterIndex,
            readableEnd = readableEnd,
            images = images,
            stableAnchor = stableAnchor,
            flexible = true,
            initialLastStart = initialLastStart,
            streamingOrder = streamingOrder
        )
        val compiled = mapped.shots.mapIndexed { index, mappedShot ->
            val prompt = prompts[index]
            val planned = shots[index]
            CompiledBuiltinShot(
                order = mappedShot.image.order,
                passage = mappedShot.passage,
                anchorText = prompt.anchorText,
                title = images[index].titleStyled,
                summary = shotSummary(planned),
                rating = prompt.rating,
                size = prompt.size,
                positive = prompt.positive,
                characterPrompts = prompt.characterPrompts,
                characterCenters = prompt.characterCenters,
                characterKeys = prompt.characterKeys,
                planned = planned
            )
        }
        return CompiledBuiltinBatch(compiled, mapped.lastStart)
    }

    private fun compileCharacter(
        plan: BuiltinCharacterPlan,
        cast: List<BuiltinCastMember>,
        nude: Boolean,
        useTags: Boolean,
        requireEnglish: Boolean
    ): CompiledCharacter? {
        val normalizedName = normalizeCharacterName(plan.name)
        val match = matchCastMember(normalizedName, cast)
        val hasContent = normalizedName.isNotBlank() || match != null || plan.appearance.isNotBlank() ||
            plan.outfit.isNotBlank() || plan.pose.isNotBlank() || plan.action.isNotBlank() ||
            plan.expression.isNotBlank() || plan.gaze.isNotBlank() || plan.tags.isNotEmpty()
        if (!hasContent) return null
        fun usableBaseline(value: String): Boolean = value.isNotBlank() && (!requireEnglish || !value.containsHan())
        val appearanceParts = ArrayList<String>()
        val outfitParts = ArrayList<String>()
        if (match != null) {
            if (usableBaseline(match.appearance)) {
                val baseApp = if (nude) NsfwPromptSanitizer.stripWardrobeTokens(match.appearance, tags = useTags)
                else match.appearance
                if (baseApp.isNotBlank()) appearanceParts += baseApp
            }
            if (plan.appearance.isNotBlank()) {
                appearanceParts += plan.appearance
            }
            if (!nude) {
                if (usableBaseline(match.outfit)) outfitParts += match.outfit
                if (plan.outfit.isNotBlank()) outfitParts += plan.outfit
            } else if (plan.outfit.isNotBlank() && !sameTagSet(plan.outfit, match.outfit)) {
                outfitParts += plan.outfit
            }
        } else {
            if (plan.appearance.isNotBlank()) {
                appearanceParts += plan.appearance
            }
            if (plan.outfit.isNotBlank()) outfitParts += plan.outfit
        }
        val snappedX = snapCoordinate(plan.position.x)
        val snappedY = snapCoordinate(plan.position.y)
        val rawParts = buildList {
            addAll(appearanceParts)
            addAll(outfitParts)
            add(plan.pose)
            add(plan.action)
            add(plan.expression)
            add(plan.gaze)
            addAll(plan.tags)
            add(plan.position.depth)
            if (useTags) add(positionWordFor(snappedX))
        }
        val prompt = if (useTags) {
            splitTags(rawParts).joinToString(", ")
        } else {
            rawParts.map { SIZE_REGEX.replace(it, " ").trim() }.filter(String::isNotBlank).joinToString(", ")
        }
        return CompiledCharacter(
            prompt = prompt,
            center = "${formatTenth(snappedX)},${formatTenth(snappedY)}",
            key = match?.key.orEmpty(),
            gender = plan.gender
        )
    }

    private fun subjectCountTags(genders: List<String>): List<String> {
        if (genders.isEmpty()) return listOf("no humans")
        var girls = 0
        var boys = 0
        var others = 0
        genders.forEach { gender ->
            when (genderKind(gender)) {
                GenderKind.GIRL -> girls++
                GenderKind.BOY -> boys++
                GenderKind.OTHER -> others++
            }
        }
        val tags = ArrayList<String>()
        if (girls == 1) tags += "1girl" else if (girls > 1) tags += "${girls}girls"
        if (boys == 1) tags += "1boy" else if (boys > 1) tags += "${boys}boys"
        if (others == 1) tags += "1other" else if (others > 1) tags += "${others}others"
        return if (tags.isEmpty()) listOf("no humans") else tags
    }

    private fun genderKind(raw: String): GenderKind {
        val value = raw.trim().lowercase()
        if (value.isEmpty()) return GenderKind.OTHER
        if (GIRL_REGEX.containsMatchIn(value) || value.contains("女")) return GenderKind.GIRL
        if (BOY_REGEX.containsMatchIn(value) || value.contains("男")) return GenderKind.BOY
        return GenderKind.OTHER
    }

    private fun splitTags(parts: List<String>): List<String> {
        val result = ArrayList<String>()
        val seen = HashSet<String>()
        for (part in parts) {
            if (part.isBlank()) continue
            val withoutSize = SIZE_REGEX.replace(part, " ")
            for (raw in withoutSize.split(',', '\n', '，')) {
                val tag = WHITESPACE_REGEX.replace(raw, " ").trim().trim(';', '|')
                if (tag.isEmpty() || EMPTY_LABEL_REGEX.matches(tag)) continue
                if (seen.add(tag.lowercase())) result += tag
            }
        }
        return result
    }

    private fun sameTagSet(left: String, right: String): Boolean {
        val leftTags = splitTags(listOf(left)).map { it.lowercase() }.toSet()
        val rightTags = splitTags(listOf(right)).map { it.lowercase() }.toSet()
        return leftTags == rightTags
    }

    private fun formatTenth(value: Float): String {
        val tenths = (value * 10f).roundToInt().coerceIn(1, 9)
        return "${tenths / 10}.${tenths % 10}"
    }

    internal fun matchCastMember(
        normalizedName: String,
        cast: List<BuiltinCastMember>
    ): BuiltinCastMember? {
        if (normalizedName.isBlank() || cast.isEmpty()) return null
        val exact = cast.firstOrNull { member ->
            val castName = normalizeCharacterName(member.name)
            castName.equals(normalizedName, ignoreCase = true) ||
                (member.key.isNotBlank() && member.key.equals(normalizedName, ignoreCase = true)) ||
                member.aliases.any { normalizeCharacterName(it).equals(normalizedName, ignoreCase = true) }
        }
        if (exact != null || normalizedName.length < 2) return exact
        val fuzzy = cast.filter { member ->
            val names = (listOf(member.name) + member.aliases)
                .map(::normalizeCharacterName)
                .filter { it.length >= 2 }
            names.any { candidate ->
                candidate.contains(normalizedName, ignoreCase = true) ||
                    normalizedName.contains(candidate, ignoreCase = true)
            }
        }
        return fuzzy.singleOrNull()
    }

    private fun shotSummary(shot: BuiltinPlannedShot): String =
        shot.title.trim().ifBlank { shot.moment.trim() }.ifBlank { shot.source.trim() }
            .ifBlank { shot.scene.trim() }.take(120)
}
