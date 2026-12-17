package com.mozhi.reader.core.illustrationv2

import com.mozhi.reader.ai.illustrationv2.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NaiSessionStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun concurrentUpdatesDoNotLoseSessionsAndWritesLeaveNoTempFile() = runBlocking {
        val file = File(temporary.newFolder(), "sessions.json")
        (1..12).map { async {
            IllustrationSessionRepository(GenerationSessionStore(file)).create(sessionInput(), listOf(listOf("one")))
        } }.awaitAll()
        assertEquals(12, GenerationSessionStore(file).load().sessions.size)
        assertFalse(File("${file.absolutePath}.tmp").exists())
        assertTrue(file.readText().contains("schemaVersion"))
    }

    @Test fun damageRecoveryIsPersistentAndBlocksRunnableSnapshots() = runBlocking {
        val folder = temporary.newFolder()
        val fixture = com.mozhi.reader.ai.illustrationv2.SessionFixture(folder)
        val session = fixture.create()
        fixture.approve(session, session.shots.first())
        fixture.repository.update(session.id) { it.copy(status = SessionStatus.RUNNING) }
        File(folder, "sessions.json").writeText("broken")
        val recovered = fixture.repository.store.load()
        assertTrue(recovered.warnings.isNotEmpty())
        assertEquals(ShotStatus.UNKNOWN, recovered.sessions.first().shots.first().status)
        assertEquals(recovered.warnings, fixture.repository.store.load().warnings)
        assertEquals(1, folder.listFiles()!!.count { it.name.contains(".corrupt-") })
        assertTrue(runCatching { fixture.service.generateApproved(session.id, listOf(session.shots.first().id)) }.isFailure)
        assertTrue(fixture.gateway.sends.isEmpty())
    }

    @Test fun unsupportedSchemaIsPreservedAndMissingAssetBlocksRecovery() = runBlocking {
        val file = File(temporary.newFolder(), "sessions.json")
        file.writeText("""{"schemaVersion":99,"sessions":[]}""")
        assertTrue(runCatching { GenerationSessionStore(file).load() }.isFailure)
        assertTrue(file.readText().contains("99"))
        val fixture = com.mozhi.reader.ai.illustrationv2.SessionFixture(temporary.newFolder())
        val session = fixture.create()
        fixture.approve(session, session.shots.first())
        fixture.service.generateApproved(session.id, listOf(session.shots.first().id))
        File(fixture.repository.get(session.id).shots.first().activeVersion().asset!!.path).delete()
        fixture.service.recover()
        assertEquals(ShotStatus.UNKNOWN, fixture.repository.get(session.id).shots.first().status)
        assertEquals(1, fixture.gateway.sends.size)
    }
}
