package com.mozhi.reader.core.illustrationv2

import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.sessionInput
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IllustrationSessionRepositoryAuditTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun sessionCreateUpdateAndDeleteAreAuditedWithRemainingCounts() = runBlocking {
        val directory = temporary.newFolder()
        val repository = IllustrationSessionRepository(GenerationSessionStore(File(directory, "sessions.json")))
        val first = repository.create(sessionInput(), listOf(listOf("one")))
        val second = repository.create(sessionInput(), listOf(listOf("one")))

        val created = repository.auditLog.entries()
        assertEquals(2, created.count { it.action == IllustrationAuditLog.ACTION_OVERWRITE_STORE })
        assertEquals(1, created.first().remainingCount)
        assertEquals(2, created.last().remainingCount)

        repository.update(first.id) { it.copy(status = SessionStatus.READY) }
        val updated = repository.auditLog.entries().last()
        assertEquals(IllustrationAuditLog.ACTION_OVERWRITE_STORE, updated.action)
        assertEquals(first.id, updated.targetId)
        assertEquals("IllustrationSessionRepository.update", updated.sourceTag)
        assertEquals(2, updated.remainingCount)

        repository.delete(second.id)

        val deleted = repository.auditLog.entries().last()
        assertEquals(IllustrationAuditLog.ACTION_DELETE_SESSION, deleted.action)
        assertEquals(second.id, deleted.targetId)
        assertEquals("IllustrationSessionRepository.delete", deleted.sourceTag)
        assertEquals(1, deleted.remainingCount)
        assertEquals(1, repository.store.load().sessions.size)
        assertTrue(File(directory, "sessions-audit.jsonl").isFile)
        assertFalse(File(directory, "sessions-audit.jsonl.tmp").exists())
        assertFalse(File(directory, "sessions.json.tmp").exists())
    }
}