package com.mozhi.reader.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NovelWorkbenchDao {
    @Query("SELECT * FROM novel_workbench_tasks WHERE bookId = :bookId AND status NOT IN ('DONE','DISMISSED') ORDER BY createdAt, id")
    fun observeActiveTasks(bookId: Long): Flow<List<NovelWorkbenchTaskEntity>>
    @Query("SELECT * FROM novel_workbench_tasks WHERE bookId = :bookId AND status IN ('DONE','DISMISSED') ORDER BY updatedAt DESC, id LIMIT :limit OFFSET :offset")
    fun observeHistory(bookId: Long, limit: Int, offset: Int): Flow<List<NovelWorkbenchTaskEntity>>
    @Query("DELETE FROM novel_workbench_tasks WHERE bookId = :bookId AND status IN ('DONE','DISMISSED')")
    suspend fun clearHistory(bookId: Long): Int
    @Query("SELECT batchId, status, COUNT(*) AS count FROM novel_workbench_tasks WHERE bookId = :bookId GROUP BY batchId,status")
    fun observeCounts(bookId: Long): Flow<List<WorkbenchTaskCount>>
    @Query("SELECT * FROM novel_workbench_tasks WHERE bookId = :bookId ORDER BY createdAt, id")
    fun observeTasks(bookId: Long): Flow<List<NovelWorkbenchTaskEntity>>
    @Query("""SELECT * FROM novel_workbench_tasks WHERE bookId = :bookId AND
        (batchId IN (SELECT batchId FROM novel_workbench_tasks WHERE bookId = :bookId
            AND status IN ('PENDING','PAUSED','RUNNING','REVIEW','FAILED','UNKNOWN','BLOCKED'))
        OR batchId = (SELECT batchId FROM novel_workbench_tasks WHERE bookId = :bookId AND id = :detailTaskId))
        ORDER BY createdAt, id""")
    fun observeSummaryTasks(bookId: Long, detailTaskId: String?): Flow<List<NovelWorkbenchTaskEntity>>
    @Query("SELECT * FROM novel_workbench_tasks WHERE bookId = :bookId ORDER BY createdAt, id")
    suspend fun tasks(bookId: Long): List<NovelWorkbenchTaskEntity>
    @Query("SELECT * FROM novel_workbench_tasks WHERE id = :id")
    suspend fun task(id: String): NovelWorkbenchTaskEntity?
    @Upsert suspend fun saveTask(task: NovelWorkbenchTaskEntity)
    @Query("UPDATE novel_workbench_tasks SET status = :toStatus, updatedAt = :now WHERE bookId = :bookId AND status = :fromStatus")
    suspend fun changeStatus(bookId: Long, fromStatus: String, toStatus: String, now: Long)
    @Query("UPDATE novel_workbench_tasks SET status = 'RUNNING', error = '', updatedAt = :now WHERE id = :id AND status = 'PENDING'")
    suspend fun claim(id: String, now: Long): Int
    @Query("SELECT * FROM novel_workbench_characters WHERE bookId = :bookId ORDER BY sinceChapter, name")
    fun observeCharacters(bookId: Long): Flow<List<NovelWorkbenchCharacterEntity>>
    @Query("SELECT * FROM novel_workbench_characters WHERE bookId = :bookId ORDER BY sinceChapter, name")
    suspend fun characters(bookId: Long): List<NovelWorkbenchCharacterEntity>
    @Upsert suspend fun saveCharacter(character: NovelWorkbenchCharacterEntity)
    @Query("DELETE FROM novel_workbench_characters WHERE bookId = :bookId AND characterKey = :characterKey")
    suspend fun deleteCharacter(bookId: Long, characterKey: String)
}

data class WorkbenchTaskCount(val batchId: String, val status: String, val count: Int)
