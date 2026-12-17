package com.mozhi.reader.core.illustration.automation

data class IllustrationAutomationTask(
    val id: String,
    val bookId: Long,
    val chapterIndex: Int,
    val sourceFingerprint: String,
    val mode: IllustrationAutomationMode,
    val origin: Origin,
    val status: Status,
    val sessionId: String = "",
    val expectedImages: Int = 0,
    val generatedImages: Int = 0,
    val adoptedImages: Int = 0,
    val error: String = "",
    val createdAt: Long,
    val updatedAt: Long
) {
    enum class Origin {
        CURRENT,
        PREGENERATE
    }

    enum class Status {
        QUEUED,
        ANALYZING,
        PLANNED,
        GENERATING,
        WAITING_FOR_READER,
        COMPLETED,
        PAUSED,
        UNKNOWN_RESULT,
        FAILED,
        CANCELLED
    }

    companion object {
        val RESUMABLE_STATUSES = setOf(
            Status.QUEUED,
            Status.ANALYZING,
            Status.PLANNED,
            Status.GENERATING,
            Status.PAUSED,
            Status.UNKNOWN_RESULT
        )
    }

    init {
        require(id.isNotBlank())
        require(bookId > 0)
        require(chapterIndex >= 0)
        require(sourceFingerprint.isNotBlank())
        require(expectedImages >= 0 && generatedImages >= 0 && adoptedImages >= 0)
        require(generatedImages <= expectedImages || expectedImages == 0)
        require(adoptedImages <= generatedImages)
    }
}

fun IllustrationAutomationTask.Status.isResumable(): Boolean =
    this in IllustrationAutomationTask.RESUMABLE_STATUSES
