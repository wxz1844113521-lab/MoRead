package com.mozhi.reader.core.illustrationv2

import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.illustrationv2.sessionInput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GenerationSessionPrunerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun prunerDropsOldAndOverflowCompletedSessionsButAlwaysKeepsUnfinishedOnes() {
        val now = 100L * 24 * 60 * 60 * 1000L
        val oldTime = now - (GenerationSessionPruner.DEFAULT_COMPLETED_MAX_AGE_MS + 1000L)

        val oldComplete = completeSession("old-complete", oldTime)
        val recentComplete1 = completeSession("recent-1", now - 5_000L)
        val recentComplete2 = completeSession("recent-2", now - 3_000L)
        val recentComplete3 = completeSession("recent-3", now - 1_000L)
        val activeOld = activeSession("active-old", oldTime, SessionStatus.PAUSED, ShotStatus.FAILED)
        val unknownOld = activeSession("unknown-old", oldTime, SessionStatus.INTERRUPTED, ShotStatus.UNKNOWN)

        assertTrue(GenerationSessionPruner.isFullyAdoptedComplete(oldComplete))
        assertFalse(GenerationSessionPruner.isFullyAdoptedComplete(activeOld))
        assertFalse(GenerationSessionPruner.isFullyAdoptedComplete(unknownOld))

        val pruned = GenerationSessionPruner.prune(
            sessions = listOf(oldComplete, recentComplete1, recentComplete2, recentComplete3, activeOld, unknownOld),
            now = now,
            maxSessions = 4,
            completedMaxAgeMs = GenerationSessionPruner.DEFAULT_COMPLETED_MAX_AGE_MS
        )
        val ids = pruned.map { it.id }.toSet()
        assertFalse("old-complete" in ids)
        assertFalse("recent-1" in ids) // oldest complete trimmed for maxSessions=4
        assertTrue(setOf("recent-2", "recent-3", "active-old", "unknown-old").all { it in ids })
    }

    @Test fun storeSkipsRedundantBackupJsonDecodeOnSequentialWrites() = runBlocking {
        val file = File(temporary.newFolder(), "sessions.json")
        val now = System.currentTimeMillis()
        val store = GenerationSessionStore(file, maxSessions = 5)
        store.update { listOf(completeSession("c1", now - 3000L)) }
        store.update { it + completeSession("c2", now - 2000L) }
        store.update { it + completeSession("c3", now - 1000L) }
        assertEquals(0, store.backupDecodeCountForTest)
        assertEquals(3, store.load().sessions.size)
    }

    private fun completeSession(id: String, updatedAt: Long): GenerationSession {
        val input = sessionInput()
        val frozen = FrozenPrompt(
            recipe = input.recipe,
            positive = "scene",
            negative = "text",
            character = emptyList(),
            loreFingerprint = "lore-v1",
            configFingerprint = "config-v1",
            bodyHash = "body-v1",
            fingerprint = "fp-$id",
            approvedInputFingerprint = "fp"
        )
        return GenerationSession(
            id = id,
            input = input,
            status = SessionStatus.COMPLETE,
            updatedAt = updatedAt,
            shots = listOf(
                PlannedShot(
                    id = "sh-$id",
                    order = 0,
                    passageIds = listOf("one"),
                    summary = "scene",
                    status = ShotStatus.ADOPTED,
                    activeVersionId = "v1",
                    adoptedVersionId = "v1",
                    versions = listOf(ShotVersion(id = "v1", frozenPrompt = frozen, status = ShotStatus.ADOPTED, createdAt = updatedAt))
                )
            )
        )
    }

    private fun activeSession(id: String, updatedAt: Long, sessionStatus: SessionStatus, shotStatus: ShotStatus) =
        GenerationSession(
            id = id,
            input = sessionInput(),
            status = sessionStatus,
            updatedAt = updatedAt,
            shots = listOf(
                PlannedShot(
                    id = "sh-$id",
                    order = 0,
                    passageIds = listOf("one"),
                    summary = "scene",
                    status = shotStatus
                )
            )
        )
}
