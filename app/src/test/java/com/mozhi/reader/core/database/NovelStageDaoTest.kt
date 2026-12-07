package com.mozhi.reader.core.database

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NovelStageDaoTest {
    @Test fun `整理资产可保存观察删除并随书籍级联`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            MoReadDatabase::class.java
        ).build()
        try {
            val bookId = db.bookDao().insertBook(
                BookEntity(
                    title = "测试书", author = "作者", coverPath = null, epubPath = "",
                    sourceType = BookSourceType.TXT, importedAt = 1, totalChapters = 1
                )
            )
            val dao = db.novelStageDao()
            val mark = ChapterStageMarkEntity(bookId, 0, "r1", "DONE", marksJson = "{}", updatedAt = 1)
            dao.saveMark(mark)
            assertEquals(mark, dao.getMark(bookId, 0))
            assertEquals(listOf(mark), dao.observeMarks(bookId).first())
            val asset = StageArtAssetEntity(bookId, "BACKGROUND", "旧书房", 42, "prompt", 1)
            dao.saveAsset(asset)
            assertEquals(asset, dao.getAsset(bookId, "BACKGROUND", "旧书房"))
            assertEquals(listOf(asset), dao.observeAssets(bookId).first())
            dao.deleteAsset(bookId, "BACKGROUND", "旧书房")
            assertNull(dao.getAsset(bookId, "BACKGROUND", "旧书房"))
            dao.saveAsset(asset)
            db.bookDao().deleteBook(bookId)
            assertNull(dao.getMark(bookId, 0))
            assertEquals(emptyList<StageArtAssetEntity>(), dao.getAssets(bookId))
        } finally {
            db.close()
        }
    }
}
