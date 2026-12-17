package com.mozhi.reader.core.library

import android.app.Application
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.mozhi.reader.core.database.DatabaseMigrations
import com.mozhi.reader.core.database.MoReadDatabase
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AudiobookCharacterBindingMigrationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context get() = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getDatabasePath(name: String) = File(temporary.root, name)
    }

    @Test fun version43KeepsRolesAndAudioWhenAddingOptionalCharacterBinding() = runBlocking {
        val relative = "schemas/com.mozhi.reader.core.database.MoReadDatabase/43.json"
        val schema = Json.parseToJsonElement(listOf(File(relative), File("app/$relative")).first { it.isFile }.readText())
            .jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("binding.db"), null).use { old ->
            schema.getValue("entities").jsonArray.forEach { item ->
                val entity = item.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                old.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index ->
                    old.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL("INSERT INTO audiobook_roles (id,bookId,name,aliases,kind,gender,engine,voiceId,extraJson,color,sortOrder,source) VALUES (8,3,'林玄言','','CHARACTER','UNSPECIFIED','AI','voice-8','','',0,'USER')")
            old.execSQL("INSERT INTO audiobook_segments (bookId,chapterIndex,startCharOffset,endCharOffset,roleId,emotion,instruction,audioPath,audioMillis,revision) VALUES (3,2,10,20,8,NULL,NULL,'kept.wav',700,1)")
            old.version = 43
        }
        val db = Room.databaseBuilder(context, MoReadDatabase::class.java, "binding.db")
            .addMigrations(DatabaseMigrations.Migration43To44, DatabaseMigrations.Migration44To45).build()
        try {
            val role = db.audiobookDao().getRoles(3).single()
            assertEquals("林玄言", role.name)
            assertNull(role.characterKey)
            val segment = db.audiobookDao().getSegments(3, 2).single()
            assertEquals("kept.wav", segment.audioPath)
            assertEquals(700, segment.audioMillis)
        } finally { db.close() }
    }
}
