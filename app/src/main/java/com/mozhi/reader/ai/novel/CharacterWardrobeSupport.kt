package com.mozhi.reader.ai.novel

import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import com.mozhi.reader.core.datastore.NovelOutfitPolicy
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelMarksCodec
import java.security.MessageDigest
import kotlin.math.abs

/** One outfit record inside a character's wardrobe (either already drawn or text-only). */
data class CharacterWardrobeItem(
    val signature: String,
    val characterKey: String,
    val characterName: String,
    val chapterIndex: Int,
    val outfit: String,
    val summary: String,
    val imagePath: String? = null,
    val illustrationId: Long? = null,
    val isDrawn: Boolean = false,
    val isPreferred: Boolean = false,
    val isBase: Boolean = false,
    val title: String = ""
) {
    fun toPendingOutfit(): NovelPendingOutfit = NovelPendingOutfit(
        characterKey = characterKey,
        characterName = characterName,
        chapterIndex = chapterIndex,
        outfit = outfit,
        summary = summary,
        signature = signature
    )
}

/** Aggregated wardrobe entry for a single canonical character across the whole book. */
data class CharacterWardrobeEntry(
    val characterKey: String,
    val characterName: String,
    val isProtagonist: Boolean = false,
    val baseSpritePath: String? = null,
    val preferredChoice: String? = null,
    val items: List<CharacterWardrobeItem> = emptyList()
) {
    val drawnCount: Int get() = items.count { it.isDrawn }
    val undrawnCount: Int get() = items.count { !it.isDrawn }
}

/** Resolved canonical identity passed into wardrobe helpers without coupling to repository internals. */
internal data class WardrobeCastKey(
    val key: String,
    val displayName: String,
    val baseOutfitPrompt: String
)

/** Three-tier automatic outfit generation policy check. */
internal fun shouldAutoDrawOutfit(
    policy: NovelOutfitPolicy,
    spriteEnabled: Boolean,
    isProtagonist: Boolean
): Boolean {
    if (!spriteEnabled) return false
    return when (policy) {
        NovelOutfitPolicy.MANUAL -> false
        NovelOutfitPolicy.PROTAGONIST_ONLY -> isProtagonist
        NovelOutfitPolicy.ALL_AUTO -> true
    }
}

/** Filters outfit reminders so the main VN panel only shows undrawn outfits from the active chapter. */
internal fun currentChapterUndrawnOutfits(
    outfits: List<NovelPendingOutfit>,
    currentChapterIndex: Int
): List<NovelPendingOutfit> = outfits.filter { it.chapterIndex == currentChapterIndex }

/**
 * Resolves protagonist keys: explicit character dossier role wins; otherwise falls back to
 * the most frequent speaker(s) across analyzed chapters (requiring at least 2 spoken lines).
 */
internal fun detectProtagonistKeys(
    explicitProtagonistKeys: Set<String>,
    marksEntities: List<ChapterStageMarkEntity>,
    resolveKey: (speaker: String, marks: NovelMarkResult) -> String
): Set<String> {
    if (explicitProtagonistKeys.isNotEmpty()) return explicitProtagonistKeys
    val counts = mutableMapOf<String, Int>()
    for (entity in marksEntities) {
        if (entity.status != NovelMarkDirector.STATUS_DONE) continue
        val marks = NovelMarksCodec.decode(entity.marksJson) ?: continue
        for (quotes in marks.lines.values) {
            for (quote in quotes) {
                val speaker = quote?.who?.takeIf(String::isNotBlank) ?: continue
                val key = resolveKey(speaker, marks)
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
    }
    val top = counts.values.maxOrNull() ?: return emptySet()
    if (top < 2) return emptySet()
    return counts.filterValues { it == top }.keys
}

/** Resolves the active outfit asset honoring an explicit wardrobe preference before chapter timeline. */
internal fun resolvePreferredOutfitAsset(
    assets: List<StageArtAssetEntity>,
    canonicalKey: String,
    chapterIndex: Int,
    preferredChoice: String?
): StageArtAssetEntity? {
    if (preferredChoice == StageSettings.BASE_OUTFIT_CHOICE) return null
    val prefix = "$canonicalKey@"
    val variants = assets.filter {
        it.kind == NovelStageRepository.ASSET_SPRITE_OUTFIT && it.name.startsWith(prefix)
    }
    if (!preferredChoice.isNullOrBlank()) {
        variants.firstOrNull { it.name.endsWith("#$preferredChoice") }?.let { return it }
    }
    return variants.mapNotNull { asset ->
        val since = asset.prompt.substringBefore('|').toIntOrNull() ?: return@mapNotNull null
        if (since <= chapterIndex) since to asset else null
    }.maxWithOrNull(compareBy<Pair<Int, StageArtAssetEntity>> { it.first }.thenBy { it.second.createdAt })?.second
}

internal fun hasOutfitVariantAsset(assets: List<StageArtAssetEntity>, signature: String): Boolean =
    assets.any { it.kind == NovelStageRepository.ASSET_SPRITE_OUTFIT && it.name.endsWith("#$signature") }

internal fun normalizeOutfitTokens(raw: String): Set<String> =
    raw.lowercase()
        .split(',', '，', ';')
        .map { it.trim().replace('_', ' ') }
        .filter { it.length >= 2 }
        .toSet()

internal fun sameOutfitDescription(basePromptOrOutfit: String, newOutfit: String): Boolean {
    val baseTokens = normalizeOutfitTokens(basePromptOrOutfit)
    val newTokens = normalizeOutfitTokens(newOutfit)
    if (baseTokens.isEmpty() || newTokens.isEmpty()) return false
    return newTokens.all { it in baseTokens }
}

internal fun outfitSignature(canonicalKey: String, outfit: String): String {
    val normalized = normalizeOutfitTokens(outfit).sorted().joinToString(",")
    return MessageDigest.getInstance("SHA-256")
        .digest("$canonicalKey|$normalized".toByteArray())
        .take(8)
        .joinToString("") { "%02x".format(it) }
}

/** Collects undrawn outfits (active chapter first) while skipping already drawn or ignored entries. */
internal fun collectPendingOutfitsSupport(
    bookId: Long,
    currentChapterIndex: Int,
    marksEntities: List<ChapterStageMarkEntity>,
    validAssets: List<StageArtAssetEntity>,
    ignoredOutfits: Set<String>,
    findBaseSprite: (WardrobeCastKey) -> StageArtAssetEntity?,
    resolveCast: (name: String, marks: NovelMarkResult) -> WardrobeCastKey
): List<NovelPendingOutfit> {
    val result = mutableListOf<NovelPendingOutfit>()
    val seen = mutableSetOf<String>()
    val ordered = marksEntities
        .filter { it.status == NovelMarkDirector.STATUS_DONE }
        .sortedWith(
            compareBy<ChapterStageMarkEntity> { if (it.chapterIndex == currentChapterIndex) 0 else 1 }
                .thenBy { abs(it.chapterIndex - currentChapterIndex) }
        )
    for (entity in ordered) {
        val marks = NovelMarksCodec.decode(entity.marksJson) ?: continue
        for (change in marks.outfits) {
            val cast = resolveCast(change.name, marks)
            val baseSprite = findBaseSprite(cast) ?: continue
            if (sameOutfitDescription(cast.baseOutfitPrompt, change.outfit) ||
                sameOutfitDescription(baseSprite.prompt, change.outfit)
            ) continue
            val signature = outfitSignature(cast.key, change.outfit)
            if (!seen.add(signature)) continue
            if ("$bookId:$signature" in ignoredOutfits) continue
            if (hasOutfitVariantAsset(validAssets, signature)) continue
            result += NovelPendingOutfit(
                characterKey = cast.key,
                characterName = cast.displayName,
                chapterIndex = entity.chapterIndex,
                outfit = change.outfit,
                summary = change.summary.ifBlank { change.outfit },
                signature = signature
            )
        }
    }
    return result
}

/** Aggregates every analyzed outfit record and drawn outfit sprite per character for the wardrobe drawer. */
internal fun buildCharacterWardrobe(
    bookId: Long,
    marksEntities: List<ChapterStageMarkEntity>,
    validAssets: List<StageArtAssetEntity>,
    validImages: Map<Long, IllustrationEntity>,
    preferredOutfits: Map<String, String>,
    protagonistKeys: Set<String>,
    findBaseSprite: (WardrobeCastKey) -> StageArtAssetEntity?,
    resolveCast: (name: String, marks: NovelMarkResult) -> WardrobeCastKey
): List<CharacterWardrobeEntry> {
    val entries = linkedMapOf<String, MutableMap<String, CharacterWardrobeItem>>()
    val meta = linkedMapOf<String, Pair<String, String?>>() // key -> (displayName, baseSpritePath)

    fun ensureChar(cast: WardrobeCastKey): MutableMap<String, CharacterWardrobeItem> {
        val baseAsset = findBaseSprite(cast)
        val basePath = baseAsset?.let { validImages[it.illustrationId]?.imagePath }
        val prevMeta = meta[cast.key]
        if (prevMeta == null || prevMeta.second == null) {
            meta[cast.key] = cast.displayName to (basePath ?: prevMeta?.second)
        }
        val map = entries.getOrPut(cast.key) { linkedMapOf() }
        if (basePath != null && StageSettings.BASE_OUTFIT_CHOICE !in map) {
            val pref = preferredOutfits["$bookId:${cast.key}"]
            map[StageSettings.BASE_OUTFIT_CHOICE] = CharacterWardrobeItem(
                signature = StageSettings.BASE_OUTFIT_CHOICE,
                characterKey = cast.key,
                characterName = cast.displayName,
                chapterIndex = 0,
                outfit = cast.baseOutfitPrompt,
                summary = "",
                imagePath = basePath,
                illustrationId = baseAsset.illustrationId,
                isDrawn = true,
                isPreferred = pref == StageSettings.BASE_OUTFIT_CHOICE,
                isBase = true
            )
        }
        return map
    }

    // 1. Seed all drawn outfit assets so previously generated outfits always appear even if marks changed.
    for (asset in validAssets) {
        if (asset.kind != NovelStageRepository.ASSET_SPRITE_OUTFIT) continue
        val charKey = asset.name.substringBefore('@')
        val signature = asset.name.substringAfter('#', "")
        if (charKey.isBlank() || signature.isBlank()) continue
        val parts = asset.prompt.split('|', limit = 3)
        val chapterIndex = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val outfitText = parts.getOrNull(2).orEmpty()
        val imagePath = validImages[asset.illustrationId]?.imagePath
        val pref = preferredOutfits["$bookId:$charKey"]
        val display = meta[charKey]?.first ?: charKey
        val map = entries.getOrPut(charKey) { linkedMapOf() }
        meta.putIfAbsent(charKey, display to null)
        map[signature] = CharacterWardrobeItem(
            signature = signature,
            characterKey = charKey,
            characterName = display,
            chapterIndex = chapterIndex,
            outfit = outfitText,
            summary = outfitText,
            imagePath = imagePath,
            illustrationId = asset.illustrationId,
            isDrawn = true,
            isPreferred = pref == signature
        )
    }

    // 2. Merge analyzed text outfit changes across chapters in reading order.
    for (entity in marksEntities.sortedBy { it.chapterIndex }) {
        if (entity.status != NovelMarkDirector.STATUS_DONE) continue
        val marks = NovelMarksCodec.decode(entity.marksJson) ?: continue
        for (change in marks.outfits) {
            val cast = resolveCast(change.name, marks)
            val baseSprite = findBaseSprite(cast)
            if (sameOutfitDescription(cast.baseOutfitPrompt, change.outfit) ||
                (baseSprite != null && sameOutfitDescription(baseSprite.prompt, change.outfit))
            ) continue
            val map = ensureChar(cast)
            val signature = outfitSignature(cast.key, change.outfit)
            val existing = map[signature]
            val pref = preferredOutfits["$bookId:${cast.key}"]
            val summary = change.summary.ifBlank { change.outfit }
            if (existing != null) {
                map[signature] = existing.copy(
                    characterName = cast.displayName,
                    summary = summary.ifBlank { existing.summary },
                    isPreferred = pref == signature
                )
            } else {
                map[signature] = CharacterWardrobeItem(
                    signature = signature,
                    characterKey = cast.key,
                    characterName = cast.displayName,
                    chapterIndex = entity.chapterIndex,
                    outfit = change.outfit,
                    summary = summary,
                    imagePath = null,
                    illustrationId = null,
                    isDrawn = false,
                    isPreferred = false
                )
            }
        }
    }

    return entries.mapNotNull { (key, itemMap) ->
        if (itemMap.isEmpty()) return@mapNotNull null
        val (display, basePath) = meta[key] ?: (key to null)
        val sortedItems = itemMap.values.sortedWith(
            compareBy<CharacterWardrobeItem> { if (it.isBase) 0 else 1 }
                .thenByDescending { it.isDrawn }
                .thenBy { it.chapterIndex }
        )
        CharacterWardrobeEntry(
            characterKey = key,
            characterName = display,
            isProtagonist = key in protagonistKeys,
            baseSpritePath = basePath,
            preferredChoice = preferredOutfits["$bookId:$key"],
            items = sortedItems
        )
    }.sortedWith(compareByDescending<CharacterWardrobeEntry> { it.isProtagonist }.thenBy { it.characterName })
}
