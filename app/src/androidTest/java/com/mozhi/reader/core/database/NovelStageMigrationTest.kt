package com.mozhi.reader.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NovelStageMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MoReadDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate39To40AddsNovelTablesWithCascadeAndIndependentKeys() {
        helper.createDatabase(DB_NAME, 39).use { db ->
            db.execSQL(
                """
                INSERT INTO books (id, title, author, coverPath, epubPath, sourceType, importedAt,
                    totalChapters, lastReadChapterIndex, lastReadCharOffset, lastReadAt, textVersion, tags, metadataEdited)
                VALUES (1, '旧书', '作者', NULL, '', 'TXT', 1000, 2, 0, 0, 0, 1, '', 0)
                """.trimIndent()
            )
        }
        helper.runMigrationsAndValidate(DB_NAME, 40, true, DatabaseMigrations.Migration39To40).use { db ->
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL(
                """
                INSERT INTO chapter_stage_marks
                    (bookId, chapterIndex, sourceRevision, status, marksJson, updatedAt)
                VALUES (1, 0, 'revision-a', 'DONE', '{}', 1)
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO stage_art_assets (bookId, kind, name, illustrationId, prompt, createdAt)
                VALUES (1, 'BACKGROUND', '旧书房', 42, 'prompt', 1),
                       (1, 'SPRITE', '旧书房', 42, 'prompt', 1)
                """.trimIndent()
            )
            db.query("SELECT COUNT(*) FROM chapter_stage_marks").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM stage_art_assets").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(2, cursor.getInt(0))
            }
            db.execSQL("DELETE FROM stage_art_assets WHERE bookId = 1 AND kind = 'SPRITE' AND name = '旧书房'")
            db.query("SELECT kind FROM stage_art_assets").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("BACKGROUND", cursor.getString(0))
            }
            db.execSQL("DELETE FROM books WHERE id = 1")
            db.query("SELECT COUNT(*) FROM chapter_stage_marks").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM stage_art_assets").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    private companion object {
        const val DB_NAME = "novel-stage-migration-test.db"
    }
}
