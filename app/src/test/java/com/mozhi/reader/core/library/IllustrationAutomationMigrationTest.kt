package com.mozhi.reader.core.library

import android.app.Application
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.mozhi.reader.core.database.DatabaseMigrations
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.IllustrationAutomationImageUsageEntity
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationAutomationMigrationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context get() = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getDatabasePath(name: String) = File(temporary.root, name)
    }

    @Test fun upgradeFrom44CreatesAutomationTablesMatchingRoomSchema() = runBlocking {
        val relative = "schemas/com.mozhi.reader.core.database.MoReadDatabase/44.json"
        val schema = Json.parseToJsonElement(
            listOf(File(relative), File("app/$relative")).first { it.isFile }.readText()
        ).jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("automation.db"), null).use { old ->
            schema.getValue("entities").jsonArray.forEach { item ->
                val entity = item.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                old.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index ->
                    old.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL(
                "INSERT INTO books (id,title,author,coverPath,epubPath,sourceType,importedAt,totalChapters," +
                    "lastReadChapterIndex,lastReadCharOffset,lastReadAt,textVersion,tags,metadataEdited) " +
                    "VALUES (7,'书','作者',NULL,'','TXT',1,1,0,0,0,1,'',0)"
            )
            old.version = 44
        }

        val db = Room.databaseBuilder(context, MoReadDatabase::class.java, "automation.db")
            .addMigrations(DatabaseMigrations.Migration44To45)
            .build()
        try {
            db.openHelper.writableDatabase
            assertNull(db.illustrationAutomationDao().policy(7))
            val dao = db.illustrationAutomationDao()
            val day = "2026-12-16"
            assertEquals(0, dao.generatedToday(7, day))
            val firstAttempt = listOf(
                IllustrationAutomationImageUsageEntity(7, day, "task/session/shot/version/0", 1),
                IllustrationAutomationImageUsageEntity(7, day, "task/session/shot/version/1", 1)
            )
            assertTrue(dao.reserveImageUsage(firstAttempt, dailyLimit = 2))
            assertTrue(dao.reserveImageUsage(firstAttempt, dailyLimit = 2))
            assertFalse(dao.reserveImageUsage(
                listOf(IllustrationAutomationImageUsageEntity(7, day, "new-attempt", 2)),
                dailyLimit = 2
            ))
            assertEquals(2, dao.generatedToday(7, day))
        } finally {
            db.close()
        }
    }
}
