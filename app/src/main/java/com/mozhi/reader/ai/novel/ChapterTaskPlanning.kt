package com.mozhi.reader.ai.novel

import androidx.room.withTransaction
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.retrieval.ReadingScope
import java.util.UUID

/** A repeated request may upgrade an existing task; it must not submit another analysis. */
data class ChapterPlanResult(
    val queued: Int = 0,
    val upgraded: Int = 0,
    val existing: Int = 0,
    val outsideScope: Int = 0,
    val unknown: Int = 0,
    val runnable: Int = 0,
    val adoptedChapters: List<Int> = emptyList()
)

/** Called under the repository's edit mutex, shared with completion and adoption. */
internal suspend fun planChapterTasks(
    database: MoReadDatabase, library: LibraryRepository, bookId: Long, start: Int, end: Int,
    readBounded: Boolean, prepareArt: Boolean, force: Boolean,
    missingBook: String, invalidRange: String
): ChapterPlanResult {
    val book = library.getBook(bookId)?.takeIf { it.removedAt == 0L } ?: error(missingBook)
    val chapters = library.getChapters(bookId)
    require(start >= 0 && end >= start && end < chapters.size && end - start < 100) { invalidRange }
    val scope = if (readBounded) ReadingScope.uptoProgress(book) else ReadingScope.upto(end, Int.MAX_VALUE)
    val revision = library.bookTextRevision(bookId)
    val dao = database.novelWorkbenchDao()
    val existing = dao.tasks(bookId)
    val batchId = UUID.randomUUID().toString()
    val paused = database.workbenchRefinementDao().paused(bookId) == true
    var result = ChapterPlanResult()
    database.withTransaction {
        for (chapter in chapters.filter { it.chapterIndex in start..end }) {
            if (!scope.allowsChapter(chapter.chapterIndex)) {
                result = result.copy(outsideScope = result.outsideScope + 1)
                continue
            }
            val body = library.readChapterText(bookId, chapter)
            val limit = scope.readableEnd(chapter.chapterIndex, body)
            if (limit == 0) {
                result = result.copy(outsideScope = result.outsideScope + 1)
                continue
            }
            val saved = database.novelStageDao().getMark(bookId, chapter.chapterIndex)
            if (!force && saved?.status == "DONE" && saved.sourceRevision == revision && saved.scopeEnd >= limit) {
                result = result.copy(adoptedChapters = result.adoptedChapters + chapter.chapterIndex)
                continue
            }
            val prior = existing.firstOrNull { it.kind == "MARK" && it.chapterIndex == chapter.chapterIndex &&
                it.sourceRevision == revision && it.scopeEnd >= limit && it.status in
                (if (force) ACTIVE_CHAPTER_TASKS - "DONE" else ACTIVE_CHAPTER_TASKS) }
            if (prior != null) {
                val upgrade = prepareArt && prior.prompt != "PREPARE_ART"
                if (upgrade) dao.saveTask(prior.copy(prompt = "PREPARE_ART", updatedAt = System.currentTimeMillis()))
                result = result.copy(upgraded = result.upgraded + if (upgrade) 1 else 0,
                    existing = result.existing + 1,
                    unknown = result.unknown + if (prior.status == "UNKNOWN") 1 else 0,
                    runnable = result.runnable + if (prior.status in setOf("PENDING", "PAUSED", "RUNNING")) 1 else 0)
                continue
            }
            val stamp = System.currentTimeMillis()
            dao.saveTask(NovelWorkbenchTaskEntity(UUID.randomUUID().toString(), bookId, chapter.chapterIndex,
                "MARK", chapter.chapterIndex.toString(), chapter.title, prompt = if (prepareArt) "PREPARE_ART" else "",
                scopeEnd = limit, sourceRevision = revision, status = if (paused) "PAUSED" else "PENDING",
                batchId = batchId, createdAt = stamp, updatedAt = stamp))
            result = result.copy(queued = result.queued + 1, runnable = result.runnable + 1)
        }
    }
    return result
}

private val ACTIVE_CHAPTER_TASKS = setOf("PENDING", "PAUSED", "RUNNING", "REVIEW", "DONE", "UNKNOWN")
