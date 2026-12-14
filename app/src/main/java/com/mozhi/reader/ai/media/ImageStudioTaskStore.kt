package com.mozhi.reader.ai.media

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class InteractiveTaskStatus {
    RUNNING,
    INTERRUPTED_UNKNOWN,
    COMPLETED
}

/**
 * Credential-free checkpoint for an interactive generation task so an OS process kill
 * never silently loses the user's anchor/recipe or automatically re-bills on restart.
 */
@Serializable
data class ImageStudioTaskCheckpoint(
    val taskId: String,
    val bookId: Long,
    val chapterIndex: Int,
    val charOffset: Int? = null,
    val anchor: String = "",
    val source: String = "",
    val taskInstruction: String = "",
    val recipeJson: String = "",
    val processId: Int = 0,
    val startedAt: Long = 0L,
    val status: InteractiveTaskStatus = InteractiveTaskStatus.RUNNING
)

class ImageStudioTaskStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file: File get() = File(dir, "active-interactive.json")

    fun saveRunning(checkpoint: ImageStudioTaskCheckpoint) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "active-interactive.tmp")
            tmp.writeText(json.encodeToString(checkpoint.copy(status = InteractiveTaskStatus.RUNNING)))
            tmp.renameTo(file)
        }
    }

    fun markCompleted() {
        clear()
    }

    fun clear() {
        runCatching { if (file.exists()) file.delete() }
    }

    fun loadRecoverable(bookId: Long, currentPid: Int): ImageStudioTaskCheckpoint? {
        val loaded = runCatching {
            if (!file.isFile) return null
            json.decodeFromString<ImageStudioTaskCheckpoint>(file.readText())
        }.getOrNull() ?: return null
        if (loaded.bookId != bookId || loaded.status == InteractiveTaskStatus.COMPLETED) return null
        if (loaded.status == InteractiveTaskStatus.RUNNING && loaded.processId != currentPid) {
            val upgraded = loaded.copy(status = InteractiveTaskStatus.INTERRUPTED_UNKNOWN)
            runCatching {
                dir.mkdirs()
                file.writeText(json.encodeToString(upgraded))
            }
            return upgraded
        }
        return loaded.takeIf { it.status == InteractiveTaskStatus.INTERRUPTED_UNKNOWN }
    }
}
