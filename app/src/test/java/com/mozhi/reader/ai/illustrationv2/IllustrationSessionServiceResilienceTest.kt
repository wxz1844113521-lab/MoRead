package com.mozhi.reader.ai.illustrationv2

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Batch approval skips over-budget drafts; approved generation cools down only between real requests. */
class IllustrationSessionServiceResilienceTest {
    @get:Rule val temporary = TemporaryFolder()

    private suspend fun markDraft(fixture: SessionFixture, sessionId: String, shotId: String) {
        fixture.repository.update(sessionId) { session ->
            session.copy(shots = session.shots.map { shot ->
                if (shot.id != shotId) shot else {
                    val active = shot.activeVersion()
                    shot.replaceVersion(active.copy(frozenPrompt = active.frozenPrompt.copy(draft = true)))
                }
            })
        }
    }

    @Test fun approveAllSkipsDraftShotsAndKeepsThemEditableInReview() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val first = session.shots.first()
        val second = session.shots.last()
        fixture.service.analyze(session.id, first.id)
        fixture.service.analyze(session.id, second.id)
        markDraft(fixture, session.id, second.id)

        val approved = fixture.service.approveAll(session.id)

        assertEquals(listOf(first.id), approved)
        val after = fixture.repository.get(session.id)
        assertEquals(ShotStatus.APPROVED, after.shots.first { it.id == first.id }.status)
        val draftShot = after.shots.first { it.id == second.id }
        assertEquals(ShotStatus.REVIEW, draftShot.status)
        assertTrue(draftShot.activeVersion().frozenPrompt.draft)

        val edited = fixture.service.editPrompt(session.id, second.id, "white dress girl, night", "text", emptyList())
        assertFalse(edited.frozenPrompt!!.draft)
        fixture.service.approve(session.id, second.id, edited.frozenPrompt!!.fingerprint)
        assertEquals(ShotStatus.APPROVED, fixture.repository.get(session.id).shots.first { it.id == second.id }.status)
    }

    @Test fun approveAllReportsClearMessageWhenEveryMatchingShotIsDraft() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        session.shots.forEach { shot ->
            fixture.service.analyze(session.id, shot.id)
            markDraft(fixture, session.id, shot.id)
        }

        val error = runCatching { fixture.service.approveAll(session.id) }.exceptionOrNull()

        assertEquals("当前镜头均为超预算草稿，请先编辑缩短提示词后再审核。", error?.message)
        val after = fixture.repository.get(session.id)
        assertTrue(after.shots.all { it.status == ShotStatus.REVIEW && it.activeVersion().frozenPrompt.draft })
    }

    @Test fun approveAllKeepsNoCandidatesMessageWhenNothingIsUnderReview() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val error = runCatching { fixture.service.approveAll(session.id) }.exceptionOrNull()
        assertEquals("没有可批量通过的镜头。", error?.message)
    }

    @Test fun generateApprovedCoolsDownOnlyBetweenSentShotsWithPendingFollowers() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        session.shots.forEach { fixture.approve(session, it) }
        val loaded = fixture.repository.get(session.id)
        val offsets = loaded.input.passages.associate { it.id to it.startOffset }
        val orderedByOffset = loaded.shots.sortedWith(
            compareBy<PlannedShot> { shot -> shot.passageIds.minOfOrNull { offsets[it] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE }
                .thenBy { it.order }
        ).map { it.id }
        val waits = mutableListOf<Long>()

        fixture.service.generateApproved(
            session.id,
            orderedByOffset.reversed(),
            interShotCooldownMillis = 1_200L,
            interShotCooldown = { waits += it }
        )

        assertEquals(listOf(1_200L), waits)
        assertEquals(orderedByOffset, fixture.gateway.sends)
        assertEquals(SessionStatus.COMPLETE, fixture.repository.get(session.id).status)
    }

    @Test fun generateApprovedNeverWaitsForTheLastShotOrZeroCooldown() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val first = session.shots.first()
        val second = session.shots.last()
        fixture.approve(session, first)
        val singleWaits = mutableListOf<Long>()
        fixture.service.generateApproved(
            session.id,
            listOf(first.id),
            interShotCooldownMillis = 1_200L,
            interShotCooldown = { singleWaits += it }
        )
        assertTrue(singleWaits.isEmpty())

        val secondFixture = SessionFixture(temporary.newFolder())
        val secondSession = secondFixture.create()
        secondSession.shots.forEach { secondFixture.approve(secondSession, it) }
        val zeroWaits = mutableListOf<Long>()
        secondFixture.service.generateApproved(
            secondSession.id,
            secondSession.shots.map { it.id },
            interShotCooldown = { zeroWaits += it }
        )
        val loadedSecond = secondFixture.repository.get(secondSession.id)
        val secondOffsets = loadedSecond.input.passages.associate { it.id to it.startOffset }
        val expectedSecondOrder = loadedSecond.shots.sortedWith(
            compareBy<PlannedShot> { shot -> shot.passageIds.minOfOrNull { secondOffsets[it] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE }
                .thenBy { it.order }
        ).map { it.id }
        assertTrue(zeroWaits.isEmpty())
        assertEquals(expectedSecondOrder, secondFixture.gateway.sends)
        assertTrue(second.id.isNotBlank())
    }

    @Test fun generateApprovedSkipsCooldownWhenTheFollowingShotIsAlreadyCached() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val first = session.shots.first()
        val second = session.shots.last()
        fixture.service.analyze(session.id, first.id)
        fixture.service.analyze(session.id, second.id)
        val firstPrompt = fixture.repository.get(session.id).shots.first { it.id == first.id }.activeVersion().frozenPrompt
        val secondPrompt = fixture.repository.get(session.id).shots.first { it.id == second.id }.activeVersion().frozenPrompt
        fixture.service.approve(session.id, first.id, firstPrompt.fingerprint)
        fixture.service.approve(session.id, second.id, secondPrompt.fingerprint)
        val cached = SessionAsset(
            File(temporary.root, "cached.png").apply { writeText("cached") }.absolutePath,
            recipeJson = "{}",
            createdAt = 1
        )
        fixture.repository.update(session.id) { current ->
            current.copy(shots = current.shots.map { shot ->
                if (shot.id != second.id) shot else {
                    val active = shot.activeVersion()
                    shot.replaceVersion(active.copy(candidates = listOf(cached), asset = cached))
                }
            })
        }
        val waits = mutableListOf<Long>()

        fixture.service.generateApproved(
            session.id,
            listOf(first.id, second.id),
            interShotCooldownMillis = 900L,
            interShotCooldown = { waits += it }
        )

        assertTrue(waits.isEmpty())
        assertEquals(listOf(first.id), fixture.gateway.sends)
        val after = fixture.repository.get(session.id)
        assertTrue(after.shots.all { it.status == ShotStatus.CANDIDATE })
    }

    @Test fun generateApprovedStillCoolsDownAfterAFailedRequestThatWasActuallySent() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val shots = session.shots
        shots.forEach { fixture.approve(session, it) }
        val offsets = session.input.passages.associate { it.id to it.startOffset }
        val orderedShots = shots.sortedWith(
            compareBy<PlannedShot> { shot -> shot.passageIds.minOfOrNull { offsets[it] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE }
                .thenBy { it.order }
        )
        val first = orderedShots.first()
        val second = orderedShots.last()
        fixture.gateway.sending = { if (it == first.id) error("relay HTTP 503") }
        val waits = mutableListOf<Long>()

        fixture.service.generateApproved(
            session.id,
            shots.map { it.id },
            continueOnShotFailure = true,
            interShotCooldownMillis = 500L,
            interShotCooldown = { waits += it }
        )

        assertEquals(listOf(500L), waits)
        val after = fixture.repository.get(session.id)
        assertEquals(ShotStatus.UNKNOWN, after.shots.first { it.id == first.id }.status)
        assertEquals(ShotStatus.CANDIDATE, after.shots.first { it.id == second.id }.status)
        assertEquals(listOf(first.id, second.id), fixture.gateway.sends)
    }

    @Test fun generateApprovedDispatchesByStartOffsetAscendingAndRunsConcurrentlyWhenEnabled() = runBlocking {
        val dir = temporary.newFolder()
        val fixture = SessionFixture(dir)
        val input = fixture.live.copy(
            passages = listOf(
                SelectedPassage("one", 2, 10, 13, "雨停了", "a1"),
                SelectedPassage("two", 2, 20, 23, "风起了", "a2"),
                SelectedPassage("three", 2, 30, 33, "灯亮了", "a3")
            )
        )
        fixture.live = input
        val session = fixture.repository.create(input, listOf(listOf("three"), listOf("two"), listOf("one")))
        session.shots.forEach { fixture.approve(session, it) }
        val byPassage = fixture.repository.get(session.id).shots.associateBy { it.passageIds.single() }
        val expectedOrder = listOf(byPassage.getValue("one").id, byPassage.getValue("two").id, byPassage.getValue("three").id)
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val allThree = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val started = CopyOnWriteArrayList<String>()
        fixture.gateway.sending = { id ->
            started += id
            val current = active.incrementAndGet()
            peak.accumulateAndGet(current, ::maxOf)
            if (current == 3) allThree.complete(Unit)
            release.await()
            active.decrementAndGet()
        }
        val job = async {
            fixture.service.generateApproved(
                session.id,
                listOf(expectedOrder[2], expectedOrder[0], expectedOrder[1]),
                concurrency = 3
            )
        }
        withTimeout(3_000) { allThree.await() }
        assertEquals(3, peak.get())
        assertEquals(expectedOrder, started.toList())
        release.complete(Unit)
        job.await()
        assertEquals(SessionStatus.COMPLETE, fixture.repository.get(session.id).status)
    }
}