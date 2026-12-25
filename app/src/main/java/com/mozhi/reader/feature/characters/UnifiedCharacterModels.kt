package com.mozhi.reader.feature.characters

import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.illustration.vision.CharacterAppearanceSplitter
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.splitAliasTokens
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRoleKind
import com.mozhi.reader.core.speech.SystemTtsVoiceInfo
import java.io.File

/**
 * Unified presentation model merging illustration character DNA, split permanent/outfit card
 * metadata, chapter look timeline, gallery reference images, and audiobook voice binding.
 */
data class UnifiedCharacterCard(
    val characterKey: String,
    val name: String,
    val aliases: String,
    val gender: String,
    val permanentAppearance: String,
    val defaultOutfit: String,
    val outfitCleared: Boolean,
    val legacyAppearance: String,
    val appearanceLocked: Boolean,
    val confirmed: Boolean,
    val sinceChapter: Int,
    val referenceIds: List<String>,
    val primaryImagePath: String?,
    val looksCount: Int,
    val voiceEngine: String,
    val voiceId: String,
    val voiceLabel: String,
    val audiobookRoleId: Long?,
    val isNarrator: Boolean = false,
    val narrativeRole: CharacterRole? = null,
    val hasStoryLookDelta: Boolean = false,
    val localizedSummary: String = "",
    val wardrobeEntry: CharacterWardrobeEntry? = null,
    val visualAnchorPath: String? = null
) {
    /** Total outfits recorded in this character's book-wide wardrobe (drawn + text-only). */
    val wardrobeCount: Int
        get() = wardrobeEntry?.items?.size ?: 0

    /** True when an AI character has no bound voice yet and should show a "Bind voice" CTA. */
    val isVoiceUnbound: Boolean
        get() = voiceId.isBlank() && voiceEngine != AudiobookEngine.SYSTEM.name
}

/** Deduplicates permanent appearance and default outfit when identical or substring-overlapping. */
fun dedupeCharacterSummary(permanent: String, outfit: String): String {
    val a = permanent.trim()
    val b = outfit.trim()
    if (a.isEmpty()) return b
    if (b.isEmpty()) return a
    val normA = normalizeForSummaryDedupe(a)
    val normB = normalizeForSummaryDedupe(b)
    return when {
        normA.isEmpty() -> b
        normB.isEmpty() -> a
        normA == normB -> if (a.length >= b.length) a else b
        normA.contains(normB) -> a
        normB.contains(normA) -> b
        else -> "$a · $b"
    }
}

private fun normalizeForSummaryDedupe(raw: String): String =
    raw.lowercase().filter { it.isLetterOrDigit() }

/** Returns true when appearance text contains Latin letters but zero CJK characters. */
fun isEnglishOnlyAppearance(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return false
    var hasLatin = false
    for (ch in trimmed) {
        if (ch in '\u4E00'..'\u9FFF') return false
        if (ch in 'a'..'z' || ch in 'A'..'Z') hasLatin = true
    }
    return hasLatin
}

/** Prefers cached Chinese summary when legacy character appearance only stores English tags. */
fun resolveReadableCharacterSummary(
    permanent: String,
    outfit: String,
    localizedSummary: String,
    clearedBadge: String
): String {
    val outfitPart = if (outfit.isNotBlank()) outfit else clearedBadge
    val combined = dedupeCharacterSummary(permanent, outfitPart)
    if (combined.isBlank()) return ""
    if (localizedSummary.isNotBlank() && isEnglishOnlyAppearance(combined)) {
        return localizedSummary.trim()
    }
    return combined
}

/** Editable draft emitted from [UnifiedCharacterDetailSheet]. */
data class UnifiedCharacterDraft(
    val characterKey: String?,
    val name: String,
    val aliases: String,
    val gender: String,
    val permanentAppearance: String,
    val defaultOutfit: String,
    val outfitCleared: Boolean,
    val appearanceLocked: Boolean,
    val referenceIds: List<String>,
    val voiceEngine: String,
    val voiceId: String,
    val audiobookRoleId: Long? = null
)

/** Resolves a reference token (IllustrationEntity id or absolute file path) to a local image path. */
fun resolveReferenceImagePath(token: String, gallery: List<IllustrationEntity>): String? {
    val clean = token.trim()
    if (clean.isEmpty()) return null
    val byId = clean.toLongOrNull()?.let { id ->
        gallery.firstOrNull { it.id == id }?.imagePath?.takeIf(String::isNotBlank)
    }
    if (byId != null) return byId
    return clean.takeIf { it.contains('/') || it.contains('\\') || File(it).isAbsolute }
}

/** Resolves display name of a bound voice from cloud AI or local system catalogs. */
fun resolveVoiceDisplayName(
    engine: String,
    voiceId: String,
    aiVoices: List<TtsVoiceEntity>,
    systemVoices: List<SystemTtsVoiceInfo>,
    defaultLabel: String,
    unboundLabel: String
): String {
    if (voiceId.isBlank()) {
        return if (engine == AudiobookEngine.SYSTEM.name) defaultLabel else unboundLabel
    }
    return if (engine == AudiobookEngine.SYSTEM.name) {
        systemVoices.firstOrNull { it.id == voiceId }?.name
            ?: SystemTtsVoiceInfo.decode(voiceId)?.second
            ?: voiceId
    } else {
        aiVoices.firstOrNull { it.voiceId == voiceId }?.displayName ?: voiceId
    }
}

/** Matches an audiobook role to an illustration character by explicit key, name, or alias. */
fun matchAudiobookRole(
    characterKey: String,
    name: String,
    aliases: String,
    roles: List<AudiobookRoleEntity>
): AudiobookRoleEntity? {
    val byKey = roles.firstOrNull { it.characterKey == characterKey }
    if (byKey != null) return byKey
    val tokens = (listOf(name) + splitAliasTokens(aliases)).map(String::trim).filter(String::isNotEmpty).toSet()
    return roles.firstOrNull { role ->
        role.kind != AudiobookRoleKind.NARRATOR.name &&
            (listOf(role.name) + splitAliasTokens(role.aliases)).any { it.trim() in tokens }
    }
}

/** Builds unified cards from both illustration characters and voice-only audiobook roles. */
fun buildUnifiedCharacterCards(
    characters: List<NovelWorkbenchCharacterEntity>,
    cardMetas: Map<String, CharacterCardMeta>,
    looks: List<LookSpec>,
    gallery: List<IllustrationEntity>,
    audiobookRoles: List<AudiobookRoleEntity>,
    aiVoices: List<TtsVoiceEntity>,
    systemVoices: List<SystemTtsVoiceInfo>,
    narrativeRoles: Map<String, CharacterRole>,
    storyLooks: Map<String, StoryLookPatch>,
    defaultVoiceLabel: String,
    unboundVoiceLabel: String,
    defaultEngine: String = AudiobookEngine.AI.name
): List<UnifiedCharacterCard> {
    val matchedRoleIds = mutableSetOf<Long>()
    val result = mutableListOf<UnifiedCharacterCard>()

    characters.forEach { entity ->
        val meta = cardMetas[entity.characterKey]
        val role = matchAudiobookRole(entity.characterKey, entity.name, entity.aliases, audiobookRoles)
        if (role != null) matchedRoleIds += role.id
        val charLooks = looks.filter { it.characterKey == entity.characterKey }
        val splitActive = CharacterAppearanceSplitter.isSplitActive(meta)
        val permanent: String
        val outfit: String
        val cleared: Boolean
        if (splitActive && meta != null) {
            permanent = meta.permanentAppearance
            outfit = if (meta.outfitCleared) "" else meta.defaultOutfit
            cleared = meta.outfitCleared
        } else {
            val split = CharacterAppearanceSplitter.split(entity.appearance)
            permanent = split.permanentAppearance
            outfit = split.defaultOutfit
            cleared = false
        }
        val refs = meta?.sanitizedRefs?.takeIf { it.isNotEmpty() }
            ?: charLooks.flatMap { it.referenceIds }.distinct().take(CharacterCardMeta.MAX_REFERENCE_IMAGES)
        val primaryPath = refs.firstNotNullOfOrNull { resolveReferenceImagePath(it, gallery) }
        val engine = role?.engine ?: defaultEngine
        val voiceId = role?.voiceId.orEmpty()
        val voiceLabel = resolveVoiceDisplayName(engine, voiceId, aiVoices, systemVoices, defaultVoiceLabel, unboundVoiceLabel)
        val gender = meta?.gender?.takeUnless { it == CharacterCardMeta.GENDER_UNSPECIFIED }
            ?: role?.gender
            ?: CharacterCardMeta.GENDER_UNSPECIFIED
        result += UnifiedCharacterCard(
            characterKey = entity.characterKey,
            name = entity.name,
            aliases = entity.aliases.ifBlank { role?.aliases.orEmpty() },
            gender = gender,
            permanentAppearance = permanent,
            defaultOutfit = outfit,
            outfitCleared = cleared,
            legacyAppearance = entity.appearance,
            appearanceLocked = entity.appearanceLocked && entity.confirmed,
            confirmed = entity.confirmed,
            sinceChapter = entity.sinceChapter,
            referenceIds = refs,
            primaryImagePath = primaryPath,
            looksCount = charLooks.size,
            voiceEngine = engine,
            voiceId = voiceId,
            voiceLabel = voiceLabel,
            audiobookRoleId = role?.id,
            isNarrator = false,
            narrativeRole = narrativeRoles[entity.name.trim()],
            hasStoryLookDelta = storyLooks[entity.characterKey] != null
        )
    }

    // Include standalone audiobook roles (narrator + voice-only speakers) seamlessly.
    audiobookRoles.filter { it.id !in matchedRoleIds }.forEach { role ->
        val syntheticKey = role.characterKey ?: "role-${role.id}"
        val meta = cardMetas[syntheticKey]
        val refs = meta?.sanitizedRefs.orEmpty()
        val voiceLabel = resolveVoiceDisplayName(role.engine, role.voiceId, aiVoices, systemVoices, defaultVoiceLabel, unboundVoiceLabel)
        result += UnifiedCharacterCard(
            characterKey = syntheticKey,
            name = role.name,
            aliases = role.aliases,
            gender = meta?.gender?.takeUnless { it == CharacterCardMeta.GENDER_UNSPECIFIED } ?: role.gender,
            permanentAppearance = meta?.permanentAppearance.orEmpty(),
            defaultOutfit = if (meta?.outfitCleared == true) "" else meta?.defaultOutfit.orEmpty(),
            outfitCleared = meta?.outfitCleared == true,
            legacyAppearance = "",
            appearanceLocked = false,
            confirmed = true,
            sinceChapter = 0,
            referenceIds = refs,
            primaryImagePath = refs.firstNotNullOfOrNull { resolveReferenceImagePath(it, gallery) },
            looksCount = 0,
            voiceEngine = role.engine,
            voiceId = role.voiceId,
            voiceLabel = voiceLabel,
            audiobookRoleId = role.id,
            isNarrator = role.kind == AudiobookRoleKind.NARRATOR.name
        )
    }
    return result
}

internal fun UnifiedCharacterCard.toPackEntry() = com.mozhi.reader.core.illustration.vision.CharacterCardPackEntry(
    characterKey = characterKey, name = name, aliases = aliases, gender = gender,
    permanentAppearance = permanentAppearance, defaultOutfit = defaultOutfit,
    outfitCleared = outfitCleared, appearanceLocked = appearanceLocked,
    referenceIds = referenceIds, voiceEngine = voiceEngine, voiceId = voiceId
)

internal fun com.mozhi.reader.core.illustration.vision.CharacterCardPackEntry.toDraft(key: String, cleanName: String) =
    UnifiedCharacterDraft(
        key, cleanName, aliases, gender, permanentAppearance, defaultOutfit, outfitCleared,
        appearanceLocked, referenceIds, voiceEngine.ifBlank { AudiobookEngine.AI.name }, voiceId
    )
