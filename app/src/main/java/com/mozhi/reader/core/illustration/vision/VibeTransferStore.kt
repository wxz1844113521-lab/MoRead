package com.mozhi.reader.core.illustration.vision

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One per-book Vibe Transfer reference selected from the illustration gallery. */
@Serializable
data class VibeReferenceItem(
    val assetId: String = "",
    val imagePath: String = "",
    val informationExtracted: Float = VibeTransferStore.DEFAULT_INFORMATION_EXTRACTED,
    val referenceStrength: Float = VibeTransferStore.DEFAULT_REFERENCE_STRENGTH,
    val enabled: Boolean = true
)

/** Stable identity for UI updates; falls back to the image path when no asset id was recorded. */
val VibeReferenceItem.vibeKey: String get() = assetId.trim().ifBlank { imagePath.trim() }

@Serializable
data class VibeTransferFile(
    val schemaVersion: Int = 1,
    val books: Map<String, List<VibeReferenceItem>> = emptyMap()
)

/**
 * Per-book Vibe Transfer configuration persisted as JSON in files/nai-vision/vibe-transfer-v1.json.
 * Writes go to a sibling temporary file and replace the target atomically.
 */
class VibeTransferStore(private val file: File) {
    private val lock = locks.computeIfAbsent(file.canonicalPath) { ReentrantLock() }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    fun forBook(bookId: Long): List<VibeReferenceItem> {
        if (bookId <= 0L) return emptyList()
        return lock.withLock { normalize(read().books[bookId.toString()].orEmpty()) }
    }

    /** Normalizes and persists the list, returning the exact clamped list stored for [bookId]. */
    fun saveForBook(bookId: Long, items: List<VibeReferenceItem>): List<VibeReferenceItem> {
        if (bookId <= 0L) return emptyList()
        return lock.withLock {
            val cleaned = normalize(items)
            val current = read()
            val next = current.books.toMutableMap()
            if (cleaned.isEmpty()) next.remove(bookId.toString()) else next[bookId.toString()] = cleaned
            write(current.copy(books = next))
            cleaned
        }
    }

    private fun read(): VibeTransferFile = runCatching {
        if (!file.isFile) VibeTransferFile()
        else json.decodeFromString<VibeTransferFile>(file.readText(Charsets.UTF_8))
    }.getOrDefault(VibeTransferFile())

    private fun write(value: VibeTransferFile) {
        file.parentFile?.let { dir -> check(dir.isDirectory || dir.mkdirs()) { "unable to create vibe transfer directory" } }
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            temp.writeText(json.encodeToString(VibeTransferFile.serializer(), value), Charsets.UTF_8)
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    companion object {
        const val MAX_ITEMS = 4
        const val DEFAULT_INFORMATION_EXTRACTED = 1f
        const val DEFAULT_REFERENCE_STRENGTH = 0.6f
        private val locks = ConcurrentHashMap<String, ReentrantLock>()

        fun clampInformationExtracted(value: Float): Float =
            if (value.isFinite()) value.coerceIn(0f, 1f) else DEFAULT_INFORMATION_EXTRACTED

        fun clampReferenceStrength(value: Float): Float =
            if (value.isFinite()) value.coerceIn(0f, 1f) else DEFAULT_REFERENCE_STRENGTH

        /**
         * Trims identity fields, clamps both weights into 0..1, drops blank entries, removes duplicates
         * (by asset id or image path) and keeps at most [MAX_ITEMS] references.
         */
        fun normalize(items: List<VibeReferenceItem>): List<VibeReferenceItem> {
            val result = ArrayList<VibeReferenceItem>(MAX_ITEMS)
            for (raw in items) {
                val item = raw.copy(
                    assetId = raw.assetId.trim(),
                    imagePath = raw.imagePath.trim(),
                    informationExtracted = clampInformationExtracted(raw.informationExtracted),
                    referenceStrength = clampReferenceStrength(raw.referenceStrength)
                )
                if (item.assetId.isEmpty() && item.imagePath.isEmpty()) continue
                val duplicate = result.any { existing ->
                    (item.assetId.isNotEmpty() && existing.assetId == item.assetId) ||
                        (item.imagePath.isNotEmpty() && existing.imagePath == item.imagePath)
                }
                if (duplicate) continue
                result += item
                if (result.size == MAX_ITEMS) break
            }
            return result
        }
    }
}