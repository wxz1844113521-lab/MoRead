package com.mozhi.reader.ai.media

import java.io.File
import java.security.MessageDigest

/**
 * Shared helpers bridging [CharacterAnchorStore] with the V2 snapshot/review/request pipeline.
 * Ensures `anchor://` character face-lock references survive `cast = emptyList()` stripping
 * while keeping exact-request audits intact and preventing path traversal.
 */
object CharacterAnchorV2Support {
    /** Extracts the character key from an `anchor://<characterKey>` asset ID, or null if malformed. */
    fun characterKeyFromAssetId(assetId: String): String? {
        if (!CharacterAnchorResolver.isAnchorAssetId(assetId)) return null
        val key = assetId.removePrefix(CharacterAnchorResolver.ANCHOR_ASSET_PREFIX).trim()
        if (key.isEmpty() || ".." in key || '/' in key || '\\' in key) return null
        return key
    }

    /**
     * Resolves an `anchor://` reference ID to a usable local image file using [store].
     * Returns null if [bookId] is invalid, [refId] is malformed, or the file is missing/oversized.
     */
    fun resolveAnchorFile(
        refId: String,
        bookId: Long?,
        store: CharacterAnchorStore,
        anchorsRootDir: File? = null
    ): File? {
        if (bookId == null || bookId <= 0L) return null
        val characterKey = characterKeyFromAssetId(refId) ?: return null
        val recordedPath = store.anchor(bookId, characterKey)?.imagePath?.trim().orEmpty()
        if (recordedPath.isEmpty()) return null
        val file = File(recordedPath)
        if (!file.isFile || file.length() !in 1..CharacterAnchorResolver.MAX_ANCHOR_FILE_BYTES) return null
        if (anchorsRootDir != null) {
            val safe = runCatching {
                val root = anchorsRootDir.canonicalFile.toPath()
                file.canonicalFile.toPath().startsWith(root)
            }.getOrDefault(false)
            if (!safe) return null
        }
        return file
    }

    /** Computes a lowercase 64-character SHA-256 hex digest for reference-version pinning. */
    fun anchorFileSha256(file: File): String =
        MessageDigest.getInstance("SHA-256")
            .digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }

    /**
     * Merges pinned visual anchors into a newly planned V2 snapshot recipe.
     * Existing `ReferenceKind.STYLE` refs are dropped only when `capabilities.exclusiveCharacterAndStyle`
     * is true and at least one anchor character ref is active.
     */
    fun planV2AnchorReferences(
        bookId: Long,
        recipe: ImageRecipe,
        capabilities: ImageCapabilities,
        store: CharacterAnchorStore,
        prompt: String = "",
        wardrobeSwap: Boolean = recipe.wardrobeSwap
    ): AppliedAnchorResult = CharacterAnchorResolver.applyToReferences(
        bookId = bookId,
        recipe = recipe,
        capabilities = capabilities,
        store = store,
        prompt = prompt,
        wardrobeSwap = wardrobeSwap
    )

    /**
     * Resolves `anchor://` file paths directly from already-frozen [references] without mutating them.
     * Used on `exactRequest == true` paths where `recipe.cast` has already been cleared.
     */
    fun resolveExactAnchorAssetPaths(
        bookId: Long?,
        references: List<ReferenceSpec>,
        store: CharacterAnchorStore
    ): Map<String, String> {
        if (bookId == null || bookId <= 0L) return emptyMap()
        val paths = linkedMapOf<String, String>()
        for (ref in references) {
            if (!CharacterAnchorResolver.isAnchorAssetId(ref.assetId)) continue
            val file = resolveAnchorFile(ref.assetId, bookId, store) ?: continue
            paths[ref.assetId] = file.absolutePath
        }
        return paths
    }

    /**
     * Resolves an exact-request [AppliedAnchorResult] without mutating [recipe.references].
     * Preserves V4.0 Vibe-only `vibeAnchor` when no character/style ref is attached.
     */
    fun resolveForExactRequest(
        bookId: Long?,
        recipe: ImageRecipe,
        capabilities: ImageCapabilities,
        store: CharacterAnchorStore,
        prompt: String = ""
    ): AppliedAnchorResult {
        val exactPaths = resolveExactAnchorAssetPaths(bookId, recipe.references, store)
        val anchorRefs = recipe.references.filter { CharacterAnchorResolver.isAnchorAssetId(it.assetId) }
        val resolvedApplied = anchorRefs.mapNotNull { ref ->
            val path = exactPaths[ref.assetId] ?: return@mapNotNull null
            val key = ref.characterKey?.takeIf(String::isNotBlank) ?: characterKeyFromAssetId(ref.assetId) ?: return@mapNotNull null
            val entry = bookId?.let { store.anchor(it, key) }
            ResolvedCharacterAnchor(
                characterKey = key,
                characterName = entry?.characterName.orEmpty(),
                imagePath = path,
                file = File(path),
                strength = ref.strength,
                fidelity = ref.fidelity,
                nsfwFaceLockOnly = CharacterAnchorResolver.isFaceLockOnlyNsfw(recipe, prompt),
                wardrobeSwapFaceLockOnly = recipe.wardrobeSwap
            )
        }
        val vibeAnchor = if (
            resolvedApplied.isEmpty() &&
            bookId != null && bookId > 0L &&
            capabilities.vibe &&
            recipe.references.none { it.kind == ReferenceKind.CHARACTER || it.kind == ReferenceKind.STYLE }
        ) {
            val castKeys = recipe.cast.map { it.characterKey }.ifEmpty { recipe.shot.cast }
            val nsfwOnly = CharacterAnchorResolver.isFaceLockOnlyNsfw(recipe, prompt)
            CharacterAnchorResolver.resolveValidAnchors(
                bookId = bookId,
                castKeys = castKeys,
                store = store,
                nsfwFaceLockOnly = nsfwOnly,
                wardrobeSwapFaceLockOnly = recipe.wardrobeSwap
            ).first.firstOrNull()
        } else null
        val applied = if (resolvedApplied.isNotEmpty()) resolvedApplied else listOfNotNull(vibeAnchor)
        return AppliedAnchorResult(
            references = recipe.references,
            anchorAssetPaths = exactPaths,
            vibeAnchor = vibeAnchor,
            applied = applied,
            fellBackMissing = exactPaths.size < anchorRefs.size
        )
    }

    /**
     * Validates that [references] in a V2 session input are backed by cast/style selections or
     * valid `anchor://` character face-lock overrides (including mutually exclusive style omission).
     */
    fun hasValidInputReferences(recipe: ImageRecipe): Boolean {
        val references = recipe.references
        val referenceIds = references.map { it.assetId }
        if (referenceIds.any(String::isBlank) || referenceIds.distinct().size != referenceIds.size) return false
        val castKeys = recipe.cast.map { it.characterKey }.toSet()
        val defaultCastRefIds = recipe.cast.flatMap { it.referenceIds.take(1) }.toSet()
        val styleRefIds = recipe.style.referenceIds.take(3).toSet()
        val anchorRefs = references.filter {
            it.kind == ReferenceKind.CHARACTER && CharacterAnchorResolver.isAnchorAssetId(it.assetId)
        }
        val overriddenCastKeys = anchorRefs.mapNotNull { it.characterKey }.toSet()
        val allowedCastRefIds = recipe.cast
            .filter { it.characterKey !in overriddenCastKeys }
            .flatMap { it.referenceIds.take(1) }
            .toSet()
        val hasAnchorCharRef = anchorRefs.isNotEmpty()
        val actualIds = referenceIds.toSet()
        val allowedIds = buildSet {
            addAll(allowedCastRefIds)
            addAll(anchorRefs.map { it.assetId })
            addAll(styleRefIds)
        }
        val exactDefaultMatch = actualIds == (defaultCastRefIds + styleRefIds)
        val anchorOverrideMatch = hasAnchorCharRef &&
            actualIds.all { it in allowedIds } &&
            (actualIds.containsAll(allowedCastRefIds + anchorRefs.map { it.assetId })) &&
            (actualIds.containsAll(styleRefIds) || references.none { it.kind == ReferenceKind.STYLE })
        if (!exactDefaultMatch && !anchorOverrideMatch) return false
        if (references.any { ref ->
                ref.strength !in 0f..1f || ref.informationExtracted !in 0f..1f || ref.fidelity !in 0f..1f ||
                    (ref.kind == ReferenceKind.CHARACTER &&
                        (ref.characterKey == null || ref.characterKey !in castKeys)) ||
                    (CharacterAnchorResolver.isAnchorAssetId(ref.assetId) &&
                        characterKeyFromAssetId(ref.assetId) != ref.characterKey)
            }) return false
        if (referenceIds.isNotEmpty() && recipe.referenceVersions.keys != actualIds) return false
        return recipe.referenceVersions.values.all { it.matches(SHA256_REGEX) }
    }

    /** Computes SHA-256 reference version pins for both library assets and `anchor://` face-lock files. */
    fun computeReferenceVersions(
        recipe: ImageRecipe,
        bookId: Long?,
        libraryAssets: Map<String, String>,
        anchorStore: CharacterAnchorStore
    ): Map<String, String> = recipe.references.associate { ref ->
        val file = if (CharacterAnchorResolver.isAnchorAssetId(ref.assetId)) {
            resolveAnchorFile(ref.assetId, bookId, anchorStore)
        } else {
            libraryAssets[ref.assetId]?.let(::File)
        } ?: error("Reference removed")
        require(file.isFile && file.length() in 1..CharacterAnchorResolver.MAX_ANCHOR_FILE_BYTES)
        ref.assetId to anchorFileSha256(file)
    }

    private val SHA256_REGEX = Regex("[0-9a-fA-F]{64}")
}
