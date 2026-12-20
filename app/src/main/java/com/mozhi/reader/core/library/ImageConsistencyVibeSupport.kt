package com.mozhi.reader.core.library

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.ImageReferenceInput
import com.mozhi.reader.ai.client.NovelAiImageClient
import com.mozhi.reader.ai.client.VibeTransferInput
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.core.illustration.vision.VibeTransferStore
import com.mozhi.reader.core.media.ImageApiSettingsStore
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val MAX_VIBE_FILE_BYTES = 40L * 1024 * 1024

internal suspend fun encodeNovelAiStyleVibe(
    context: Context,
    imageApiSettings: ImageApiSettingsStore,
    vibeMutex: Mutex,
    recipe: ImageRecipe,
    ref: ReferenceSpec,
    bytes: ByteArray,
    client: NovelAiImageClient
): ImageReferenceInput {
    val cacheKey = MessageDigest.getInstance("SHA-256")
        .digest(bytes + "${recipe.backend}:${ref.informationExtracted}".toByteArray())
        .joinToString("") { "%02x".format(it) }
    val encoded = vibeMutex.withLock {
        withContext(Dispatchers.IO) {
            val cache = File(context.filesDir, "image-vibes/$cacheKey.bin")
            if (cache.isFile && cache.length() in 1..30L * 1024 * 1024) {
                cache.readBytes()
            } else {
                check(imageApiSettings.currentGenerationDispatchSettings().routing.permits(
                    recipe.generationChannelPresetId, recipe.purpose, recipe.nsfw, recipe.automaticRouting
                )) { context.getString(R.string.image_routing_blocked) }
                val data = client.encodeVibe(bytes, ref.informationExtracted)
                cache.parentFile?.mkdirs()
                val temporary = File(cache.parentFile, "$cacheKey.tmp")
                temporary.writeBytes(data)
                check(temporary.renameTo(cache)) { "Vibe 缓存保存失败" }
                data
            }
        }
    }
    return ImageReferenceInput(ref, encoded, encodedVibe = true)
}

/**
 * Loads active per-book [VibeTransferStore] references when the target model supports Vibe Transfer
 * and no character or style reference is already attached for the shot.
 */
internal fun loadBookVibeTransferInputs(
    context: Context,
    bookId: Long?,
    recipe: ImageRecipe,
    capabilities: ImageCapabilities,
    assetPathsById: Map<String, String>,
    allowVibeTransfers: Boolean
): List<VibeTransferInput> {
    if (!allowVibeTransfers || bookId == null || bookId <= 0L || !capabilities.vibe) return emptyList()
    if (recipe.references.any { it.kind == ReferenceKind.CHARACTER || it.kind == ReferenceKind.STYLE }) {
        return emptyList()
    }
    val items = VibeTransferStore(File(context.filesDir, "nai-vision/vibe-transfer-v1.json"))
        .forBook(bookId)
        .filter { it.enabled }
        .take(NovelAiImageClient.MAX_VIBE_TRANSFERS)
    if (items.isEmpty()) return emptyList()
    return items.mapNotNull { item ->
        val file = item.imagePath.takeIf(String::isNotBlank)?.let(::File)
            ?.takeIf { it.isFile && it.length() in 1..MAX_VIBE_FILE_BYTES }
            ?: assetPathsById[item.assetId]?.takeIf(String::isNotBlank)?.let(::File)
                ?.takeIf { it.isFile && it.length() in 1..MAX_VIBE_FILE_BYTES }
            ?: return@mapNotNull null
        val bytes = runCatching { normalizedReference(file, precise = false) }
            .getOrElse { file.readBytes() }
            .takeIf { it.isNotEmpty() }
            ?: return@mapNotNull null
        VibeTransferInput(
            bytes = bytes,
            informationExtracted = item.informationExtracted,
            referenceStrength = item.referenceStrength
        )
    }
}
