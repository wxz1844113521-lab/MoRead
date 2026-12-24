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
        if (presets.isEmpty()) return preferredSchemeId
        val sfwOnlyIds = runCatching {
            runtime.apiSettings.generationDispatchSettings.first().routing.sfwOnlyPresetIds
        }.getOrDefault(emptySet())
        fun allowsNsfw(preset: ImageApiPreset) = !preset.profile.isSfwOnly && preset.id !in sfwOnlyIds
        val preferred = presets.firstOrNull { it.id == preferredSchemeId }
        if (preferred != null && allowsNsfw(preferred)) return preferred.id
        val fallback = presets.firstOrNull { allowsNsfw(it) && it.provider == ImageApiProvider.NOVELAI }
            ?: presets.firstOrNull(::allowsNsfw)
        return fallback?.id
            ?: throw IllegalStateException("当前生图方案仅限全年龄（sfwOnly），请新增或切换非全年龄方案（如 NovelAI）。")
    }

    fun appendNsfwGuidance(instruction: String, isNsfw: Boolean): String {
        val base = instruction.trim()
        if (!isNsfw) return base
        if (base.contains("NSFW 成人向")) return base
        return listOf(CHAPTER_NSFW_GUIDANCE, base).filter(String::isNotBlank).joinToString("\n")
    }

    fun applyNsfwSnapshot(input: GenerationSessionInput, isNsfw: Boolean): GenerationSessionInput {
        if (!isNsfw) return input
        val splitByKey = input.characterSnapshot.associateBy { it.key }
        val strippedCastRaw = input.characterSnapshot.mapNotNull { ch ->
            if (ch.outfitSplitActive) {
                // Split mode: skip default outfit completely and keep permanent traits intact (no regex over-stripping).
                val permanent = ch.permanentAppearance.trim()
                if (permanent.isBlank()) null else ch.copy(
                    appearance = permanent,
                    wardrobe = ""
                )
            } else {
                val cleanedAppearance = NsfwPromptSanitizer.stripWardrobeTokens(
                    ch.appearance,
                    tags = !ch.appearance.containsHan()
                ).trim()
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
                val permanent = snap.permanentAppearance.trim()
                val cleanedTags = NsfwPromptSanitizer.stripWardrobeTokens(look.tags, tags = true).trim()
                if (permanent.isBlank() && cleanedTags.isBlank()) null else look.copy(
                    natural = permanent,
                    tags = cleanedTags
                )
            } else {
                val cleanedNatural = NsfwPromptSanitizer.stripWardrobeTokens(
                    look.natural,
                    tags = !look.natural.containsHan()
                ).trim()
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
        return input.copy(
            characterSnapshot = strippedCast,
            recipe = input.recipe.copy(
                nsfw = true,
                cast = strippedLooks,
                references = filteredReferences,
                referenceVersions = filteredReferenceVersions
            ),
            director = input.director.copy(
                negativePrompt = NsfwPromptSanitizer.sanitizeNegativePrompt(input.director.negativePrompt)
            )
        )
    }
}
