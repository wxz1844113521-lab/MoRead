package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.media.ChapterNsfwDetector
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.core.media.ChapterNsfwMode
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.isSfwOnly
import kotlinx.coroutines.flow.first

/**
 * Shared chapter-level NSFW resolution, non-sfwOnly image-scheme routing, and prompt/wardrobe
 * sanitization used across ST multi-image, built-in multi-shot, streaming automation, and fallback
 * chapter illustration pipelines.
 */
internal object ChapterNsfwRoutingSupport {
    private const val CHAPTER_NSFW_GUIDANCE =
        "NSFW 成人向无审查章节：忠实还原原文中的亲密动作、着装/褪衣与神态细节，不要回避或软化描述；不要为已脱衣/裸露角色强行补回日常服装。"

    private val SFW_LEAK_LINE_REGEX = Regex(
        """\b(?:nsfw|r-?18|explicit|nude|naked|nudity|topless|bottomless|nipples?|undressed|lingerie|intercourse|orgasm|erotic|lewd|moaning)\b|赤身裸体|一丝不挂|衣衫尽褪|衣衫半解|褪去衣衫|半裸|赤裸|交合|欢爱|云雨|春宵|高潮|泄身|娇喘|呻吟|香肩半露|酥胸半露|薄纱睡衣|蕾丝内衣|肚兜|私处|乳尖|乳头""",
        RegexOption.IGNORE_CASE
    )

    suspend fun resolveChapterNsfw(
        runtime: NovelAiIllustrationRuntime,
        body: String,
        chapterTitle: String = ""
    ): Boolean {
        val mode = runCatching { runtime.promptResolver.currentSettings().chapterNsfwMode }
            .getOrDefault(ChapterNsfwMode.OFF)
        return ChapterNsfwDetector.resolveChapterNsfw(mode, body, chapterTitle)
    }

    suspend fun resolveChapterNsfwForBook(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        chapterIndex: Int
    ): Boolean {
        if (chapterIndex < 0) return false
        val mode = runCatching { runtime.promptResolver.currentSettings().chapterNsfwMode }
            .getOrDefault(ChapterNsfwMode.OFF)
        return when (mode) {
            ChapterNsfwMode.OFF -> false
            ChapterNsfwMode.ALWAYS_ON -> true
            ChapterNsfwMode.AUTO_DETECT -> {
                val chapter = runCatching { runtime.library.getChapter(bookId, chapterIndex) }.getOrNull() ?: return false
                val body = runCatching { runtime.library.readChapterTextStrict(bookId, chapter) }.getOrNull().orEmpty()
                ChapterNsfwDetector.detect(body, chapter.title).isNsfw
            }
        }
    }

    /** Ensures intimate/NSFW requests never silently fall back to a censored prompt model. */
    fun enforceUncensoredModel(isNsfw: Boolean, requestedUseUncensored: Boolean): Boolean =
        isNsfw || requestedUseUncensored

    /**
     * Keeps [preferredSchemeId] for SFW chapters; for NSFW chapters, automatically switches away from
     * any `sfwOnly` preset (both profile flag and dispatch blacklist) toward a NovelAI or other
     * NSFW-capable preset, failing explicitly if only `sfwOnly` presets exist.
     */
    suspend fun resolveChapterSchemeId(
        runtime: NovelAiIllustrationRuntime,
        preferredSchemeId: String,
        isNsfw: Boolean
    ): String {
        if (!isNsfw) return preferredSchemeId
        val presets = runCatching { runtime.apiSettings.presets.first() }.getOrNull().orEmpty()
        if (presets.isEmpty()) {
            val currentSettings = runCatching { runtime.apiSettings.current() }.getOrNull()
            if (currentSettings?.isSfwOnly == true) {
                throw IllegalStateException("当前生图方案仅限全年龄（sfwOnly），请新增或切换非全年龄方案（如 NovelAI）。")
            }
            return preferredSchemeId
        }
        val sfwOnlyIds = runCatching {
            runtime.apiSettings.generationDispatchSettings.first().routing.sfwOnlyPresetIds
        }.getOrDefault(emptySet())
        fun allowsNsfw(preset: ImageApiPreset) = !preset.profile.isSfwOnly && preset.id !in sfwOnlyIds
        val preferred = presets.firstOrNull { it.id == preferredSchemeId }
        if (preferred != null && allowsNsfw(preferred)) return preferred.id
        val fallback = presets.firstOrNull { allowsNsfw(it) && it.provider == ImageApiProvider.NOVELAI }
            ?: presets.firstOrNull { allowsNsfw(it) && it.provider != ImageApiProvider.PIXIV }
            ?: presets.firstOrNull(::allowsNsfw)
        return fallback?.id
            ?: throw IllegalStateException("当前生图方案仅限全年龄（sfwOnly），请新增或切换非全年龄方案（如 NovelAI）。")
    }

    fun appendNsfwGuidance(instruction: String, isNsfw: Boolean): String {
        val base = instruction.trim()
        if (!isNsfw) return stripNsfwGuidance(base)
        if (base.contains("NSFW 成人向")) return base
        return listOf(CHAPTER_NSFW_GUIDANCE, base).filter(String::isNotBlank).joinToString("\n")
    }

    /** Removes residual chapter-level NSFW instructions when returning to an ordinary SFW chapter. */
    fun stripNsfwGuidance(instruction: String): String {
        if (instruction.isBlank()) return ""
        return instruction.lineSequence()
            .filterNot { it.contains("NSFW 成人向无审查章节") || it.contains("不要为已脱衣/裸露角色强行补回日常服装") }
            .joinToString("\n")
            .trim()
    }

    /** Drops intimate/explicit state lines from a previous chapter's `<ledger>` when entering an SFW chapter. */
    fun sanitizeLedgerForSfw(ledger: String): String {
        val raw = ledger.trim()
        if (raw.isEmpty()) return ""
        return raw.lineSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && !SFW_LEAK_LINE_REGEX.containsMatchIn(it) }
            .joinToString("\n")
            .trim()
    }

    /** Drops explicit previous-chapter tail context when flipping back from an NSFW chapter to an SFW chapter. */
    fun sanitizePreviousTailForSfw(tail: String, prevChapterWasNsfw: Boolean): String {
        val trimmed = tail.trim()
        if (trimmed.isEmpty()) return ""
        if (!prevChapterWasNsfw && !ChapterNsfwDetector.detect(trimmed).isNsfw) return trimmed
        return trimmed.lineSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && !SFW_LEAK_LINE_REGEX.containsMatchIn(it) }
            .joinToString("\n")
            .trim()
    }

    fun applyNsfwSnapshot(input: GenerationSessionInput, isNsfw: Boolean): GenerationSessionInput {
        if (!isNsfw) {
            val cleanedInstruction = stripNsfwGuidance(input.recipe.taskInstruction)
            if (!input.recipe.nsfw && cleanedInstruction == input.recipe.taskInstruction) return input
            return input.copy(
                recipe = input.recipe.copy(
                    nsfw = false,
                    taskInstruction = cleanedInstruction
                )
            )
        }
        val splitByKey = input.characterSnapshot.associateBy { it.key }
        val strippedCastRaw = input.characterSnapshot.mapNotNull { ch ->
            if (ch.outfitSplitActive) {
                // Split mode: skip default outfit completely and keep permanent traits intact;
                // fall back to wardrobe-stripped appearance if permanentAppearance wasn't backfilled yet.
                val permanent = ch.permanentAppearance.trim()
                val kept = permanent.ifBlank {
                    NsfwPromptSanitizer.stripWardrobeTokens(ch.appearance, tags = !ch.appearance.containsHan()).trim()
                }
                if (kept.isBlank()) null else ch.copy(
                    appearance = kept,
                    wardrobe = ""
                )
            } else {
                val cleanedAppearance = NsfwPromptSanitizer.stripWardrobeTokens(
                    ch.appearance,
                    tags = !ch.appearance.containsHan()
                ).trim().ifBlank { ch.permanentAppearance.trim() }
                if (cleanedAppearance.isBlank()) null else ch.copy(
                    appearance = cleanedAppearance,
                    wardrobe = ""
                )
            }
        }
        val snapshotKeys = strippedCastRaw.mapTo(mutableSetOf()) { it.key }
        val strippedLooks = input.recipe.cast.mapNotNull { look ->
            if (input.characterSnapshot.isNotEmpty() && look.characterKey !in snapshotKeys) return@mapNotNull null
            val snap = splitByKey[look.characterKey]
            if (snap?.outfitSplitActive == true) {
                val permanent = snap.permanentAppearance.trim().ifBlank {
                    NsfwPromptSanitizer.stripWardrobeTokens(look.natural, tags = !look.natural.containsHan()).trim()
                }
                val cleanedTags = NsfwPromptSanitizer.stripWardrobeTokens(look.tags, tags = true).trim()
                if (permanent.isBlank() && cleanedTags.isBlank()) null else look.copy(
                    natural = permanent,
                    tags = cleanedTags
                )
            } else {
                val fallbackPermanent = snap?.permanentAppearance?.trim().orEmpty()
                val cleanedNatural = NsfwPromptSanitizer.stripWardrobeTokens(
                    look.natural,
                    tags = !look.natural.containsHan()
                ).trim().ifBlank { fallbackPermanent }
                val cleanedTags = NsfwPromptSanitizer.stripWardrobeTokens(
                    look.tags,
                    tags = true
                ).trim()
                if (cleanedNatural.isBlank() && cleanedTags.isBlank()) null else look.copy(
                    natural = cleanedNatural,
                    tags = cleanedTags
                )
            }
        }
        val keptLookKeys = strippedLooks.mapTo(mutableSetOf()) { it.characterKey }
        val strippedCast = if (input.recipe.cast.isNotEmpty()) {
            strippedCastRaw.filter { it.key in keptLookKeys }
        } else strippedCastRaw
        val allowedCharacterKeys = if (input.recipe.cast.isNotEmpty()) keptLookKeys else snapshotKeys
        val filteredReferences = input.recipe.references.filter { ref ->
            ref.kind != ReferenceKind.CHARACTER || (ref.characterKey != null && ref.characterKey in allowedCharacterKeys)
        }
        val keptReferenceIds = filteredReferences.mapTo(mutableSetOf()) { it.assetId }
        val filteredReferenceVersions = input.recipe.referenceVersions.filterKeys { it in keptReferenceIds }
        val cleanedShot = input.recipe.shot.copy(
            wardrobe = "",
            characterSlots = input.recipe.shot.characterSlots.map { it.copy(wardrobe = "") }
        )
        return input.copy(
            characterSnapshot = strippedCast,
            recipe = input.recipe.copy(
                nsfw = true,
                taskInstruction = appendNsfwGuidance(input.recipe.taskInstruction, true),
                cast = strippedLooks,
                shot = cleanedShot,
                style = input.recipe.style.copy(
                    negative = NsfwPromptSanitizer.sanitizeNegativePrompt(input.recipe.style.negative)
                ),
                references = filteredReferences,
                referenceVersions = filteredReferenceVersions
            ),
            director = input.director.copy(
                negativePrompt = NsfwPromptSanitizer.sanitizeNegativePrompt(input.director.negativePrompt)
            )
        )
    }
}
