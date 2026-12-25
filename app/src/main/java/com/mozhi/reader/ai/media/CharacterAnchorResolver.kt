package com.mozhi.reader.ai.media

import android.content.Context
import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Per-character face-lock visual anchor persisted outside Room (zero schema change).
 * Points to a user-picked local image (from a character card portrait or any gallery favorite)
 * that is prioritized during image generation to stabilize face, hair color, and eye color.
 */
@Serializable
data class CharacterVisualAnchor(
    val characterKey: String,
    val imagePath: String,
    val characterName: String = "",
    val sourceLabel: String = "gallery",
    val strength: Float = CharacterAnchorStore.DEFAULT_STRENGTH,
    val fidelity: Float = CharacterAnchorStore.DEFAULT_FIDELITY,
    val updatedAt: Long = 0L
) {
    fun sanitized(nowFallback: Long = 0L): CharacterVisualAnchor = copy(
        characterKey = characterKey.trim(),
        imagePath = imagePath.trim(),
        characterName = characterName.trim(),
        sourceLabel = sourceLabel.trim().ifBlank { "gallery" },
        strength = strength.coerceIn(0f, 1f),
        fidelity = fidelity.coerceIn(0f, 1f),
        updatedAt = if (updatedAt > 0L) updatedAt else nowFallback
    )
}

/**
 * Crash-safe app-private JSON store for character visual anchors.
 * Writes atomically via [AtomicFileStore] with primary/backup `.bak` recovery and file locking.
 */
class CharacterAnchorStore(private val file: File?) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }
    private val memoryLock = Any()
    private var memoryState = AnchorFile()

    @Serializable
    private data class AnchorFile(
        val schemaVersion: Int = SCHEMA_VERSION,
        val books: Map<String, Map<String, CharacterVisualAnchor>> = emptyMap()
    )

    /** Returns true when the latest read recovered from `.bak` because the primary file was unusable. */
    @Volatile
    var lastReadRecoveredFromBackup: Boolean = false
        private set

    fun anchorsForBook(bookId: Long): Map<String, CharacterVisualAnchor> {
        if (bookId <= 0L) return emptyMap()
        return read().books[bookId.toString()].orEmpty()
    }

    /** Returns all anchors for [bookId] whose image file still exists on disk and fits size limits. */
    fun validAnchorsForBook(bookId: Long): Map<String, CharacterVisualAnchor> =
        anchorsForBook(bookId).filterValues { CharacterAnchorResolver.isUsableImageFile(it.imagePath) }

    fun anchor(bookId: Long, characterKey: String): CharacterVisualAnchor? {
        val key = characterKey.trim()
        if (bookId <= 0L || key.isEmpty()) return null
        return read().books[bookId.toString()]?.get(key)
    }

    /** Returns the usable local file path for [characterKey], or null when absent or cleaned up. */
    fun activeAnchorPath(bookId: Long, characterKey: String): String? =
        anchor(bookId, characterKey)?.imagePath?.takeIf(CharacterAnchorResolver::isUsableImageFile)

    /** Pins or replaces the visual anchor image for `(bookId, characterKey)`. */
    fun setAnchor(
        bookId: Long,
        characterKey: String,
        imagePath: String,
        characterName: String = "",
        sourceLabel: String = "gallery",
        strength: Float = DEFAULT_STRENGTH,
        fidelity: Float = DEFAULT_FIDELITY
    ): CharacterVisualAnchor {
        val cleanKey = characterKey.trim()
        val cleanPath = imagePath.trim()
        require(bookId > 0L) { "bookId must be positive" }
        require(cleanKey.isNotEmpty()) { "characterKey must not be blank" }
        require(cleanPath.isNotEmpty()) { "imagePath must not be blank" }
        return withLock {
            val current = readUnlocked()
            val bookKey = bookId.toString()
            val bookMap = current.books[bookKey].orEmpty().toMutableMap()
            val previousStamp = bookMap[cleanKey]?.updatedAt ?: 0L
            val stamp = maxOf(System.currentTimeMillis(), previousStamp + 1L)
            val entry = CharacterVisualAnchor(
                characterKey = cleanKey,
                imagePath = cleanPath,
                characterName = characterName.trim().ifBlank { bookMap[cleanKey]?.characterName.orEmpty() },
                sourceLabel = sourceLabel.trim().ifBlank { "gallery" },
                strength = strength.coerceIn(0f, 1f),
                fidelity = fidelity.coerceIn(0f, 1f),
                updatedAt = stamp
            )
            bookMap[cleanKey] = entry
            val nextBooks = current.books.toMutableMap().apply { put(bookKey, bookMap) }
            writeUnlocked(current.copy(books = nextBooks))
            entry
        }
    }

    /** Clears the visual anchor for `(bookId, characterKey)`. Returns true if an entry was removed. */
    fun clearAnchor(bookId: Long, characterKey: String): Boolean {
        val cleanKey = characterKey.trim()
        if (bookId <= 0L || cleanKey.isEmpty()) return false
        return withLock {
            val current = readUnlocked()
            val bookKey = bookId.toString()
            val bookMap = current.books[bookKey] ?: return@withLock false
            if (cleanKey !in bookMap) return@withLock false
            val updated = bookMap.toMutableMap().apply { remove(cleanKey) }
            val nextBooks = current.books.toMutableMap()
            if (updated.isEmpty()) nextBooks.remove(bookKey) else nextBooks[bookKey] = updated
            writeUnlocked(current.copy(books = nextBooks))
            true
        }
    }

    /** Returns every characterKey in [bookId] whose anchor points to [imagePath]. */
    fun charactersUsingImage(bookId: Long, imagePath: String): Set<String> {
        val normalized = normalizePath(imagePath)
        if (bookId <= 0L || normalized.isEmpty()) return emptySet()
        return anchorsForBook(bookId)
            .filterValues { normalizePath(it.imagePath) == normalized }
            .keys
    }

    private fun <T> withLock(block: () -> T): T {
        val target = file ?: return synchronized(memoryLock) { block() }
        return AtomicFileStore.withFileLock(target) { block() }
    }

    private fun read(): AnchorFile {
        val target = file ?: return synchronized(memoryLock) { memoryState }
        return AtomicFileStore.withFileLock(target) { readUnlocked() }
    }

    private fun readUnlocked(): AnchorFile {
        val target = file ?: return memoryState
        val recovered = runCatching {
            AtomicFileStore.readWithRecovery(target) { actual ->
                json.decodeFromString(AnchorFile.serializer(), actual.readText(Charsets.UTF_8))
            }
        }.getOrNull()
        lastReadRecoveredFromBackup = recovered?.fromBackup == true
        val loaded = recovered?.value ?: AnchorFile()
        val sanitizedBooks = loaded.books.mapNotNull { (bookKey, entries) ->
            if (bookKey.toLongOrNull()?.let { it > 0L } != true) return@mapNotNull null
            val validEntries = entries.mapNotNull { (rawKey, rawAnchor) ->
                val clean = rawAnchor.copy(characterKey = rawKey).sanitized()
                if (clean.characterKey.isEmpty() || clean.imagePath.isEmpty()) null else clean.characterKey to clean
            }.toMap()
            if (validEntries.isEmpty()) null else bookKey to validEntries
        }.toMap()
        return AnchorFile(schemaVersion = SCHEMA_VERSION, books = sanitizedBooks)
    }

    private fun writeUnlocked(value: AnchorFile) {
        val target = file
        if (target == null) {
            memoryState = value.copy(schemaVersion = SCHEMA_VERSION)
            return
        }
        val payload = json.encodeToString(
            AnchorFile.serializer(),
            value.copy(schemaVersion = SCHEMA_VERSION)
        )
        AtomicFileStore.writeText(target, payload)
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val DEFAULT_STRENGTH = 0.72f
        const val DEFAULT_FIDELITY = 0.95f
        private const val DEFAULT_RELATIVE_PATH = "nai-vision/character-anchors-v1.json"

        fun forContext(context: Context): CharacterAnchorStore {
            val dir = runCatching { context.filesDir }.getOrNull()
            return if (dir != null && runCatching { dir.path }.getOrNull() != null) {
                CharacterAnchorStore(File(dir, DEFAULT_RELATIVE_PATH))
            } else {
                inMemory()
            }
        }

        fun forFile(file: File): CharacterAnchorStore = CharacterAnchorStore(file)

        fun inMemory(): CharacterAnchorStore = CharacterAnchorStore(null)

        fun normalizePath(path: String): String {
            val trimmed = path.trim()
            if (trimmed.isEmpty()) return ""
            return runCatching { File(trimmed).canonicalPath }.getOrElse { trimmed.replace('\\', '/') }
        }
    }
}

/** Validated anchor resolved for a single character during one generation request. */
data class ResolvedCharacterAnchor(
    val characterKey: String,
    val characterName: String,
    val imagePath: String,
    val file: File,
    val strength: Float,
    val fidelity: Float,
    val nsfwFaceLockOnly: Boolean
)

/**
 * Outcome of merging pinned visual anchors into a generation request's reference plan.
 * Never appends everyday wardrobe/clothing text, especially under intimate/NSFW mode.
 */
data class AppliedAnchorResult(
    val references: List<ReferenceSpec>,
    val anchorAssetPaths: Map<String, String> = emptyMap(),
    val vibeAnchor: ResolvedCharacterAnchor? = null,
    val applied: List<ResolvedCharacterAnchor> = emptyList(),
    val fellBackMissing: Boolean = false
) {
    val hasAppliedAnchor: Boolean get() = applied.isNotEmpty()
    val isFaceLockOnlyNsfw: Boolean get() = applied.any { it.nsfwFaceLockOnly }
}

/**
 * Resolves and prioritizes user-locked character face anchors ahead of default portrait references.
 * When a pinned anchor file has been deleted or is unreadable, gracefully falls back to existing
 * references without throwing.
 */
object CharacterAnchorResolver {
    const val ANCHOR_ASSET_PREFIX = "anchor://"
    const val EVIDENCE_SOURCE = "visual-anchor-lock"
    const val MAX_ANCHOR_FILE_BYTES = 40L * 1024 * 1024
    const val EVIDENCE_REASON_STANDARD = "face-lock"
    const val EVIDENCE_REASON_NSFW = "face-lock-only-nsfw"

    fun anchorAssetId(characterKey: String): String = "$ANCHOR_ASSET_PREFIX${characterKey.trim()}"

    fun isAnchorAssetId(assetId: String): Boolean = assetId.startsWith(ANCHOR_ASSET_PREFIX)

    fun isUsableImageFile(path: String?): Boolean {
        val clean = path?.trim().orEmpty()
        if (clean.isEmpty()) return false
        val file = File(clean)
        return file.isFile && file.length() in 1..MAX_ANCHOR_FILE_BYTES
    }

    /** True when the recipe/prompt indicates intimate/NSFW mode where only face/hair/eye traits stay locked. */
    fun isFaceLockOnlyNsfw(recipe: ImageRecipe, prompt: String = ""): Boolean {
        val passage = recipe.evidence.firstOrNull { it.kind == ImageEvidenceKind.Passage }?.value.orEmpty()
        return WardrobeInlineArtBridge.isIntimateOrNsfw(
            explicitNsfw = recipe.nsfw,
            sourceText = passage,
            prompt = prompt
        )
    }

    /**
     * Resolves existing, valid visual anchors for [castKeys] in order.
     * Returns `(validAnchors, fellBackMissing)`. Missing files are skipped gracefully.
     */
    fun resolveValidAnchors(
        bookId: Long,
        castKeys: List<String>,
        store: CharacterAnchorStore,
        nsfwFaceLockOnly: Boolean = false
    ): Pair<List<ResolvedCharacterAnchor>, Boolean> {
        if (bookId <= 0L || castKeys.isEmpty()) return emptyList<ResolvedCharacterAnchor>() to false
        val bookAnchors = store.anchorsForBook(bookId)
        if (bookAnchors.isEmpty()) return emptyList<ResolvedCharacterAnchor>() to false
        val resolved = mutableListOf<ResolvedCharacterAnchor>()
        var missing = false
        for (rawKey in castKeys.distinct()) {
            val key = rawKey.trim()
            val entry = bookAnchors[key] ?: continue
            val file = File(entry.imagePath)
            if (!file.isFile || file.length() !in 1..MAX_ANCHOR_FILE_BYTES) {
                missing = true
                continue
            }
            resolved += ResolvedCharacterAnchor(
                characterKey = entry.characterKey,
                characterName = entry.characterName,
                imagePath = file.absolutePath,
                file = file,
                strength = entry.strength.coerceIn(0f, 1f),
                fidelity = entry.fidelity.coerceIn(0f, 1f),
                nsfwFaceLockOnly = nsfwFaceLockOnly
            )
        }
        return resolved to missing
    }

    /**
     * Applies valid visual anchors ahead of existing [ImageRecipe.references] according to backend capabilities:
     * - Character-reference capable backends (e.g. NovelAI V4.5/V5 official): injects as `ReferenceKind.CHARACTER`
     *   and drops mutually exclusive `ReferenceKind.STYLE` refs when `capabilities.exclusiveCharacterAndStyle` is true.
     * - Vibe-only backends (e.g. NovelAI V4.0 official): surfaces the lead anchor as `vibeAnchor` when no explicit
     *   character/style reference is already attached.
     * - Text-only / relay backends: leaves references untouched without error.
     */
    fun applyToReferences(
        bookId: Long?,
        recipe: ImageRecipe,
        capabilities: ImageCapabilities,
        store: CharacterAnchorStore,
        prompt: String = ""
    ): AppliedAnchorResult {
        if (bookId == null || bookId <= 0L) {
            return AppliedAnchorResult(references = recipe.references)
        }
        val castKeys = recipe.cast.map { it.characterKey }.ifEmpty { recipe.shot.cast }
        val nsfwOnly = isFaceLockOnlyNsfw(recipe, prompt)
        val (valid, fellBackMissing) = resolveValidAnchors(bookId, castKeys, store, nsfwOnly)
        if (valid.isEmpty()) {
            return AppliedAnchorResult(
                references = recipe.references,
                fellBackMissing = fellBackMissing
            )
        }
        if (capabilities.maxCharacterReferences > 0 && capabilities.maxReferences > 0) {
            val selectedAnchors = valid.take(capabilities.maxCharacterReferences)
            val anchorSpecs = selectedAnchors.map { anchor ->
                ReferenceSpec(
                    assetId = anchorAssetId(anchor.characterKey),
                    kind = ReferenceKind.CHARACTER,
                    characterKey = anchor.characterKey,
                    strength = anchor.strength,
                    informationExtracted = 1f,
                    fidelity = anchor.fidelity
                )
            }
            val overriddenKeys = selectedAnchors.mapTo(mutableSetOf()) { it.characterKey }
            val existingKept = recipe.references.filter { ref ->
                when (ref.kind) {
                    ReferenceKind.CHARACTER -> ref.characterKey !in overriddenKeys
                    ReferenceKind.STYLE -> !capabilities.exclusiveCharacterAndStyle
                }
            }
            val combined = (anchorSpecs + existingKept)
                .distinctBy { it.assetId to it.kind }
                .let { all ->
                    val limitedChars = mutableListOf<ReferenceSpec>()
                    val out = mutableListOf<ReferenceSpec>()
                    for (spec in all) {
                        if (spec.kind == ReferenceKind.CHARACTER) {
                            if (limitedChars.size >= capabilities.maxCharacterReferences) continue
                            limitedChars += spec
                        }
                        if (out.size >= capabilities.maxReferences) break
                        out += spec
                    }
                    out
                }
            val appliedKeys = combined
                .filter { it.kind == ReferenceKind.CHARACTER && isAnchorAssetId(it.assetId) }
                .mapNotNull { it.characterKey }
                .toSet()
            val actuallyApplied = selectedAnchors.filter { it.characterKey in appliedKeys }
            val pathMap = actuallyApplied.associate { anchorAssetId(it.characterKey) to it.imagePath }
            return AppliedAnchorResult(
                references = combined,
                anchorAssetPaths = pathMap,
                applied = actuallyApplied,
                fellBackMissing = fellBackMissing
            )
        }
        if (capabilities.vibe && recipe.references.none { it.kind == ReferenceKind.CHARACTER || it.kind == ReferenceKind.STYLE }) {
            val lead = valid.first()
            return AppliedAnchorResult(
                references = recipe.references,
                vibeAnchor = lead,
                applied = listOf(lead),
                fellBackMissing = fellBackMissing
            )
        }
        return AppliedAnchorResult(
            references = recipe.references,
            fellBackMissing = fellBackMissing
        )
    }

    /** Appends observable evidence entries for applied visual anchors (never writes clothing words). */
    fun appendEvidence(
        base: List<ImageGenerationEvidence>,
        result: AppliedAnchorResult
    ): List<ImageGenerationEvidence> {
        if (!result.hasAppliedAnchor) return base
        val extra = result.applied.map { anchor ->
            ImageGenerationEvidence(
                kind = ImageEvidenceKind.Character,
                source = EVIDENCE_SOURCE,
                value = anchor.characterKey,
                status = ImageEvidenceStatus.Applied,
                reason = if (anchor.nsfwFaceLockOnly) EVIDENCE_REASON_NSFW else EVIDENCE_REASON_STANDARD
            )
        }
        return base + extra
    }
}
