package com.mozhi.reader.core.library

import android.app.Application
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.mozhi.reader.core.database.DatabaseMigrations
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.ChapterAnalysisEntity
import com.mozhi.reader.core.database.entity.CharacterProfileEntity
import com.mozhi.reader.core.database.entity.IllustrationCandidateEntity
import com.mozhi.reader.core.database.entity.ImagePromptEntity
import com.mozhi.reader.core.database.entity.SceneProfileEntity
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StudioKnowledgeMigrationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context get() = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getDatabasePath(name: String) = File(temporary.root, name)
    }

    @Test fun upgradeFrom35KeepsBooksProgressAndVoicesAndAddsStudioTables() = runBlocking {
        val relative = "schemas/com.mozhi.reader.core.database.MoReadDatabase/35.json"
        val schema = Json.parseToJsonElement(
            listOf(File(relative), File("app/$relative")).first { it.isFile }.readText()
        ).jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("studio.db"), null).use { old ->
            schema.getValue("entities").jsonArray.forEach { item ->
                val entity = item.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                old.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index ->
                    old.execSQL(
                        index.jsonObject.getValue("createSql").jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table)
                    )
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL(
                "INSERT INTO books (id,title,author,coverPath,epubPath,sourceType,importedAt,totalChapters," +
                    "lastReadChapterIndex,lastReadCharOffset,lastReadAt,textVersion,tags,metadataEdited) " +
                    "VALUES (7,'旧书','作者',NULL,'','TXT',1,12,5,880,99,4,'',0)"
            )
            old.execSQL(
                "INSERT INTO audiobook_roles (id,bookId,name,aliases,kind,gender,engine,voiceId,extraJson,color,sortOrder,source) " +
                    "VALUES (3,7,'林遥','小遥','CHARACTER','FEMALE','AI','voice-abc','','',0,'USER')"
            )
            old.version = 35
        }

        val db = Room.databaseBuilder(context, MoReadDatabase::class.java, "studio.db")
            .addMigrations(DatabaseMigrations.Migration35To36, DatabaseMigrations.Migration36To37,
                DatabaseMigrations.Migration37To38,
                DatabaseMigrations.Migration38To39,
                DatabaseMigrations.Migration39To40,
                DatabaseMigrations.Migration40To41,
                DatabaseMigrations.Migration41To42, DatabaseMigrations.Migration42To43, DatabaseMigrations.Migration43To44,
                DatabaseMigrations.Migration44To45).build()
        try {
            val book = db.bookDao().getBook(7)!!
            assertEquals("旧书", book.title)
            assertEquals(5, book.lastReadChapterIndex)
            assertEquals(880, book.lastReadCharOffset)
            assertEquals("voice-abc", db.audiobookDao().getRoles(7).single().voiceId)

            val now = 1_000L
            val dao = db.studioKnowledgeDao()
            dao.savePrompt(
                ImagePromptEntity(
                    id = "p1", bookId = 7, title = "雨夜", positive = "rain, lantern", negative = "text",
                    createdAt = now, updatedAt = now
                )
            )
            dao.saveAnalysis(
                ChapterAnalysisEntity(
                    bookId = 7, chapterIndex = 5, sourceRevision = "r1", sourceHash = "h1", scopeEnd = 880,
                    modelKey = "m", modelLabel = "模型", promptVersion = 1, status = "READY",
                    contentJson = "{}", createdAt = now, updatedAt = now
                )
            )
            dao.saveCandidate(
                IllustrationCandidateEntity(
                    id = "c1", bookId = 7, chapterIndex = 5, startCharOffset = 10, endCharOffset = 20,
                    sourceText = "原文", createdAt = now, updatedAt = now
                )
            )
            dao.saveScene(SceneProfileEntity(id = "s1", bookId = 7, name = "山门", createdAt = now, updatedAt = now))
            dao.saveCharacter(
                CharacterProfileEntity(
                    id = "ch1", bookId = 7, characterKey = "林遥", displayName = "林遥",
                    createdAt = now, updatedAt = now
                )
            )

            assertEquals("rain, lantern", dao.observePrompts(7).first().single().positive)
            assertEquals(880, dao.getAnalysis(7, 5)!!.scopeEnd)
            assertEquals("原文", dao.observeCandidates(7).first().single().sourceText)
            assertEquals("山门", dao.observeScenes(7).first().single().name)
            assertEquals("林遥", dao.observeCharacters(7).first().single().displayName)

            db.bookDao().deleteBook(7)
            assertTrue(dao.observePrompts(7).first().isEmpty())
            assertTrue(dao.observeCandidates(7).first().isEmpty())
            assertTrue(dao.observeScenes(7).first().isEmpty())
            assertTrue(dao.observeCharacters(7).first().isEmpty())
        } finally {
            db.close()
        }
    }
}
