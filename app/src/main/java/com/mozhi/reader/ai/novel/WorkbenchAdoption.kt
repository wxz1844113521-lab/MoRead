package com.mozhi.reader.ai.novel

import androidx.room.withTransaction
import com.mozhi.reader.R
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.novel.*
import kotlinx.coroutines.*

internal suspend fun adoptWorkbenchTask(
    database: MoReadDatabase, library: LibraryRepository, illustrations: IllustrationRepository,
    consistency: ImageConsistencyRepository, taskId: String, review: ChapterReviewDecision? = null,
    mergeCharacters: suspend (Long, Int, NovelMarkResult) -> Unit,
    reconcileStageUses: suspend (Long) -> Unit, text: (Int) -> String
): NovelWorkbenchTaskEntity? {
    val dao = database.novelWorkbenchDao()
    fun now() = System.currentTimeMillis()
        val task = dao.task(taskId)?.takeIf { it.status == "REVIEW" } ?: return null
        require(review == null || review.expected == task) { text(R.string.wb_result_changed) }
        require(library.bookTextRevision(task.bookId) == task.sourceRevision) { text(R.string.wb_source_changed) }
        if (task.kind == "MARK") {
            val marks = NovelMarksCodec.decode(task.candidateJson) ?: error(text(R.string.wb_candidate_missing))
            withContext(NonCancellable) {
                database.withTransaction {
                    require(library.bookTextRevision(task.bookId) == task.sourceRevision) { text(R.string.wb_source_changed) }
                    val previous = database.novelStageDao().getMark(task.bookId, task.chapterIndex)
                        ?.takeIf { it.sourceRevision == task.sourceRevision }
                    database.novelStageDao().saveMark(ChapterStageMarkEntity(task.bookId, task.chapterIndex,
                        task.sourceRevision, "DONE", marksJson = NovelMarksCodec.encode(marks),
                        cgIllustrationId = previous?.cgIllustrationId, updatedAt = now(), scopeEnd = task.scopeEnd))
                    review?.let { validateCharacterReview(it, marks, dao.characters(task.bookId)) }
                    mergeCharacters(task.bookId, task.chapterIndex, marks)
                    review?.let { applyCharacterReview(database, consistency, it) }
                    reconcileStageUses(task.bookId)
                    dao.saveTask(task.copy(status = "DONE", updatedAt = now()))
                }
            }
        } else {
            val candidate = WorkbenchCandidate.decode(task.candidateJson)?.entity() ?: error(text(R.string.wb_candidate_missing))
            withContext(NonCancellable) {
                database.withTransaction {
                    val saved = illustrations.keepStudioCandidate(candidate, discardSourceAfterSave = false)
                    if (task.kind == "CG") {
                        val mark = database.novelStageDao().getMark(task.bookId, task.chapterIndex) ?: error(text(R.string.wb_mark_failed))
                        database.novelStageDao().saveMark(mark.copy(cgIllustrationId = saved.id, updatedAt = now()))
                    } else if (task.kind != "INLINE") database.novelStageDao().saveAsset(StageArtAssetEntity(task.bookId, task.kind, task.assetKey, saved.id, task.prompt, now()))
                    val sourceImage = task.sourceTaskId.removePrefix("image:").toLongOrNull()
                    val previousUses = sourceImage?.let { id -> database.workbenchRefinementDao().uses(task.bookId)
                        .filter { it.illustrationId == id && it.current } }.orEmpty()
                    if (previousUses.isNotEmpty()) {
                        // Replacing a shared asset updates each explicit use; the old file and relation remain history.
                        for (use in previousUses) {
                            database.workbenchRefinementDao().retireUse(task.bookId, use.useKey)
                            database.workbenchRefinementDao().saveUse(use.copy(illustrationId = saved.id, updatedAt = now()))
                            if (use.purpose == "CG" && use.chapterIndex != null) {
                                database.novelStageDao().getMark(task.bookId, use.chapterIndex)?.let { mark ->
                                    if (mark.cgIllustrationId == sourceImage) database.novelStageDao().saveMark(mark.copy(cgIllustrationId = saved.id, updatedAt = now()))
                                }
                            }
                        }
                    } else {
                        val useKey = if (task.kind == "CG") "CG:${task.chapterIndex}" else "${task.kind}:${task.assetKey}"
                        database.workbenchRefinementDao().retireUse(task.bookId, useKey)
                        database.workbenchRefinementDao().saveUse(IllustrationUseEntity(task.bookId, useKey, saved.id,
                            task.chapterIndex.takeUnless { task.kind.startsWith("SPRITE") }, task.charOffset,
                            saved.textAnchorJson, task.kind, task.assetKey.takeIf { task.kind.startsWith("SPRITE") }.orEmpty(), true, now()))
                    }
                    dao.saveTask(task.copy(status = "DONE", illustrationId = saved.id, updatedAt = now()))
                    reconcileStageUses(task.bookId)
                }
                illustrations.discardStudioCandidate(task.bookId, candidate.imagePath)
            }
        }
        return dao.task(taskId)
    }

