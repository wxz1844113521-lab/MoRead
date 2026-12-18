package com.mozhi.reader.ai.illustrationv2

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NaiSessionRunnerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun manualOrderPreviewSerialCandidateAndAdoptionVersions() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        assertEquals(listOf(listOf("two"), listOf("one")), session.shots.map { it.passageIds })
        assertNull(fixture.service.preview(session.id, session.shots.first().id).frozenPrompt)
        session.shots.forEach { fixture.approve(session, it) }
        repeat(3) { fixture.service.preview(session.id, session.shots.first().id) }
        assertEquals(2, fixture.gateway.analyses)
        fixture.service.generateApproved(session.id, session.shots.reversed().map { it.id })
        assertEquals(session.shots.map { it.id }, fixture.gateway.sends)
        assertTrue(fixture.repository.get(session.id).shots.all { it.status == ShotStatus.CANDIDATE })
        assertTrue(runCatching { fixture.service.generateApproved(session.id, session.shots.map { it.id }) }.isFailure)
        assertEquals(2, fixture.gateway.sends.size)
        val shot = fixture.repository.get(session.id).shots.first()
        val candidate = shot.activeVersion()
        val first = fixture.service.adopt(session.id, shot.id, candidate.id)
        assertFalse(File(candidate.asset!!.path).exists())
        assertTrue(File(first.path).exists())
        assertEquals(first, fixture.service.adopt(session.id, shot.id, candidate.id))
        val redraw = fixture.service.redraw(session.id, shot.id, fixture.live)
        fixture.service.approve(session.id, shot.id, redraw.frozenPrompt!!.fingerprint)
        fixture.service.generateApproved(session.id, listOf(shot.id))
        val next = fixture.repository.get(session.id).shots.first().activeVersion()
        fixture.service.adopt(session.id, shot.id, next.id)
        assertEquals(first.assetId, fixture.gateway.lastReplacement)
        assertTrue(fixture.repository.get(session.id).shots.first().versions.all { File(it.asset!!.path).exists() })
        assertEquals(2, fixture.gateway.adoptionCount)
    }

    @Test fun snapshotChangeInvalidatesApprovalAndPromptEditingIsLocal() = runBlocking {
        val changes: List<(GenerationSessionInput) -> GenerationSessionInput> = listOf(
            { it.copy(bodyHash = "changed") }, { it.copy(configFingerprint = "changed") },
            { it.copy(lore = it.lore.copy(fingerprint = "changed")) },
            { it.copy(director = it.director.copy(prefill = "changed")) },
            { it.copy(authorizedEndOffsets = mapOf(2 to 32)) },
            { it.copy(characterSnapshot = listOf(CharacterSnapshot("a", "人物", "黑发", "红衣", 2, 20))) })
        changes.forEach { change ->
            val fixture = SessionFixture(temporary.newFolder())
            val session = fixture.create()
            fixture.approve(session, session.shots.first())
            fixture.live = change(fixture.live)
            assertTrue(runCatching { fixture.service.generateApproved(session.id, listOf(session.shots.first().id)) }.isFailure)
            assertEquals(ShotStatus.REVIEW, fixture.repository.get(session.id).shots.first().status)
            assertTrue(fixture.gateway.sends.isEmpty())
        }
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val old = fixture.service.analyze(session.id, session.shots.first().id).frozenPrompt!!
        val edited = fixture.service.editPrompt(session.id, session.shots.first().id, "garden, sunset", "text", emptyList())
        assertNotEquals(old.fingerprint, edited.frozenPrompt!!.fingerprint)
        assertEquals(1, fixture.gateway.analyses)
        assertTrue(runCatching { fixture.service.approve(session.id, session.shots.first().id, old.fingerprint) }.isFailure)
    }

    @Test fun pauseBeforeOrDuringRequestNeverStartsLaterItems() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        session.shots.forEach { fixture.approve(session, it) }
        fixture.gateway.preparing = { fixture.service.pause(session.id) }
        fixture.service.generateApproved(session.id, session.shots.map { it.id })
        assertTrue(fixture.gateway.sends.isEmpty())
        assertTrue(fixture.repository.get(session.id).shots.all { it.status == ShotStatus.PAUSED })

        val next = SessionFixture(temporary.newFolder())
        val nextSession = next.create()
        nextSession.shots.forEach { next.approve(nextSession, it) }
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        next.gateway.preparing = {}
        next.gateway.sending = { started.complete(Unit); finish.await() }
        val runner = async { next.service.generateApproved(nextSession.id, nextSession.shots.map { it.id }) }
        started.await()
        next.service.pause(nextSession.id)
        finish.complete(Unit)
        runner.await()
        val paused = next.repository.get(nextSession.id)
        assertEquals(ShotStatus.CANDIDATE, paused.shots[0].status)
        assertEquals(ShotStatus.PAUSED, paused.shots[1].status)
        assertEquals(1, next.gateway.sends.size)
        next.gateway.sending = {}
        next.service.generateApproved(nextSession.id, listOf(nextSession.shots[1].id))
        assertEquals(nextSession.shots.map { it.id }, next.gateway.sends)
    }

    @Test fun explicitResumeGeneratesPausedAndPreviouslyApprovedShotsExactlyOnce() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        session.shots.forEach { fixture.approve(session, it) }
        fixture.gateway.preparing = { fixture.service.pause(session.id) }
        fixture.service.generateApproved(session.id, listOf(session.shots.first().id))
        val paused = fixture.repository.get(session.id)
        assertEquals(SessionStatus.PAUSED, paused.status)
        assertEquals(listOf(ShotStatus.PAUSED, ShotStatus.APPROVED), paused.shots.map { it.status })
        assertTrue(fixture.gateway.sends.isEmpty())
        fixture.gateway.preparing = {}
        fixture.service.generateApproved(session.id, session.shots.reversed().map { it.id })
        assertEquals(session.shots.map { it.id }, fixture.gateway.sends)
        assertTrue(fixture.repository.get(session.id).shots.all { it.status == ShotStatus.CANDIDATE })
        assertTrue(runCatching { fixture.service.generateApproved(session.id, session.shots.map { it.id }) }.isFailure)
        assertEquals(2, fixture.gateway.sends.size)
    }

    @Test fun explicitMixedResumeStillRejectsChangedInputsWithoutSending() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        session.shots.forEach { fixture.approve(session, it) }
        fixture.gateway.preparing = { fixture.service.pause(session.id) }
        fixture.service.generateApproved(session.id, listOf(session.shots.first().id))
        fixture.gateway.preparing = {}
        fixture.live = fixture.live.copy(configFingerprint = "changed-after-pause")
        assertTrue(runCatching { fixture.service.generateApproved(session.id, session.shots.map { it.id }) }.isFailure)
        assertTrue(fixture.gateway.sends.isEmpty())
        assertTrue(fixture.repository.get(session.id).shots.all { it.status == ShotStatus.REVIEW })
    }

    @Test fun sentUnknownCanBeRetriedAsNewVersionWithoutChangingUnknownHistory() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val shot = session.shots.first()
        fixture.approve(session, shot)
        fixture.gateway.failAfterSend = true
        fixture.service.generateApproved(session.id, listOf(shot.id))
        fixture.service.recover()
        val unknown = fixture.repository.get(session.id).shots.first().activeVersion()
        assertEquals(ShotStatus.UNKNOWN, unknown.status)
        val review = fixture.service.retryUnknownAsNewVersion(session.id, shot.id, fixture.live)
        assertEquals(2, review.shot.versions.size)
        assertEquals(ShotStatus.REVIEW, review.shot.status)
        assertEquals(ShotStatus.UNKNOWN, review.shot.versions.first { it.id == unknown.id }.status)
        assertEquals(unknown.asset, review.shot.versions.first { it.id == unknown.id }.asset)
        assertNotEquals(unknown.id, review.shot.activeVersionId)
        assertEquals(1, fixture.gateway.sends.size)
    }

    @Test fun recoveryDistinguishesQueuedFromRequestingAndAdoptionInterruption() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        session.shots.forEach { fixture.approve(session, it) }
        fixture.repository.update(session.id) { current -> current.copy(status = SessionStatus.RUNNING,
            shots = current.shots.mapIndexed { index, shot -> shot.replaceVersion(shot.activeVersion().copy(
                status = if (index == 0) ShotStatus.REQUESTING else ShotStatus.QUEUED)) }) }
        fixture.service.recover()
        assertEquals(listOf(ShotStatus.UNKNOWN, ShotStatus.PAUSED), fixture.repository.get(session.id).shots.map { it.status })
        fixture.service.generateApproved(session.id, listOf(session.shots[1].id))
        assertEquals(listOf(session.shots[1].id), fixture.gateway.sends)

        val other = SessionFixture(temporary.newFolder())
        val fresh = other.create()
        other.approve(fresh, fresh.shots.first())
        other.service.generateApproved(fresh.id, listOf(fresh.shots.first().id))
        val version = other.repository.get(fresh.id).shots.first().activeVersion()
        other.gateway.adoptionFailure = true
        assertTrue(runCatching { other.service.adopt(fresh.id, fresh.shots.first().id, version.id) }.isFailure)
        assertTrue(runCatching { other.service.adopt(fresh.id, fresh.shots.first().id, version.id) }.isFailure)
        other.service.recover()
        assertEquals(ShotStatus.UNKNOWN, other.repository.get(fresh.id).shots.first().status)
        assertEquals(1, other.gateway.adoptionCount)
    }

    @Test fun cancellationKeepsSentUnknownAndPausesUnstartedShots() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        session.shots.forEach { fixture.approve(session, it) }
        val started = CompletableDeferred<Unit>()
        fixture.gateway.sending = { started.complete(Unit); CompletableDeferred<Unit>().await() }
        val runner = async { fixture.service.generateApproved(session.id, session.shots.map { it.id }) }
        started.await()
        runner.cancel()
        runner.join()
        val saved = fixture.repository.get(session.id)
        assertEquals(listOf(ShotStatus.UNKNOWN, ShotStatus.PAUSED), saved.shots.map { it.status })
        assertEquals(SessionStatus.INTERRUPTED, saved.status)
        assertEquals(1, fixture.gateway.sends.size)
    }

    @Test fun continueOnShotFailureMarksFailedOrUnknownAndKeepsGoing() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        session.shots.forEach { fixture.approve(session, it) }
        val failedShot = session.shots[0]
        val okShot = session.shots[1]
        fixture.gateway.failPreparingFor = setOf(failedShot.id)
        val ready = mutableListOf<String>()
        fixture.service.generateApproved(
            session.id, session.shots.map { it.id },
            continueOnShotFailure = true,
            onShotCandidateReady = { ready += it }
        )
        val saved = fixture.repository.get(session.id)
        assertEquals(ShotStatus.FAILED, saved.shots.first { it.id == failedShot.id }.status)
        assertEquals(ShotStatus.CANDIDATE, saved.shots.first { it.id == okShot.id }.status)
        assertEquals(listOf(okShot.id), ready)
        assertEquals(listOf(okShot.id), fixture.gateway.sends)
        assertEquals(SessionStatus.READY, saved.status)

        val sent = SessionFixture(temporary.newFolder())
        val sentSession = sent.create()
        sentSession.shots.forEach { sent.approve(sentSession, it) }
        val sentFail = sentSession.shots[0]
        sent.gateway.sending = { if (it == sentFail.id) error("transport interrupted") }
        sent.service.generateApproved(
            sentSession.id, sentSession.shots.map { it.id },
            continueOnShotFailure = true
        )
        val savedSent = sent.repository.get(sentSession.id)
        assertEquals(ShotStatus.UNKNOWN, savedSent.shots.first { it.id == sentFail.id }.status)
        assertEquals(ShotStatus.CANDIDATE, savedSent.shots[1].status)
        assertEquals(2, sent.gateway.sends.size)
        assertEquals(SessionStatus.READY, savedSent.status)

        val legacy = SessionFixture(temporary.newFolder())
        val legacySession = legacy.create()
        legacySession.shots.forEach { legacy.approve(legacySession, it) }
        legacy.gateway.failPreparingFor = setOf(legacySession.shots[0].id)
        legacy.service.generateApproved(legacySession.id, legacySession.shots.map { it.id })
        val savedLegacy = legacy.repository.get(legacySession.id)
        assertEquals(ShotStatus.FAILED, savedLegacy.shots[0].status)
        assertEquals(ShotStatus.PAUSED, savedLegacy.shots[1].status)
        assertEquals(SessionStatus.INTERRUPTED, savedLegacy.status)
        assertTrue(legacy.gateway.sends.isEmpty())
    }

    @Test fun perShotAdoptCallbackRunsWithoutExecutionMutexDeadlockAndCompletesSession() = runBlocking {
        withTimeout(5_000) {
            val fixture = SessionFixture(temporary.newFolder())
            val session = fixture.create()
            session.shots.forEach { fixture.approve(session, it) }
            val adopted = mutableListOf<String>()
            fixture.service.generateApproved(
                session.id, session.shots.map { it.id },
                continueOnShotFailure = true,
                onShotCandidateReady = { shotId ->
                    val result = fixture.service.adoptSelected(session.id, listOf(shotId))
                    assertTrue(result.failed.isEmpty())
                    adopted += shotId
                }
            )
            assertEquals(session.shots.map { it.id }, adopted)
            assertEquals(2, fixture.gateway.adoptionCount)
            val saved = fixture.repository.get(session.id)
            assertTrue(saved.shots.all { it.status == ShotStatus.ADOPTED })
            assertEquals(SessionStatus.COMPLETE, saved.status)
            assertTrue(saved.shots.all { File(it.activeVersion().asset!!.path).exists() })
        }
    }

    @Test fun oldSnapshotCandidateCannotBeAdoptedAndWrongFormalVersionCannotResolve() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val shot = session.shots.first()
        fixture.approve(session, shot)
        fixture.service.generateApproved(session.id, listOf(shot.id))
        val version = fixture.repository.get(session.id).shots.first().activeVersion()
        fixture.gateway.adoptionFailure = true
        assertTrue(runCatching { fixture.service.adopt(session.id, shot.id, version.id) }.isFailure)
        assertTrue(runCatching { fixture.service.resolvePendingAdoption(session.id, shot.id,
            version.asset!!.copy(assetId = 10, recipeJson = "wrong")) }.isFailure)
        fixture.repository.update(session.id) { it.copy(shots = it.shots.map { item -> item.copy(adoptionPendingVersionId = null) }) }
        fixture.live = fixture.live.copy(bodyHash = "new-body")
        fixture.repository.replaceInput(session.id, fixture.live)
        assertTrue(runCatching { fixture.service.adopt(session.id, shot.id, version.id) }.isFailure)
        assertEquals(1, fixture.gateway.adoptionCount)
    }
}
