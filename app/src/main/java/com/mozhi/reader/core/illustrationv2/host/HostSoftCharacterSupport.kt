package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.vision.CharacterAppearanceSplitter
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.CharacterCardStore
import com.mozhi.reader.core.illustration.vision.StoryLookStore
import com.mozhi.reader.core.illustration.vision.applyStoryLookPatch
import com.mozhi.reader.core.illustration.vision.splitAliasTokens
import com.mozhi.reader.core.library.effectiveLookForChapter
import com.mozhi.reader.core.retrieval.ReadingScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Builds the host character candidates for a chapter:
 * - locked, confirmed characters keep today's hard-reference behaviour;
 * - when [includeSoftCharacters] is true, automatically extracted characters with a non-empty
 *   appearance are appended as soft references (not locked), with their latest [StoryLookPatch]
 *   delta applied on top of the base appearance.
 * - when [characterCards] holds split permanent/outfit fields, NSFW and explicit outfit clear
 *   skip the entire default outfit block while preserving permanent traits and primary reference.
 */
internal fun buildHostCharacters(
    bookId: Long,
    chapterIndex: Int,
    entities: List<NovelWorkbenchCharacterEntity>,
    looks: List<LookSpec>,
    scope: ReadingScope,
    includeSoftCharacters: Boolean,
    storyLooks: StoryLookStore,
    appearanceTagsByCharacter: Map<String, String> = emptyMap(),
    isNsfw: Boolean = false,
    characterCards: CharacterCardStore? = null
): List<HostCharacter> {
    fun patchFor(key: String) = storyLooks.patch(bookId, key)
    fun cardFor(key: String) = characterCards?.card(bookId, key)
    fun mergeRefs(existingRefs: List<String>, card: CharacterCardMeta?): List<String> {
        val fromCard = card?.sanitizedRefs.orEmpty()
        return if (fromCard.isNotEmpty()) fromCard else existingRefs
    }
    fun resolveEnglishTags(key: String, name: String, currentTags: String, natural: String): String {
        val candidate = currentTags.trim().takeIf { it.isNotBlank() && !it.containsHan() }
            ?: appearanceTagsByCharacter[key]?.trim()?.takeIf { it.isNotBlank() && !it.containsHan() }
            ?: appearanceTagsByCharacter[name.trim()]?.trim()?.takeIf { it.isNotBlank() && !it.containsHan() }
            ?: natural.trim().takeUnless { it.containsHan() }
            ?: ""
        return candidate
    }
    val locked = entities.filter {
        val card = cardFor(it.characterKey)
        val hasText = it.appearance.isNotBlank() || card?.permanentAppearance?.isNotBlank() == true
        it.confirmed && it.appearanceLocked && hasText && scope.allowsPosition(it.sinceChapter, 0)
    }.map { character ->
        val card = cardFor(character.characterKey)
        val patch = patchFor(character.characterKey)
        val aliases = splitAliasTokens(character.aliases)
        val appearances = looks.filter {
            it.characterKey == character.characterKey &&
                (it.natural.ifBlank { it.tags }.isNotBlank() || card?.permanentAppearance?.isNotBlank() == true) &&
                scope.allowsPosition(it.sinceChapter, 0)
        }.effectiveLookForChapter(chapterIndex)?.let { look ->
            val resolved = CharacterAppearanceSplitter.resolvePromptAppearance(
                look.natural.ifBlank { look.tags },
                card,
                isNsfw
            )
            val finalLook = if (resolved.splitActive) {
                val baseNatural = resolved.text
                val patchedNatural = if (patch == null) baseNatural else applyStoryLookPatch(
                    baseNatural, patch, fixedOutfit = resolved.outfitCleared, isNsfw = isNsfw
                )
                val englishBase = resolveEnglishTags(character.characterKey, character.name, look.tags, resolved.text)
                val patchedTags = when {
                    englishBase.isBlank() -> ""
                    isNsfw || resolved.outfitCleared ->
                        NsfwPromptSanitizer.stripWardrobeTokens(
                            if (patch == null) englishBase else applyStoryLookPatch(englishBase, patch, true, isNsfw),
                            tags = true
                        )
                    patch == null -> englishBase
                    else -> applyStoryLookPatch(englishBase, patch, false, false)
                }
                look.copy(
                    natural = patchedNatural,
                    tags = patchedTags,
                    referenceIds = mergeRefs(look.referenceIds, card)
                )
            } else {
                val englishBase = resolveEnglishTags(character.characterKey, character.name, look.tags, look.natural)
                val patched = if (patch == null) {
                    if (englishBase == look.tags) look else look.copy(tags = englishBase)
                } else {
                    look.copy(
                        natural = applyStoryLookPatch(look.natural.ifBlank { look.tags }, patch, false, isNsfw),
                        tags = if (englishBase.isBlank()) look.tags else applyStoryLookPatch(englishBase, patch, false, isNsfw)
                    )
                }
                val cleaned = if (isNsfw) {
                    patched.copy(
                        natural = NsfwPromptSanitizer.stripWardrobeTokens(patched.natural, tags = !patched.natural.containsHan()),
                        tags = NsfwPromptSanitizer.stripWardrobeTokens(patched.tags, tags = true)
                    )
                } else patched
                cleaned.copy(referenceIds = mergeRefs(cleaned.referenceIds, card))
            }
            if (finalLook.natural.isBlank() && finalLook.tags.isBlank()) emptyList() else listOf(finalLook)
        }.orEmpty()
        HostCharacter(character.characterKey, character.name, appearances, true, aliases)
    }.filter { it.appearances.isNotEmpty() }
    if (!includeSoftCharacters) return locked
    val lockedKeys = locked.mapTo(mutableSetOf()) { it.key }
    val soft = entities.asSequence()
        .filter {
            val card = cardFor(it.characterKey)
            val hasText = it.appearance.isNotBlank() || card?.permanentAppearance?.isNotBlank() == true
            it.confirmed && !it.appearanceLocked && hasText &&
                it.characterKey !in lockedKeys && scope.allowsPosition(it.sinceChapter, 0)
        }
        .mapNotNull { character ->
            val card = cardFor(character.characterKey)
            val patch = patchFor(character.characterKey)
            val resolved = CharacterAppearanceSplitter.resolvePromptAppearance(character.appearance, card, isNsfw)
            val appearance: String
            val englishTags: String
            if (resolved.splitActive) {
                appearance = if (patch == null) resolved.text else applyStoryLookPatch(
                    resolved.text, patch, fixedOutfit = resolved.outfitCleared, isNsfw = isNsfw
                )
                val englishBase = resolveEnglishTags(character.characterKey, character.name, "", resolved.text)
                val rawTags = when {
                    englishBase.isNotBlank() -> applyStoryLookPatch(englishBase, patch, resolved.outfitCleared, isNsfw)
                    patch != null -> applyStoryLookPatch("", patch, resolved.outfitCleared, isNsfw)
                        .takeUnless { it.containsHan() }.orEmpty()
                    else -> ""
                }
                englishTags = if (isNsfw || resolved.outfitCleared) {
                    NsfwPromptSanitizer.stripWardrobeTokens(rawTags, tags = true)
                } else rawTags
            } else {
                val rawAppearance = applyStoryLookPatch(character.appearance, patch, false, isNsfw)
                appearance = if (isNsfw) {
                    NsfwPromptSanitizer.stripWardrobeTokens(rawAppearance, tags = !rawAppearance.containsHan())
                } else rawAppearance
                val englishBase = resolveEnglishTags(character.characterKey, character.name, "", character.appearance)
                val rawEnglishTags = when {
                    englishBase.isNotBlank() -> applyStoryLookPatch(englishBase, patch, false, isNsfw)
                    patch != null -> applyStoryLookPatch("", patch, false, isNsfw)
                        .takeUnless { it.containsHan() }.orEmpty()
                    else -> ""
                }
                englishTags = if (isNsfw) NsfwPromptSanitizer.stripWardrobeTokens(rawEnglishTags, tags = true) else rawEnglishTags
            }
            if (appearance.isBlank() && englishTags.isBlank()) return@mapNotNull null
            val look = LookSpec(
                id = "soft-${character.characterKey}",
                characterKey = character.characterKey,
                name = character.name,
                sinceChapter = character.sinceChapter,
                natural = appearance,
                tags = englishTags,
                referenceIds = card?.sanitizedRefs.orEmpty(),
                source = "manual"
            )
            HostCharacter(character.characterKey, character.name, listOf(look), false, splitAliasTokens(character.aliases))
        }.toList()
    return locked + soft
}

private val AMBIENT_TRIGGER_TRUE = setOf("1", "true", "on", "yes", "开", "启用")

internal fun applyAmbientTriggerVariable(
    snapshot: DirectorPresetSnapshot,
    variables: Map<String, String>
): DirectorPresetSnapshot {
    val raw = variables.entries.firstOrNull {
        it.key.equals("ambient_triggers", ignoreCase = true) ||
            it.key.equals("ambientTriggers", ignoreCase = true)
    }?.value?.trim()?.lowercase()
    return if (raw in AMBIENT_TRIGGER_TRUE) snapshot.copy(ambientTriggersEnabled = true) else snapshot
}

/** Triggers due incremental story-look tracking asynchronously without blocking reading or planning. */
fun triggerStoryLookAutoUpdateAsync(
    runtime: NovelAiIllustrationRuntime,
    scope: CoroutineScope,
    bookId: Long,
    chapterIndex: Int
) {
    if (bookId <= 0L || chapterIndex < 0) return
    val updater = runCatching { runtime.storyLookUpdater }.getOrNull() ?: return
    val due = runCatching {
        updater.isAutoEnabled(bookId) && updater.isAutoUpdateDue(bookId, chapterIndex)
    }.getOrDefault(false)
    if (!due) return
    scope.launch(Dispatchers.IO) {
        runCatching { runtime.updateStoryLooks(bookId, chapterIndex, force = false) }
    }
}