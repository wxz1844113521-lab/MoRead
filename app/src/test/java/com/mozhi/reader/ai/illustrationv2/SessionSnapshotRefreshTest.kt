package com.mozhi.reader.ai.illustrationv2

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SessionSnapshotRefreshTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun refreshSnapshotPreservesAdoptedShotAndResetsStaleShots() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val adoptedShot = session.shots[0]
        val staleShot = session.shots[1]

        fixture.approve(session, adoptedShot)
        fixture.service.generateApproved(session.id, listOf(adoptedShot.id))
        val candidate = fixture.repository.get(session.id).shots.first { it.id == adoptedShot.id }.activeVersion()
        fixture.service.adopt(session.id, adoptedShot.id, candidate.id)
        val adoptedBefore = fixture.repository.get(session.id).shots.first { it.id == adoptedShot.id }
        assertEquals(ShotStatus.ADOPTED, adoptedBefore.status)

        fixture.approve(session, staleShot)
        fixture.gateway.failAfterSend = true
        fixture.service.generateApproved(session.id, listOf(staleShot.id))
        val unknownBefore = fixture.repository.get(session.id).shots.first { it.id == staleShot.id }
        assertEquals(ShotStatus.UNKNOWN, unknownBefore.activeVersion().status)

        val newSnapshot = fixture.live.copy(
            configFingerprint = "config-v2",
            recipe = fixture.live.recipe.copy(seed = 99)
        )
        val refreshed = fixture.service.refreshSessionSnapshot(session.id, newSnapshot)

        assertEquals(newSnapshot, refreshed.input)
        assertEquals(newSnapshot, fixture.repository.get(session.id).input)
        val adoptedAfter = fixture.repository.get(session.id).shots.first { it.id == adoptedShot.id }
        assertEquals(adoptedBefore, adoptedAfter)
        assertEquals(adoptedBefore.adoptedVersionId, adoptedAfter.adoptedVersionId)
        assertEquals(ShotStatus.ADOPTED, adoptedAfter.status)

        val staleAfter = fixture.repository.get(session.id).shots.first { it.id == staleShot.id }
        assertEquals(ShotStatus.UNANALYZED, staleAfter.status)
        assertNull(staleAfter.activeVersionId)
        assertEquals(unknownBefore.versions, staleAfter.versions)
        assertEquals(SessionStatus.READY, refreshed.status)
        assertTrue(fixture.repository.auditLog.entries().size >= 2)

        fixture.live = newSnapshot
        val preview = fixture.service.analyze(session.id, staleShot.id)
        assertEquals(ShotStatus.REVIEW, preview.shot.status)
        assertEquals(ShotStatus.ADOPTED, fixture.repository.get(session.id).shots.first { it.id == adoptedShot.id }.status)
    }

    @Test
    fun refreshSnapshotRejectsInvalidOrForeignSnapshotWithoutPersisting() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val original = fixture.repository.get(session.id)

        val foreign = fixture.live.copy(bookId = 999)
        val foreignError = runCatching { fixture.service.refreshSessionSnapshot(session.id, foreign) }.exceptionOrNull()
        assertTrue(foreignError is IllegalArgumentException)
        assertEquals(original.input, fixture.repository.get(session.id).input)

        val invalid = fixture.live.copy(configFingerprint = " ")
        val invalidError = runCatching { fixture.service.refreshSessionSnapshot(session.id, invalid) }.exceptionOrNull()
        assertTrue(invalidError is IllegalArgumentException)
        assertEquals(original, fixture.repository.get(session.id))
    }
}