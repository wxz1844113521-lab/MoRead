package com.mozhi.reader.ai.media

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Persisted snapshots contain asset IDs, never credentials, transient URLs or image bytes. */
@Serializable
data class StyleSpec(
    val presetId: String = "watercolor",
    val natural: String = "soft watercolor illustration, muted palette, paper texture, gentle light",
    val tags: String = "watercolor, illustration, muted colors, paper texture, soft lighting",
    val negative: String = "text, watermark, lowres",
    val seed: Long? = null,
    val referenceIds: List<String> = emptyList(),
    val referenceStrength: Float = 0.6f,
    val informationExtracted: Float = 1f,
    /** Optional scene-planning rules stored with this creative preset, separate from API settings. */
    val planningInstruction: String = "",
    val fixedPositive: String = "",
    /** Retained legacy rules keep their original conversion/revision scope until explicitly copied. */
    val conversionInstruction: String = "",
    val legacySystemInstruction: String = "",
    val generation: RecipeGenerationParameters? = null,
    val size: String? = null,
    val schemaVersion: Int = 1,
    val sourceTemplateId: String? = null
)

internal data class PromptWord(val index: Int, val value: String)

/** Split comma tags without breaking the comma-delimited content of weighted `::...::` groups. */
internal fun promptWords(prompt: String): List<PromptWord> {
    val parts = mutableListOf<String>()
    var start = 0
    var weighted = false
    var index = 0
    while (index < prompt.length) {
        if (prompt.startsWith("::", index)) {
            weighted = !weighted
            index += 2
        } else {
            if (prompt[index] == ',' && !weighted) {
                parts += prompt.substring(start, index)
                start = index + 1
            }
            index++
        }
    }
    parts += prompt.substring(start)
    return parts.map(String::trim).filter(String::isNotEmpty).mapIndexed(::PromptWord)
}

internal fun removePromptWord(prompt: String, wordIndex: Int): String =
    promptWords(prompt).filterNot { it.index == wordIndex }.joinToString(", ") { it.value }

/** Literal source hints only; the user decides which conflicting fixed words to remove. */
internal fun StyleSpec.photographicTermsWithWatercolor(): List<PromptWord> {
    if (listOf(tags, natural).none { it.contains("watercolor", true) || it.contains("水彩") }) return emptyList()
    return promptWords(fixedPositive).filter {
        it.value.equals("realistic", true) || it.value.contains("photo", true) || it.value.contains("摄影")
    }
}

@Serializable
data class LookAttribute(val label: String, val value: String, val chapterIndex: Int? = null,
    val start: Int? = null, val end: Int? = null, val quote: String = "")

@Serializable
data class LookSpec(
    val id: String,
    val characterKey: String,
    val name: String,
    val sinceChapter: Int = 0,
    val natural: String = "",
    val tags: String = "",
    val attributes: List<LookAttribute> = emptyList(),
    val referenceIds: List<String> = emptyList(),
    val referenceStrength: Float = 0.6f,
    val fidelity: Float = 1f,
    val source: String = "manual"
)

@Serializable
data class ShotSpec(
    val cast: List<String> = emptyList(),
    val count: String = "",
    val action: String = "",
    val setting: String = "",
    val composition: String = "",
    val lighting: String = "",
    val mood: String = "",
    val wardrobe: String = "",
    val userDirection: String = "",
    val characterSlots: List<CharacterSlot> = emptyList()
) {
    /** Global scene fields only (excludes individual character slots when used as V4 base_caption). */
    fun sceneText() = listOf(count, action, setting, composition, lighting, mood, userDirection)
        .filter(String::isNotBlank).joinToString(", ")

    fun text() = listOf(count, action, wardrobe, setting, composition, lighting, mood, userDirection)
        .filter(String::isNotBlank).joinToString(", ")

    fun slotFor(characterKey: String): CharacterSlot? =
        characterSlots.firstOrNull { it.characterKey == characterKey }
}

@Serializable
enum class ReferenceKind { CHARACTER, STYLE }

@Serializable
enum class ImagePlanStatus { READY, DEGRADED_FALLBACK }

@Serializable
data class ReferenceSpec(val assetId: String, val kind: ReferenceKind, val characterKey: String? = null,
    val strength: Float = 0.6f, val informationExtracted: Float = 1f, val fidelity: Float = 1f)

/** Effective non-sensitive parameters retained with the image even after task history is cleared. */
@Serializable
data class RecipeGenerationParameters(
    val steps: Int? = null, val sampler: String? = null, val scale: Float? = null,
    val aspectRatio: String? = null, val resolution: String? = null
)

@Serializable
data class ImageRecipe(
    val version: Int = 1,
    val style: StyleSpec = StyleSpec(),
    val cast: List<LookSpec> = emptyList(),
    val shot: ShotSpec = ShotSpec(),
    val references: List<ReferenceSpec> = emptyList(),
    val seed: Long? = null,
    val size: String? = null,
    val backend: String = "",
    val promptOverride: String = "",
    /** Named dispatch preset captured before the paid request; safe to persist, contains no credentials. */
    val generationChannelPresetId: String? = null,
    val exactRequest: Boolean = false,
    val generation: RecipeGenerationParameters? = null,
    val referenceVersions: Map<String, String> = emptyMap(),
    val purpose: com.mozhi.reader.core.media.ImagePurpose = com.mozhi.reader.core.media.ImagePurpose.GENERAL,
    val nsfw: Boolean = false,
    val automaticRouting: Boolean = false,
    val seedIsAutomatic: Boolean = false,
    val promptDialectTags: Boolean? = null,
    /** True after a request has been assigned, so retry cannot silently pick another lane. */
    val generationChannelBound: Boolean = false,
    /** Non-credential configuration fingerprint captured by the durable queue before HTTP. */
    val generationChannelConfigHash: String = "",
    val evidence: List<ImageGenerationEvidence> = emptyList(),
    val editStrength: Float? = null,
    val taskInstruction: String = "",
    /** Set when the user explicitly opts in to legacy MaterialMacros/PromptChannels injection. */
    val useAdvancedRules: Boolean = false,
    val frozenCharacterPrompts: List<String>? = null,
    val characterCenters: List<List<SlotCenter>> = emptyList(),
    val characterNegativePrompts: List<String> = emptyList(),
    val savedAudit: ImageRequestAudit? = null,
    val editSourceVersion: String? = null,
    /** Set when both scene-planning routes fail; paid generation must not treat source text as a prepared prompt. */
    val planStatus: ImagePlanStatus = ImagePlanStatus.READY,
    /** Safe diagnostic label only; never stores source text or provider response bodies. */
    val planFailureReason: String = "",
    /** Characters of the (macro-expanded) source actually sent to the scene planner. */
    val plannerInputLength: Int = 0,
    /** Characters of the source covered by the planner window (head + tail). */
    val plannerSourceCovered: Int = 0,
    /** Characters of the source omitted from the planner window when the passage exceeded budget. */
    val plannerSourceUncovered: Int = 0,
    /** Natural paragraphs included in the bounded planner window. */
    val plannerSourceSegments: Int = 0,
    /** True when the passage exceeded the planner budget and only a head+tail window was sent. */
    val plannerSourceCompressed: Boolean = false,
    /** Number of comic panels inside this single image (1 = standard single illustration). */
    val comicPanelCount: Int = 1,
    /** Preserved art-style / artist tag prefix captured at freeze time so redraws never lose style. */
    val lockedStylePositive: String = "",
    /** Bilingual Chinese description captured alongside English prompts so inline edit opens instantly. */
    val chinesePromptSummary: String = "",
    /** True when created for an in-place wardrobe swap so anchor resolution downweights to face-lock only. */
    val wardrobeSwap: Boolean = false
) {
    fun encode(): String = ImageRecipeCodec.json.encodeToString(serializer(), this)
}

/** Applies the dispatch setting for a newly started interactive generation. */
internal fun ImageRecipe.forInteractiveGeneration(dispatchEnabled: Boolean): ImageRecipe =
    copy(automaticRouting = dispatchEnabled, generationChannelBound = false, generationChannelConfigHash = "")

object ImageRecipeCodec {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun decode(raw: String): ImageRecipe? = runCatching { json.decodeFromString<ImageRecipe>(raw) }.getOrNull()
    fun hasAutomaticRoutingField(raw: String): Boolean = runCatching {
        json.parseToJsonElement(raw).jsonObject.containsKey("automaticRouting")
    }.getOrDefault(false)
}

data class ImageCapabilities(
    val maxReferences: Int = 0,
    val maxCharacterReferences: Int = 0,
    val maxCharacters: Int = Int.MAX_VALUE,
    val perCharacterPrompt: Boolean = false,
    val seed: Boolean = false,
    val vibe: Boolean = false,
    val exclusiveCharacterAndStyle: Boolean = false,
    val characterReferenceCost: Int = 0,
    val tags: Boolean = false,
    val multilingual: Boolean = false,
    val imageToImage: Boolean = false,
    val supportsRedrawStrength: Boolean = false,
    /** True for Pixiv tag-search companion mode: skips AI style prefixes, negatives and English-only rules. */
    val pixivTagSearch: Boolean = false,
    /** Provider-side character budgets; null means the adapter has no verified limit. */
    val maxPromptChars: Int? = null,
    val maxNegativePromptChars: Int? = null,
    val maxCharacterPromptChars: Int? = null,
    /** True when a character estimate is used for an upstream token limit. */
    val promptCharLimitsAreEstimates: Boolean = false,
    /** Backend model family used for layered default anatomy/quality negative presets. */
    val modelFamily: ModelFamily = ModelFamily.GENERIC_TAGS
)

enum class ReferenceNotice { TEXT_ONLY, PRIMARY_CHARACTER_ONLY, REFERENCE_LIMIT, VIBE_WITHOUT_CHARACTER, SEED_UNSUPPORTED }
data class ReferencePlan(val references: List<ReferenceSpec>, val notices: List<ReferenceNotice>, val extraCostPerImage: Int)

/** Main character first, then style, then other characters. Text looks are never discarded. */
fun planReferences(capabilities: ImageCapabilities, cast: List<LookSpec>, style: StyleSpec, enabled: Boolean = true): ReferencePlan {
    if (!enabled) return ReferencePlan(emptyList(), emptyList(), 0)
    val people = cast.mapNotNull { look -> look.referenceIds.firstOrNull()?.let {
        ReferenceSpec(it, ReferenceKind.CHARACTER, look.characterKey, look.referenceStrength, fidelity = look.fidelity)
    } }
    val styles = style.referenceIds.take(3).map { ReferenceSpec(it, ReferenceKind.STYLE,
        strength = style.referenceStrength, informationExtracted = style.informationExtracted) }
    val notices = mutableListOf<ReferenceNotice>()
    if (capabilities.maxReferences == 0) {
        if (people.isNotEmpty() || styles.isNotEmpty()) notices += ReferenceNotice.TEXT_ONLY
        return ReferencePlan(emptyList(), notices, 0)
    }
    val selectedPeople = people.take(capabilities.maxCharacterReferences)
    if (people.size > selectedPeople.size) notices += ReferenceNotice.PRIMARY_CHARACTER_ONLY
    val selectedStyles = if (selectedPeople.isNotEmpty() && capabilities.exclusiveCharacterAndStyle) {
        if (styles.isNotEmpty()) notices += ReferenceNotice.VIBE_WITHOUT_CHARACTER
        emptyList()
    } else styles
    val ordered = selectedPeople.take(1) + selectedStyles + selectedPeople.drop(1)
    val selected = ordered.distinctBy { it.assetId to it.kind }.take(capabilities.maxReferences)
    if (selected.size < ordered.size) notices += ReferenceNotice.REFERENCE_LIMIT
    // NovelAI recommends keeping the sum of Vibe strengths <= 1.
    val total = selected.filter { it.kind == ReferenceKind.STYLE }.sumOf { it.strength.toDouble() }.coerceAtLeast(1.0)
    return ReferencePlan(selected.map { if (capabilities.vibe && it.kind == ReferenceKind.STYLE)
        it.copy(strength = (it.strength / total).toFloat()) else it }, notices,
        selected.count { it.kind == ReferenceKind.CHARACTER } * capabilities.characterReferenceCost)
}

fun visibleLook(looks: List<LookSpec>, characterKey: String, chapterIndex: Int): LookSpec? =
    looks.filter { it.characterKey == characterKey && it.sinceChapter <= chapterIndex }
        .maxWithOrNull(compareBy<LookSpec> { it.sinceChapter }.thenBy { it.id })

data class AssembledPrompt(
    val prompt: String,
    val base: String,
    val characterPrompts: List<String>,
    val negative: String,
    val characterCenters: List<List<SlotCenter>> = emptyList(),
    val characterNegativePrompts: List<String> = emptyList()
)

object RecipeAssembler {
    fun assemble(recipe: ImageRecipe, capabilities: ImageCapabilities): AssembledPrompt {
        val style = if (capabilities.pixivTagSearch) ""
        else if (capabilities.tags) recipe.style.tags.ifBlank { recipe.style.natural }
        else recipe.style.natural.ifBlank { recipe.style.tags }
        val fixedPositive = if (capabilities.pixivTagSearch) "" else recipe.style.fixedPositive
        val slotsByKey = recipe.shot.characterSlots.associateBy { it.characterKey }
        val characters = recipe.frozenCharacterPrompts ?: recipe.cast.map { look ->
            ImagePromptQuality.mergeCharacterDescription(look, slotsByKey[look.characterKey], capabilities.tags)
        }
        val characterNegatives = if (capabilities.perCharacterPrompt && characters.isNotEmpty() &&
            recipe.characterNegativePrompts.any { it.isNotBlank() }
        ) {
            characters.indices.map { i -> recipe.characterNegativePrompts.getOrElse(i) { "" } }
        } else {
            emptyList()
        }
        val centers: List<List<SlotCenter>> = when {
            recipe.characterCenters.isNotEmpty() -> recipe.characterCenters
            capabilities.perCharacterPrompt && characters.isNotEmpty() -> {
                val explicitCenters = recipe.cast.map { look -> slotsByKey[look.characterKey]?.center?.clamped() }
                if (explicitCenters.any { it != null }) {
                    val fallbacks = ImagePromptQuality.defaultCentersFor(characters.size)
                    characters.indices.map { i -> listOf(explicitCenters.getOrNull(i) ?: fallbacks[i]) }
                } else if (characters.size > 1) {
                    ImagePromptQuality.defaultCentersFor(characters.size).map { listOf(it) }
                } else {
                    emptyList()
                }
            }
            else -> emptyList()
        }
        val scenePart = if (capabilities.perCharacterPrompt && recipe.shot.characterSlots.isNotEmpty()) {
            recipe.shot.sceneText()
        } else {
            recipe.shot.text()
        }
        val base = if (capabilities.tags) {
            ImagePromptQuality.mergeUniqueTags(style, fixedPositive, scenePart)
        } else {
            listOf(style, fixedPositive, scenePart).filter(String::isNotBlank).joinToString(", ")
        }
        val natural = buildString {
            append("Style: ").append(style)
            if (recipe.style.fixedPositive.isNotBlank()) append("\nQuality/Style cues: ").append(recipe.style.fixedPositive)
            if (recipe.shot.count.isNotBlank()) append("\nSubjects: ").append(recipe.shot.count)
            recipe.cast.zip(characters).forEach { (look, description) ->
                append("\nCharacter ").append(look.name).append(": ").append(description)
            }
            val globalScene = if (recipe.shot.characterSlots.isNotEmpty()) {
                listOf(recipe.shot.action, recipe.shot.setting, recipe.shot.composition, recipe.shot.lighting, recipe.shot.mood, recipe.shot.userDirection)
                    .filter(String::isNotBlank).joinToString(", ")
            } else {
                recipe.shot.text()
            }
            if (globalScene.isNotBlank()) append("\nScene: ").append(globalScene)
            if (recipe.references.isNotEmpty()) {
                recipe.references.forEachIndexed { index, ref ->
                    append("\nReference ").append(index + 1).append(": ")
                    append(if (ref.kind == ReferenceKind.STYLE) "visual style only" else
                        "identity and appearance of ${recipe.cast.firstOrNull { it.characterKey == ref.characterKey }?.name.orEmpty()}")
                }
            }
        }
        val prompt = recipe.promptOverride.ifBlank {
            if (!capabilities.tags) natural
            else if (capabilities.perCharacterPrompt) base
            else ImagePromptQuality.mergeUniqueTags(base, *characters.toTypedArray())
        }
        val effectiveNegative = if (capabilities.pixivTagSearch) {
            ""
        } else if (recipe.exactRequest) {
            recipe.style.negative
        } else {
            val presetNegative = if (capabilities.tags) {
                ImagePromptQuality.defaultNegativeFor(capabilities.modelFamily)
            } else {
                ""
            }
            val merged = ImagePromptQuality.mergeUniqueTags(recipe.style.negative, presetNegative)
            ImagePromptQuality.stripStyleConflictingNegatives(merged, prompt)
        }
        return AssembledPrompt(
            prompt = prompt,
            base = recipe.promptOverride.ifBlank { base },
            characterPrompts = characters,
            negative = effectiveNegative,
            characterCenters = centers,
            characterNegativePrompts = characterNegatives
        )
    }
}

object ShotParser {
    fun parse(raw: String, allowedKeys: Set<String>): ShotSpec {
        val clean = com.mozhi.reader.ai.client.ThinkingBlockStripper.strip(raw)
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val shot = ImageRecipeCodec.json.decodeFromString<ShotSpec>(clean)
        val filteredCast = shot.cast.filter { it in allowedKeys }.distinct()
        val filteredSlots = shot.characterSlots
            .filter { it.characterKey in allowedKeys }
            .distinctBy { it.characterKey }
            .map { it.copy(center = it.center?.clamped()) }
        val mergedCast = (filteredCast + filteredSlots.map { it.characterKey }).distinct()
        require(
            (shot.text().isNotBlank() || filteredSlots.any { it.hasContent() }) &&
                shot.text().length <= 12_000
        )
        return shot.copy(cast = mergedCast, characterSlots = filteredSlots)
    }
}

data class StylePreset(val id: String, val natural: String, val tags: String = natural)
val IMAGE_STYLE_PRESETS = listOf(
    StylePreset("novel-scene", "novel illustration, readable composition, one clear story moment, no text",
        "novel illustration, readable composition, one clear story moment, no text"),
    StylePreset("watercolor", "soft watercolor illustration, muted palette, paper texture, gentle light"),
    StylePreset("painting", "painterly illustration, rich brush strokes, dramatic light"),
    StylePreset("cel", "cel shading, anime illustration, clean linework, flat colors"),
    StylePreset("ink", "Chinese ink wash painting, expressive ink, generous negative space"),
    StylePreset("pencil", "pencil sketch, graphite on paper, delicate linework, monochrome"),
    StylePreset("storybook", "vintage storybook illustration, warm muted colors, subtle grain")
)
