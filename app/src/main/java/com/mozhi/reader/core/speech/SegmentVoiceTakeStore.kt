package com.mozhi.reader.core.speech

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A single successfully synthesized voice take for either an audiobook script segment
 * or a reader/stage tap-to-speak line. Never records failed or cancelled attempts.
 */
@Serializable
data class SegmentVoiceTake(
    val id: String,
    val audioPath: String,
    val speakerName: String,
    val roleId: Long? = null,
    val instruction: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
private data class SegmentTakeBucket(
    val takes: List<SegmentVoiceTake> = emptyList(),
    val selectedTakeId: String? = null
)

@Serializable
private data class SegmentTakeDocument(
    val version: Int = 1,
    val buckets: Map<String, SegmentTakeBucket> = emptyMap()
)

/**
 * Zero-Room-migration JSON store keeping up to [MAX_TAKES_PER_LINE] recent synthesized voice takes
 * per script segment or tap-to-speak line at `files/theater-takes/takes-v1.json`.
 */
@Singleton
class SegmentVoiceTakeStore private constructor(
    private val backingFile: File?,
    private val mutex: Mutex = Mutex()
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        backingFile = File(File(context.filesDir, "theater-takes"), "takes-v1.json")
    )

    private var cache: SegmentTakeDocument? = null

    suspend fun getTakes(key: String): List<SegmentVoiceTake> = mutex.withLock {
        loadLocked().buckets[key]?.takes.orEmpty()
    }

    suspend fun getSelectedIndex(key: String): Int = mutex.withLock {
        val bucket = loadLocked().buckets[key] ?: return@withLock -1
        if (bucket.takes.isEmpty()) return@withLock -1
        val idx = bucket.selectedTakeId?.let { id -> bucket.takes.indexOfFirst { it.id == id } } ?: -1
        if (idx >= 0) idx else bucket.takes.lastIndex
    }

    /**
     * Records a successful synthesis take (keeps at most [MAX_TAKES_PER_LINE] latest entries).
     * Duplicate audio paths are updated in place without blowing away history.
     */
    suspend fun recordTake(
        key: String,
        take: SegmentVoiceTake,
        selectNew: Boolean = true
    ): List<SegmentVoiceTake> = mutex.withLock {
        if (key.isBlank() || take.audioPath.isBlank()) return@withLock emptyList()
        val doc = loadLocked()
        val current = doc.buckets[key]?.takes.orEmpty()
        val deduped = current.filterNot { it.audioPath == take.audioPath || it.id == take.id }
        val updated = (deduped + take).takeLast(MAX_TAKES_PER_LINE)
        val nextSelectedId = if (selectNew) {
            take.id
        } else {
            doc.buckets[key]?.selectedTakeId?.takeIf { id -> updated.any { it.id == id } } ?: updated.lastOrNull()?.id
        }
        val nextBuckets = doc.buckets.toMutableMap().apply {
            this[key] = SegmentTakeBucket(takes = updated, selectedTakeId = nextSelectedId)
        }
        saveLocked(doc.copy(buckets = nextBuckets))
        updated
    }

    /** Seeds the previous existing audio as take #1 before appending a newly re-voiced take. */
    suspend fun seedAndRecord(
        key: String,
        previousTake: SegmentVoiceTake?,
        newTake: SegmentVoiceTake
    ): List<SegmentVoiceTake> {
        if (previousTake != null && previousTake.audioPath.isNotBlank() && previousTake.audioPath != newTake.audioPath) {
            val existing = getTakes(key)
            if (existing.none { it.audioPath == previousTake.audioPath }) {
                recordTake(key, previousTake, selectNew = false)
            }
        }
        return recordTake(key, newTake, selectNew = true)
    }

    suspend fun selectTake(key: String, index: Int): SegmentVoiceTake? = mutex.withLock {
        val doc = loadLocked()
        val bucket = doc.buckets[key] ?: return@withLock null
        val chosen = bucket.takes.getOrNull(index) ?: return@withLock null
        val nextBuckets = doc.buckets.toMutableMap().apply {
            this[key] = bucket.copy(selectedTakeId = chosen.id)
        }
        saveLocked(doc.copy(buckets = nextBuckets))
        chosen
    }

    private suspend fun loadLocked(): SegmentTakeDocument {
        cache?.let { return it }
        val file = backingFile ?: return SegmentTakeDocument().also { cache = it }
        val loaded = withContext(Dispatchers.IO) {
            if (!file.isFile) SegmentTakeDocument()
            else runCatching { json.decodeFromString(SegmentTakeDocument.serializer(), file.readText()) }
                .getOrDefault(SegmentTakeDocument())
        }
        cache = loaded
        return loaded
    }

    private suspend fun saveLocked(document: SegmentTakeDocument) {
        cache = document
        val file = backingFile ?: return
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val encoded = json.encodeToString(SegmentTakeDocument.serializer(), document)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(encoded)
            if (!tmp.renameTo(file)) {
                file.writeText(encoded)
                tmp.delete()
            }
        }
    }

    companion object {
        const val MAX_TAKES_PER_LINE = 5
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun scriptKey(bookId: Long, chapterIndex: Int, segmentId: Long): String =
            "script:$bookId:$chapterIndex:$segmentId"

        fun tapKey(bookId: Long, chapterIndex: Int, text: String): String =
            "tap:$bookId:$chapterIndex:${text.trim().hashCode().toUInt().toString(16)}"

        fun inMemory(): SegmentVoiceTakeStore = SegmentVoiceTakeStore(backingFile = null)
        fun forFile(file: File): SegmentVoiceTakeStore = SegmentVoiceTakeStore(backingFile = file)
    }
}
