package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.outfitSignature
import com.mozhi.reader.ai.novel.resolvePreferredOutfitAsset
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.novel.NovelMarksCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Source of the wardrobe outfit selected for an inline illustration or snapshot. */
enum class WardrobeOutfitSource {
    /** Explicitly pinned by the user in the character wardrobe (`novelPreferredOutfits`). */
    PREFERRED,
    /** Latest confirmed drawn outfit asset at or before the target chapter timeline. */
    CHAPTER_TIMELINE,
    /** Explicit `__BASE__` choice or no active outfit variant; keeps default base outfit. */
    DEFAULT_BASE,
    /** Intimate / NSFW mode: wardrobe and default clothing words are strictly suppressed. */
    NSFW_SUPPRESSED
}

/** Resolved outfit decision for a single character at a specific book/chapter. */
data class ResolvedWardrobeOutfit(
    val characterKey: String,
    val source: WardrobeOutfitSource,
    val signature: String? = null,
    val outfitPrompt: String = "",
    val summary: String = "",
    val chapterIndex: Int? = null,
    val referenceImagePath: String? = null
)

/**
 * Bridges character wardrobe choices (`novelPreferredOutfits`, drawn `SPRITE_OUTFIT` assets,
 * and confirmed `ChapterStageMarkEntity` outfit records) into inline illustration planning,
 * selection direct snapshots, and one-tap in-place outfit swaps.
 */
object WardrobeInlineArtBridge {
    private const val EVIDENCE_SOURCE = "wardrobe-outfit"
    private val lenientJson = Json { ignoreUnknownKeys = true }

    /**
     * Returns true whenever the generation must obey intimate/NSFW rules:
     * never inject wardrobe or default everyday clothing, preserve face-lock & permanent traits,
     * and never fall back to censored models.
     */
    fun isIntimateOrNsfw(
        explicitNsfw: Boolean,
        sourceText: String = "",
        chapterTitle: String = "",
        prompt: String = ""
    ): Boolean = explicitNsfw ||
        NsfwPromptSanitizer.containsNsfwSignal(prompt) ||
        ChapterNsfwDetector.detect(sourceText, chapterTitle).isNsfw

    /** Parses `StageArtAssetEntity.prompt` encoded as `"$chapterIndex|$signature|$outfit"`. */
    fun parseOutfitAssetPrompt(rawPrompt: String): Pair<Int?, String> {
        val parts = rawPrompt.split('|', limit = 3)
        return when {
            parts.size >= 3 -> parts[0].trim().toIntOrNull() to parts[2].trim()
            parts.size == 2 -> parts[0].trim().toIntOrNull() to parts[1].trim()
            else -> null to rawPrompt.trim()
        }
    }

    /** Resolves one character's active wardrobe outfit for [bookId] and [chapterIndex]. */
    fun resolveOutfitForCharacter(
        bookId: Long,
        characterKey: String,
        characterName: String,
        chapterIndex: Int,
        preferredOutfits: Map<String, String>,
        assets: List<StageArtAssetEntity>,
        marks: List<ChapterStageMarkEntity>,
        validImagePaths: Map<Long, String> = emptyMap(),
        baseOutfitPrompt: String = "",
        isNsfw: Boolean = false
    ): ResolvedWardrobeOutfit {
        if (isNsfw) return ResolvedWardrobeOutfit(characterKey, WardrobeOutfitSource.NSFW_SUPPRESSED)
        val preferred = preferredOutfits["$bookId:$characterKey"]?.trim().orEmpty()
        if (preferred == StageSettings.BASE_OUTFIT_CHOICE) {
            return ResolvedWardrobeOutfit(characterKey, WardrobeOutfitSource.DEFAULT_BASE, StageSettings.BASE_OUTFIT_CHOICE, baseOutfitPrompt.trim())
        }
        if (preferred.isNotEmpty()) {
            resolvePreferredOutfitAsset(assets, characterKey, chapterIndex, preferred)
                ?.takeIf { it.name.endsWith("#$preferred") }
                ?.let { asset ->
                    val (sinceChapter, outfitText) = parseOutfitAssetPrompt(asset.prompt)
                    if (outfitText.isNotBlank()) {
                        return ResolvedWardrobeOutfit(
                            characterKey, WardrobeOutfitSource.PREFERRED, preferred, outfitText,
                            outfitText, sinceChapter, validImagePaths[asset.illustrationId]
                        )
                    }
                }
            findPreferredOutfitInMarks(marks, characterKey, characterName, preferred)?.let { return it }
        }
        resolvePreferredOutfitAsset(assets, characterKey, chapterIndex, preferredChoice = null)?.let { asset ->
            val (sinceChapter, outfitText) = parseOutfitAssetPrompt(asset.prompt)
            val sig = asset.name.substringAfter('#', "").ifBlank { null }
            if (outfitText.isNotBlank()) {
                return ResolvedWardrobeOutfit(
                    characterKey, WardrobeOutfitSource.CHAPTER_TIMELINE, sig, outfitText,
                    outfitText, sinceChapter, validImagePaths[asset.illustrationId]
                )
            }
        }
        return ResolvedWardrobeOutfit(characterKey, WardrobeOutfitSource.DEFAULT_BASE, outfitPrompt = baseOutfitPrompt.trim())
    }

    private fun findPreferredOutfitInMarks(
        marks: List<ChapterStageMarkEntity>,
        characterKey: String,
        characterName: String,
        preferredSignature: String
    ): ResolvedWardrobeOutfit? {
        val candidates = marks
            .filter { it.status == NovelMarkDirector.STATUS_DONE }
            .sortedByDescending { it.chapterIndex }
        for (entity in candidates) {
            val decoded = NovelMarksCodec.decode(entity.marksJson) ?: continue
            for (change in decoded.outfits) {
                val matchesChar = change.name.equals(characterKey, ignoreCase = true) ||
                    (characterName.isNotBlank() && change.name.equals(characterName, ignoreCase = true))
                val matchesSig = outfitSignature(characterKey, change.outfit) == preferredSignature
                val text = change.outfit.trim()
                if (matchesSig && (matchesChar || characterName.isBlank()) && text.isNotEmpty()) {
                    return ResolvedWardrobeOutfit(
                        characterKey, WardrobeOutfitSource.PREFERRED, preferredSignature,
                        text, change.summary.ifBlank { text }, entity.chapterIndex
                    )
                }
            }
        }
        return null
    }

    /** Strips everyday wardrobe tokens for NSFW while strictly keeping hair/eyes/face and face-lock refs. */
    fun sanitizeLookForNsfw(look: LookSpec): LookSpec = look.copy(
        natural = NsfwPromptSanitizer.stripWardrobeTokens(
            look.natural,
            tags = !look.natural.containsHan()
        ).trim(),
        tags = NsfwPromptSanitizer.stripWardrobeTokens(look.tags, tags = true).trim()
    )

    /** Applies a resolved wardrobe decision to a character [LookSpec] while preserving face-lock refs. */
    fun applyOutfitToLook(
        look: LookSpec,
        resolved: ResolvedWardrobeOutfit,
        tags: Boolean = true
    ): LookSpec = when (resolved.source) {
        WardrobeOutfitSource.NSFW_SUPPRESSED -> sanitizeLookForNsfw(look)
        WardrobeOutfitSource.DEFAULT_BASE -> look
        WardrobeOutfitSource.PREFERRED, WardrobeOutfitSource.CHAPTER_TIMELINE -> {
            val outfit = resolved.outfitPrompt.trim()
            if (outfit.isEmpty()) look
            else {
                val cleanedNatural = NsfwPromptSanitizer.stripWardrobeTokens(
                    look.natural,
                    tags = !look.natural.containsHan()
                ).trim()
                val cleanedTags = NsfwPromptSanitizer.stripWardrobeTokens(look.tags, tags = true).trim()
                look.copy(
                    natural = mergeDescription(cleanedNatural, outfit, tags = false),
                    tags = if (tags || cleanedTags.isNotBlank()) mergeDescription(cleanedTags, outfit, tags = true) else look.tags
                )
            }
        }
    }

    private fun mergeDescription(base: String, outfit: String, tags: Boolean): String =
        if (tags) ImagePromptQuality.mergeUniqueTags(base, outfit)
        else listOf(base, outfit).filter(String::isNotBlank).joinToString(", ")

    /** Patches a planned [ImageRecipe] with resolved wardrobe outfits or strict NSFW suppression. */
    fun applyWardrobeToRecipe(
        recipe: ImageRecipe,
        resolvedByKey: Map<String, ResolvedWardrobeOutfit>,
        isNsfw: Boolean,
        tags: Boolean = true
    ): ImageRecipe {
        if (isNsfw) {
            return recipe.copy(
                nsfw = true,
                cast = recipe.cast.map(::sanitizeLookForNsfw),
                shot = recipe.shot.copy(
                    wardrobe = "",
                    characterSlots = recipe.shot.characterSlots.map { it.copy(wardrobe = "") }
                ),
                style = recipe.style.copy(negative = NsfwPromptSanitizer.sanitizeNegativePrompt(recipe.style.negative)),
                evidence = recipe.evidence.filterNot { it.source == EVIDENCE_SOURCE } +
                    ImageGenerationEvidence(ImageEvidenceKind.Character, EVIDENCE_SOURCE, "nsfw-suppressed", ImageEvidenceStatus.Skipped, "nsfw-no-wardrobe")
            )
        }
        if (resolvedByKey.isEmpty()) return recipe
        val activeOverrides = resolvedByKey.filterValues {
            (it.source == WardrobeOutfitSource.PREFERRED || it.source == WardrobeOutfitSource.CHAPTER_TIMELINE) &&
                it.outfitPrompt.isNotBlank()
        }
        if (activeOverrides.isEmpty()) return recipe
        val updatedCast = recipe.cast.map { look ->
            activeOverrides[look.characterKey]?.let { applyOutfitToLook(look, it, tags) } ?: look
        }
        val updatedSlots = recipe.shot.characterSlots.map { slot ->
            val override = activeOverrides[slot.characterKey]
            if (override != null) slot.copy(wardrobe = override.outfitPrompt) else slot
        }
        val clearGlobalShotWardrobe = recipe.cast.size == 1 &&
            recipe.cast.first().characterKey in activeOverrides
        val updatedShot = recipe.shot.copy(
            wardrobe = if (clearGlobalShotWardrobe) "" else recipe.shot.wardrobe,
            characterSlots = updatedSlots
        )
        val extraEvidence = activeOverrides.values.map { resolved ->
            ImageGenerationEvidence(
                kind = ImageEvidenceKind.Character,
                source = EVIDENCE_SOURCE,
                value = resolved.signature ?: resolved.source.name,
                status = ImageEvidenceStatus.Applied,
                reason = resolved.source.name.lowercase()
            )
        }
        return recipe.copy(
            cast = updatedCast,
            shot = updatedShot,
            evidence = recipe.evidence.filterNot { it.source == EVIDENCE_SOURCE } + extraEvidence
        )
    }

    /**
     * Builds the prompt-revision instruction for swapping an illustration's outfit to a chosen
     * wardrobe item while strictly preserving style preset, lighting, pose, composition, and face.
     * Intentionally omits style-change keywords so `preserveStyleAndRefs` always stays locked.
     */
    fun buildWardrobeSwapInstruction(
        item: CharacterWardrobeItem,
        characterName: String = item.characterName
    ): String {
        val target = characterName.trim().ifBlank { item.characterKey }
        val outfitText = when {
            item.isBase && item.outfit.isBlank() -> "该角色设定中的默认基础常服"
            item.outfit.isNotBlank() -> item.outfit.trim()
            item.summary.isNotBlank() -> item.summary.trim()
            else -> "该角色衣柜中的所选穿搭"
        }
        return buildString {
            append("仅更换角色「").append(target).append("」的服装与配饰，替换为：").append(outfitText).append("。")
            if (item.isBase) {
                append("恢复为角色默认常服。")
            }
            append("严格保持原图画风、笔触质感、固定画风前缀、构图机位、动作姿态、面部表情、背景光影与角色恒定容貌（发型、发色、瞳色、五官体型）完全不变。")
            append("禁止改动其他未指定的角色与场景元素。")
        }
    }

    /**
     * Rebuilds the in-place recipe for a wardrobe outfit swap:
     * ALWAYS locks style preset, `fixedPositive`, generation parameters, character/style references,
     * centers, and bound channel preset (`preserveStyleAndRefs = true`).
     * In intimate/NSFW images, strips accidental censorship negative tokens without switching models.
     */
    fun buildWardrobeSwapRecipe(
        art: IllustrationEntity,
        positive: String,
        negativeOverride: String? = null,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ): ImageRecipe {
        val decoded = ImageRecipeCodec.decode(art.recipeJson)
        val nsfw = isIntimateOrNsfw(
            explicitNsfw = decoded?.nsfw == true,
            sourceText = art.sourceText,
            prompt = listOf(art.prompt, positive).filter(String::isNotBlank).joinToString(", ")
        )
        val rawNegative = negativeOverride ?: decoded?.style?.negative.orEmpty()
        val effectiveNegative = if (nsfw) {
            NsfwPromptSanitizer.sanitizeNegativePrompt(rawNegative)
        } else {
            rawNegative
        }
        return ReaderInlineArtPrompts.inlineRecipeFor(
            art = art,
            positive = positive,
            negativeOverride = effectiveNegative,
            panelMode = panelMode,
            preserveStyleAndRefs = true
        ).copy(nsfw = nsfw, wardrobeSwap = true)
    }

    /**
     * Sorts wardrobe entries so characters appearing in [art] come first, without hiding other
     * book characters. Returns `(orderedEntries, matchedCharacterKeys)`.
     */
    fun orderWardrobeEntriesForArt(
        entries: List<CharacterWardrobeEntry>,
        art: IllustrationEntity?
    ): Pair<List<CharacterWardrobeEntry>, Set<String>> {
        val filtered = entries.filter { it.items.isNotEmpty() }
        if (art == null || filtered.isEmpty()) return filtered to emptySet()
        val recipeKeys = ImageRecipeCodec.decode(art.recipeJson)
            ?.cast?.mapTo(mutableSetOf()) { it.characterKey }.orEmpty()
        val entityKeys = parseCastKeysJson(art.castKeys)
        val matched = linkedSetOf<String>()
        for (entry in filtered) {
            val hitByKey = entry.characterKey in recipeKeys || entry.characterKey in entityKeys
            val hitByText = (entry.characterName.isNotBlank() &&
                (art.sourceText.contains(entry.characterName, ignoreCase = true) ||
                    art.prompt.contains(entry.characterName, ignoreCase = true))) ||
                (entry.characterKey.length >= 2 && art.prompt.contains(entry.characterKey, ignoreCase = true))
            if (hitByKey || hitByText) matched += entry.characterKey
        }
        if (matched.isEmpty()) return filtered to emptySet()
        val ordered = filtered.sortedWith(
            compareByDescending<CharacterWardrobeEntry> { it.characterKey in matched }
                .thenByDescending { it.isProtagonist }
                .thenBy { it.characterName }
        )
        return ordered to matched
    }

    private fun parseCastKeysJson(raw: String): Set<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "[]") return emptySet()
        return runCatching {
            val arr = lenientJson.parseToJsonElement(trimmed) as? JsonArray ?: return emptySet()
            arr.mapNotNullTo(mutableSetOf()) { it.jsonPrimitive.content.trim().takeIf(String::isNotEmpty) }
        }.getOrDefault(emptySet())
    }

    /** Loads book wardrobe state safely and applies it to a planned [ImageRecipe]. */
    suspend fun applyToPlannedRecipe(
        database: MoReadDatabase,
        settings: ReaderSettingsRepository,
        bookId: Long,
        chapterIndex: Int,
        sourceText: String,
        recipe: ImageRecipe,
        tags: Boolean
    ): ImageRecipe {
        val nsfw = isIntimateOrNsfw(
            explicitNsfw = recipe.nsfw,
            sourceText = sourceText,
            prompt = listOf(recipe.promptOverride, recipe.shot.action).filter(String::isNotBlank).joinToString(", ")
        )
        if (nsfw) {
            return applyWardrobeToRecipe(recipe, emptyMap(), isNsfw = true, tags = tags)
        }
        if (recipe.cast.isEmpty()) return recipe
        return try {
            val stageSettings = settings.stageSettings.first().normalized()
            val dao = database.novelStageDao()
            val assets = dao.getAssets(bookId)
            val marks = dao.getMarksBefore(bookId, chapterIndex + 1)
            val outfitImageIds = assets
                .filter { it.kind == NovelStageRepository.ASSET_SPRITE_OUTFIT }
                .mapTo(mutableSetOf()) { it.illustrationId }
            val imagePaths = if (outfitImageIds.isEmpty()) {
                emptyMap()
            } else {
                database.illustrationDao().getForBook(bookId)
                    .filter { it.id in outfitImageIds && it.imagePath.isNotBlank() }
                    .associate { it.id to it.imagePath }
            }
            val resolvedByKey = recipe.cast.associate { look ->
                look.characterKey to resolveOutfitForCharacter(
                    bookId, look.characterKey, look.name, chapterIndex,
                    stageSettings.novelPreferredOutfits, assets, marks, imagePaths, "", isNsfw = false
                )
            }
            applyWardrobeToRecipe(recipe, resolvedByKey, isNsfw = false, tags = tags)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            recipe
        }
    }

    /**
     * Resolves a single character's active wardrobe outfit prompt for `NovelAiIllustrationRuntime.snapshot`.
     * Returns empty string on NSFW scenes, `__BASE__`, or when no outfit override exists.
     */
    suspend fun resolveOutfitPromptForSnapshot(
        database: MoReadDatabase,
        settings: ReaderSettingsRepository,
        bookId: Long,
        chapterIndex: Int,
        characterKey: String,
        characterName: String,
        sourceText: String = "",
        chapterTitle: String = ""
    ): String {
        if (isIntimateOrNsfw(explicitNsfw = false, sourceText = sourceText, chapterTitle = chapterTitle)) {
            return ""
        }
        return try {
            val stageSettings = settings.stageSettings.first().normalized()
            val dao = database.novelStageDao()
            val assets = dao.getAssets(bookId)
            val marks = dao.getMarksBefore(bookId, chapterIndex + 1)
            val resolved = resolveOutfitForCharacter(
                bookId, characterKey, characterName, chapterIndex,
                stageSettings.novelPreferredOutfits, assets, marks, isNsfw = false
            )
            when (resolved.source) {
                WardrobeOutfitSource.PREFERRED, WardrobeOutfitSource.CHAPTER_TIMELINE -> resolved.outfitPrompt
                WardrobeOutfitSource.DEFAULT_BASE, WardrobeOutfitSource.NSFW_SUPPRESSED -> ""
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ""
        }
    }
}
