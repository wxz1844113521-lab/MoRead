package com.mozhi.reader.ai.audiobook

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.novel.NovelCastMark
import com.mozhi.reader.core.library.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AudiobookCastingPersistenceTest {
    @Test fun characterVoiceBindingReassignsOnlyMetadataAndKeepsRenderedAudio() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java).build()
        try {
            val dao = db.audiobookDao()
            val repo = AudiobookRepository(db, dao, db.ttsVoiceDao())
            val first = repo.addRole(AudiobookRoleEntity(bookId = 1, name = "旧人物名", kind = "CHARACTER", voiceId = "voice-a"))
            val second = repo.addRole(AudiobookRoleEntity(bookId = 1, name = "林玄言", kind = "CHARACTER", voiceId = "voice-b"))
            dao.upsertSegments(listOf(AudiobookSegmentEntity(bookId = 1, chapterIndex = 0, startCharOffset = 0, endCharOffset = 10, roleId = first.id, audioPath = "kept.wav", audioMillis = 600)))
            repo.bindRoleToCharacter(1, first.id, "lin-key")
            repo.bindRoleToCharacter(1, second.id, "lin-key")

            assertNull(repo.getRoles(1).first { it.id == first.id }.characterKey)
            assertEquals("lin-key", repo.getRoles(1).first { it.id == second.id }.characterKey)
            assertEquals("kept.wav", repo.getSegments(1, 0).single().audioPath)
            assertEquals(600, repo.getSegments(1, 0).single().audioMillis)
            try {
                repo.bindRoleToCharacter(2, first.id, "other-book-key")
                fail("cross-book role binding should be rejected")
            } catch (_: IllegalArgumentException) { }
        } finally { db.close() }
    }

    @Test fun novelMergeMapsVoiceEngineAndDeduplicatesAliasesWithoutOverwritingCasting() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java).build()
        try {
            val dao = db.audiobookDao()
            val repo = AudiobookRepository(db, dao, db.ttsVoiceDao())
            val manual = repo.addRole(AudiobookRoleEntity(
                bookId = 1, name = "林晚", aliases = "晚晚", kind = "CHARACTER",
                voiceId = "manual", engine = "SYSTEM", source = "USER"
            ))
            val added = repo.mergeMissingRoles(
                1,
                listOf(
                    NovelCastMark("小林", "晚晚", "girl", "black hair", "coat", "", "", "GEMINI:voice_1"),
                    NovelCastMark("林舟", "舟舟", "boy", "short hair", "coat", "", "", "SYSTEM:local-1"),
                    NovelCastMark("无名", "", "other", "", "", "", "", "")
                )
            )
            assertEquals(1, added.size)
            val roles = repo.getRoles(1)
            assertEquals(2, roles.size)
            assertEquals("manual", roles.first { it.id == manual.id }.voiceId)
            assertEquals("SYSTEM", roles.first { it.id == manual.id }.engine)
            val newRole = roles.first { it.id == added.single() }
            assertEquals("林舟", newRole.name)
            assertEquals("MALE", newRole.gender)
            assertEquals("SYSTEM", newRole.engine)
            assertEquals("local-1", newRole.voiceId)
            assertEquals("AI", newRole.source)
            assertTrue(repo.mergeMissingRoles(1, listOf(
                NovelCastMark("舟舟", "", "boy", "short hair", "coat", "", "", "GEMINI:voice_2")
            )).isEmpty())
            assertEquals(2, repo.getRoles(1).size)
        } finally { db.close() }
    }

    @Test fun dossierSyncReplacesLowQualityNameButKeepsCastingAndAudio() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java).build()
        try {
            val dao = db.audiobookDao()
            val repo = AudiobookRepository(db, dao, db.ttsVoiceDao())
            val roleId = dao.upsertRoles(listOf(AudiobookRoleEntity(
                bookId = 1,
                name = "LinYanm",
                aliases = "LinYanm",
                kind = "CHARACTER",
                gender = "FEMALE",
                engine = "AI",
                voiceId = "manual-voice",
                color = "#123456",
                sortOrder = 3,
                source = "AI"
            ))).single()
            val role = repo.getRoles(1).first { it.id == roleId }
            dao.upsertSegments(listOf(AudiobookSegmentEntity(
                bookId = 1,
                chapterIndex = 0,
                startCharOffset = 0,
                endCharOffset = 8,
                roleId = role.id,
                audioPath = "kept.wav",
                audioMillis = 900
            )))

            repo.replaceRoles(
                1,
                listOf(AudiobookRoleEntity(
                    bookId = 1,
                    name = "林砚明",
                    aliases = "林砚,阿明",
                    kind = "CHARACTER",
                    gender = "MALE",
                    voiceId = "proposal-must-not-win",
                    color = "#FFFFFF",
                    sortOrder = 99
                )),
                overwriteUserMetadata = true
            )

            val updated = repo.getRoles(1).single()
            assertEquals(role.id, updated.id)
            assertEquals("林砚明", updated.name)
            assertEquals("林砚,阿明", updated.aliases)
            assertEquals("MALE", updated.gender)
            assertEquals("manual-voice", updated.voiceId)
            assertEquals("AI", updated.engine)
            assertEquals("#123456", updated.color)
            assertEquals(3, updated.sortOrder)
            assertEquals("AI", updated.source)
            assertEquals("kept.wav", repo.getSegments(1, 0).single().audioPath)
        } finally {
            db.close()
        }
    }

    @Test fun rediscoveryKeepsManualCastingStableIdsAndProducedScripts() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java).build()
        try {
            val dao = db.audiobookDao()
            val repo = AudiobookRepository(db, dao, db.ttsVoiceDao())
            val role = repo.addRole(AudiobookRoleEntity(bookId = 1, name = "苏晚", aliases = "晚晚", kind = "CHARACTER", voiceId = "manual"))
            dao.upsertSegments(listOf(AudiobookSegmentEntity(bookId = 1, chapterIndex = 0, startCharOffset = 0, endCharOffset = 8,
                roleId = role.id, audioPath = "existing.wav", audioMillis = 1200)))
            dao.upsertChapter(AudiobookChapterEntity(1, 0, "READY"))
            repo.replaceRoles(1, listOf(role.copy(id = 0, name = "晚晚", voiceId = "ai-proposed", source = "AI"),
                AudiobookRoleEntity(bookId = 1, name = "林舟", kind = "CHARACTER")))
            assertEquals(2, repo.getRoles(1).size)
            assertEquals("manual", repo.getRoles(1).first { it.id == role.id }.voiceId)
            assertEquals("existing.wav", repo.getSegments(1, 0).single().audioPath)
            assertEquals("READY", repo.getChapter(1, 0)?.state)
            repo.applyEnginePolicy(1, AudiobookEnginePolicy.ALL_SYSTEM)
            assertEquals("", repo.getRoles(1).first { it.id == role.id }.voiceId)
            assertNull(repo.getSegments(1, 0).single().audioPath)
            assertEquals("CONFIRMED", repo.getChapter(1, 0)?.state)
            assertEquals(role.id, repo.getSegments(1, 0).single().roleId)
        } finally { db.close() }
    }

    @Test fun authoritativeRosterPrunesDerivedCharactersButKeepsManualRolesAndCasting() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java).build()
        try {
            val dao = db.audiobookDao()
            val repo = AudiobookRepository(db, dao, db.ttsVoiceDao())
            val narrator = repo.addRole(AudiobookRoleEntity(
                bookId = 1, name = "旁白", kind = "NARRATOR", engine = "SYSTEM",
                voiceId = "narrator-voice", source = "USER"
            ))
            val manual = repo.addRole(AudiobookRoleEntity(
                bookId = 1, name = "旧角色", aliases = "阿明", kind = "CHARACTER",
                voiceId = "manual-voice", sortOrder = 1
            ))
            val stale = dao.upsertRoles(listOf(AudiobookRoleEntity(
                bookId = 1, name = "识别错的角色", kind = "CHARACTER", source = "AI", sortOrder = 2
            ))).single().let { repo.getRoles(1).first { role -> role.id == it } }

            repo.replaceRoles(
                bookId = 1,
                roles = listOf(
                    AudiobookRoleEntity(bookId = 1, name = "旁白", kind = "NARRATOR", sortOrder = 0),
                    AudiobookRoleEntity(
                        bookId = 1, name = "林砚明", aliases = "林砚,阿明",
                        kind = "CHARACTER", gender = "MALE", sortOrder = 1, source = "RULE"
                    )
                ),
                overwriteUserMetadata = true,
                pruneMissingCharacters = true
            )

            val roles = repo.getRoles(1)
            val synced = roles.first { it.kind == "CHARACTER" }
            assertEquals(manual.id, synced.id)
            assertEquals("林砚明", synced.name)
            assertEquals("manual-voice", synced.voiceId)
            assertEquals("USER", synced.source)
            assertEquals("narrator-voice", roles.first { it.kind == "NARRATOR" }.voiceId)
            assertTrue(roles.none { it.id == stale.id })
            assertEquals(narrator.id, roles.first { it.kind == "NARRATOR" }.id)
        } finally { db.close() }
    }

    @Test fun rosterOrderNeverRewritesManualRoleWhenDerivedRoleIsAvailable() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java).build()
        try {
            val dao = db.audiobookDao()
            val repo = AudiobookRepository(db, dao, db.ttsVoiceDao())
            val manual = repo.addRole(AudiobookRoleEntity(
                bookId = 1, name = "手动角色", kind = "CHARACTER", voiceId = "manual-voice", sortOrder = 1
            ))
            val derivedId = dao.upsertRoles(listOf(AudiobookRoleEntity(
                bookId = 1, name = "错误识别", kind = "CHARACTER", engine = "AI",
                voiceId = "derived-voice", sortOrder = 2, source = "AI"
            ))).single()

            repo.replaceRoles(
                bookId = 1,
                roles = listOf(AudiobookRoleEntity(
                    bookId = 1, name = "林砚明", kind = "CHARACTER", gender = "MALE", sortOrder = 1
                )),
                overwriteUserMetadata = true,
                pruneMissingCharacters = true
            )

            val roles = repo.getRoles(1)
            val manualAfter = roles.first { it.id == manual.id }
            assertEquals("手动角色", manualAfter.name)
            assertEquals("manual-voice", manualAfter.voiceId)
            assertEquals("USER", manualAfter.source)
            assertEquals(derivedId, roles.first { it.name == "林砚明" }.id)
        } finally { db.close() }
    }
}
