package com.mozhi.reader.core.library

import android.app.Application
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.mozhi.reader.core.database.DatabaseMigrations
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.IllustrationEntity
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class IllustrationFavoriteMigrationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context get() = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getDatabasePath(name: String) = File(temporary.root, name)
    }

    @Test fun upgradeFrom36KeepsIllustrationsAndDefaultsFavoriteToFalse() = runBlocking {
        val relative = "schemas/com.mozhi.reader.core.database.MoReadDatabase/36.json"
        val schema = Json.parseToJsonElement(
            listOf(File(relative), File("app/$relative")).first { it.isFile }.readText()
        ).jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("favorites.db"), null).use { old ->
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
                    "VALUES (7,'旧书','作者',NULL,'','TXT',1,12,5,880,99,4,'',0)"
            )
            old.execSQL(
                "INSERT INTO illustrations (bookId,chapterIndex,charOffset,sourceText,prompt,imagePath," +
                    "pixelWidth,pixelHeight,recipeJson,castKeys,textAnchorJson,createdAt) " +
                    "VALUES (7,3,120,'原文','rain','/tmp/a.png',0,0,'','[]','',1000)"
            )
            old.version = 36
        }

        val db = Room.databaseBuilder(context, MoReadDatabase::class.java, "favorites.db")
            .addMigrations(DatabaseMigrations.Migration36To37,
                DatabaseMigrations.Migration37To38,
                DatabaseMigrations.Migration38To39,
                DatabaseMigrations.Migration39To40,
                DatabaseMigrations.Migration40To41,
                DatabaseMigrations.Migration41To42, DatabaseMigrations.Migration42To43, DatabaseMigrations.Migration43To44,
                DatabaseMigrations.Migration44To45).build()
        try {
            val dao = db.illustrationDao()
            val stored = dao.observeForBook(7).first().single()
            assertEquals("rain", stored.prompt)
            assertEquals(120, stored.charOffset)
            assertFalse(stored.favorite)

            dao.setFavorite(stored.id, true)
            assertTrue(dao.observeForBook(7).first().single().favorite)
            assertEquals(1, dao.observeForBook(7).first().size)
        } finally {
            db.close()
        }
    }
}
