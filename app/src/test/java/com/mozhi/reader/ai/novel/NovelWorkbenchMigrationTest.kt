package com.mozhi.reader.ai.novel

import android.app.Application
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.mozhi.reader.core.database.DatabaseMigrations
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NovelWorkbenchMigrationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context get() = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getDatabasePath(name: String) = File(temporary.root, name)
    }
    private fun open() = Room.databaseBuilder(context, MoReadDatabase::class.java, "workbench.db")
        .addMigrations(DatabaseMigrations.Migration40To41, DatabaseMigrations.Migration41To42, DatabaseMigrations.Migration42To43, DatabaseMigrations.Migration43To44, DatabaseMigrations.Migration44To45).build()

    @Test fun upgradeKeepsBooksReadingPositionVoiceAndStageAndReopensWorkInProgress() = runBlocking {
        val relative = "schemas/com.mozhi.reader.core.database.MoReadDatabase/40.json"
        val schema = Json.parseToJsonElement(listOf(File(relative), File("app/$relative")).first { it.isFile }.readText())
            .jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("workbench.db"), null).use { old ->
            schema.getValue("entities").jsonArray.forEach { item ->
                val entity = item.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                old.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index ->
                    old.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL("INSERT INTO books (id,title,author,epubPath,sourceType,importedAt,totalChapters,lastReadChapterIndex," +
                "lastReadCharOffset,lastReadAt,textVersion,tags,metadataEdited,maxReachedChapterIndex,maxReachedCharOffset) " +
                "VALUES (7,'Old book','Author','','TXT',1,12,5,880,99,4,'',0,6,123)")
            old.execSQL("INSERT INTO audiobook_roles (id,bookId,name,aliases,kind,gender,engine,voiceId,extraJson,color,sortOrder,source) " +
                "VALUES (3,7,'Hero','Captain','CHARACTER','FEMALE','AI','voice-abc','','',0,'USER')")
            old.execSQL("INSERT INTO illustrations (id,bookId,sourceText,prompt,imagePath,pixelWidth,pixelHeight,createdAt) " +
                "VALUES (9,7,'','portrait','original.png',32,48,1)")
            old.execSQL("INSERT INTO chapter_stage_marks (bookId,chapterIndex,sourceRevision,status,marksJson,cgIllustrationId,updatedAt) " +
                "VALUES (7,5,'r4','DONE','{}',9,1)")
            old.execSQL("INSERT INTO stage_art_assets (bookId,kind,name,illustrationId,prompt,createdAt) VALUES (7,'SPRITE','Hero',9,'portrait',1)")
            old.version = 40
        }
        val task = NovelWorkbenchTaskEntity("candidate", 7, 5, "MARK", "5", "Chapter 6", scopeEnd = 880,
            sourceRevision = "r4", status = "REVIEW", candidateJson = "{}", createdAt = 1, updatedAt = 2)
        val character = NovelWorkbenchCharacterEntity(7, "Hero", "Renamed hero", roleId = 3,
            confirmed = true, appearanceLocked = true, voiceLocked = true, updatedAt = 2)
        val db = open()
        try {
            val book = db.bookDao().getBook(7)!!
            assertEquals("Old book", book.title)
            assertEquals(5, book.lastReadChapterIndex)
            assertEquals(880, book.lastReadCharOffset)
            assertEquals(6, book.maxReachedChapterIndex)
            assertEquals(123, book.maxReachedCharOffset)
            assertEquals("voice-abc", db.audiobookDao().getRoles(7).single().voiceId)
            assertEquals(Int.MAX_VALUE, db.novelStageDao().getMark(7, 5)!!.scopeEnd)
            assertEquals(9L, db.novelStageDao().getAssets(7).single().illustrationId)
            assertEquals("original.png", db.illustrationDao().get(9)!!.imagePath)
            db.novelWorkbenchDao().saveTask(task)
            db.novelWorkbenchDao().saveCharacter(character)
        } finally { db.close() }
        val reopened = open()
        try {
            assertEquals(task, reopened.novelWorkbenchDao().task("candidate"))
            assertEquals(character, reopened.novelWorkbenchDao().characters(7).single())
            reopened.bookDao().deleteBook(7)
            assertTrue(reopened.novelWorkbenchDao().tasks(7).isEmpty())
            assertTrue(reopened.novelWorkbenchDao().characters(7).isEmpty())
        } finally { reopened.close() }
    }
    @Test fun room41UpgradePreservesCandidatesPausesAndEvidenceBasedImageUses() = runBlocking {
        val relative = "schemas/com.mozhi.reader.core.database.MoReadDatabase/41.json"
        val schema = Json.parseToJsonElement(listOf(File(relative), File("app/$relative")).first { it.isFile }.readText())
            .jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("workbench.db"), null).use { old ->
            schema.getValue("entities").jsonArray.forEach { item ->
                val entity = item.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                old.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index ->
                    old.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL("INSERT INTO books (id,title,author,epubPath,sourceType,importedAt,totalChapters,lastReadChapterIndex,lastReadCharOffset,lastReadAt,textVersion,tags,metadataEdited,maxReachedChapterIndex,maxReachedCharOffset) VALUES (7,'Book','','','TXT',1,40,29,880,99,4,'',0,30,123)")
            old.execSQL("INSERT INTO illustrations (id,bookId,chapterIndex,charOffset,sourceText,prompt,imagePath,pixelWidth,pixelHeight,createdAt) VALUES (9,7,11,100,'quote','CG','cg.png',32,48,1),(10,7,12,20,'inline','inline','inline.png',32,48,1),(11,7,NULL,NULL,'','portrait','portrait.png',32,48,1)")
            old.execSQL("INSERT INTO chapter_stage_marks (bookId,chapterIndex,sourceRevision,status,marksJson,cgIllustrationId,updatedAt) VALUES (7,11,'r4','DONE','{}',9,1)")
            old.execSQL("INSERT INTO stage_art_assets (bookId,kind,name,illustrationId,prompt,createdAt) VALUES (7,'SPRITE','hero',11,'portrait',1)")
            old.execSQL("INSERT INTO novel_workbench_tasks (id,bookId,chapterIndex,kind,assetKey,label,prompt,sourceText,charOffset,scopeEnd,sourceRevision,status,recipeJson,candidateJson,illustrationId,channelName,error,createdAt,updatedAt) VALUES ('review',7,11,'CG','11','scene','prompt','quote',100,500,'r4','REVIEW','recipe','candidate',NULL,'channel','',1,2),('paused',7,12,'CG','12','scene','prompt','quote',20,500,'r4','PAUSED','','',NULL,'','',1,2)")
            old.version = 41
        }
        val db = open()
        try {
            assertEquals(29, db.bookDao().getBook(7)!!.lastReadChapterIndex)
            assertNull("Old shared progress must not be guessed as VN progress", db.workbenchRefinementDao().vnProgress(7))
            val task = db.novelWorkbenchDao().task("review")!!
            assertEquals("candidate", task.candidateJson)
            assertEquals("recipe", task.recipeJson)
            assertEquals("legacy:7", task.batchId)
            assertEquals("", task.requestSnapshotJson)
            assertTrue(db.workbenchRefinementDao().paused(7) == true)
            val uses = db.workbenchRefinementDao().uses(7)
            assertEquals(setOf("CG", "INLINE", "SPRITE"), uses.map { it.purpose }.toSet())
            assertEquals(1, uses.count { it.illustrationId == 9L })
            assertNull(uses.single { it.purpose == "SPRITE" }.chapterIndex)
            assertNull(db.workbenchRefinementDao().preference(7, "BOOK"))
            db.workbenchRefinementDao().saveVn(com.mozhi.reader.core.database.entity.VnReadingProgressEntity(7,11,100,"anchor","r4",2,3))
        } finally { db.close() }
        val reopened = open()
        try { assertEquals(11, reopened.workbenchRefinementDao().vnProgress(7)!!.chapterIndex) }
        finally { reopened.close() }
    }

    @Test fun room42UpgradeKeepsPromptRecipeReferencesAndProgressWhileNamesPersist() = runBlocking {
        val relative = "schemas/com.mozhi.reader.core.database.MoReadDatabase/42.json"
        val schema = Json.parseToJsonElement(listOf(File(relative), File("app/$relative")).first { it.isFile }.readText())
            .jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("workbench.db"), null).use { old ->
            schema.getValue("entities").jsonArray.forEach { item ->
                val entity = item.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                old.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index ->
                    old.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL("INSERT INTO books (id,title,author,epubPath,sourceType,importedAt,totalChapters,lastReadChapterIndex,lastReadCharOffset,lastReadAt,textVersion,tags,metadataEdited,maxReachedChapterIndex,maxReachedCharOffset) VALUES (7,'Book','','','TXT',1,40,29,880,99,4,'',0,30,123)")
            old.execSQL("INSERT INTO illustrations (id,bookId,chapterIndex,charOffset,sourceText,prompt,imagePath,pixelWidth,pixelHeight,createdAt,recipeJson) VALUES (9,7,11,100,'quote','long English prompt','cg.png',32,48,1,'original recipe')")
            old.execSQL("INSERT INTO illustration_uses (bookId,useKey,illustrationId,chapterIndex,charOffset,anchorJson,purpose,characterKey,current,updatedAt) VALUES (7,'CG:11',9,11,100,'anchor','CG','',1,2)")
            old.version = 42
        }
        val db = open()
        try {
            val image = db.illustrationDao().get(9)!!
            assertEquals("", image.displayName)
            assertEquals("long English prompt", image.prompt)
            assertEquals("original recipe", image.recipeJson)
            assertEquals(29, db.bookDao().getBook(7)!!.lastReadChapterIndex)
            assertEquals(9L, db.workbenchRefinementDao().uses(7).single().illustrationId)
            assertNull(db.workbenchRefinementDao().vnProgress(7))
            db.illustrationDao().rename(9, 7, "Bedroom")
        } finally { db.close() }
        val reopened = open()
        try {
            assertEquals("Bedroom", reopened.illustrationDao().get(9)!!.displayName)
            assertEquals("long English prompt", reopened.illustrationDao().get(9)!!.prompt)
            assertEquals("original recipe", reopened.illustrationDao().get(9)!!.recipeJson)
            assertEquals(1, reopened.workbenchRefinementDao().uses(7).size)
        } finally { reopened.close() }
    }

}
