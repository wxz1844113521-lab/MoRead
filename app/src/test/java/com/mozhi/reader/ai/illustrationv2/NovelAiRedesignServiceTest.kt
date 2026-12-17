package com.mozhi.reader.ai.illustrationv2

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NovelAiRedesignServiceTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun splitProposalsMustCoverEverySelectedPassageExactlyOnce() {
        val input = sessionInput()
        val passages = input.passages
        val valid = parseSplitProposals(input, passages, """
            {"shots":[
              {"passageIds":["one"],"summary":" 雨停 ","framing":"close_up","characters":[]},
              {"passageIds":["two"],"summary":"她回头","framing":"unknown","characters":[]}
            ]}
        """.trimIndent())
        assertEquals(2, valid.size)
        assertEquals("雨停", valid[0].summary)
        assertEquals("close_up", valid[0].suggestedFraming)
        assertEquals("", valid[1].suggestedFraming)

        assertTrue(runCatching {
            parseSplitProposals(input, passages, """{"shots":[{"passageIds":["one"],"summary":"只覆盖一段","framing":"","characters":[]}]}""")
        }.isFailure)
        assertTrue(runCatching {
            parseSplitProposals(input, passages, """{"shots":[{"passageIds":["one","two"],"summary":"合并","framing":"","characters":[]},{"passageIds":["two"],"summary":"重复","framing":"","characters":[]}]}""")
        }.isFailure)
        assertTrue(runCatching {
            parseSplitProposals(input, passages, """{"shots":[{"passageIds":["one","two"],"summary":"x","framing":"","characters":["nobody"]}]}""")
        }.isFailure)
        val bareArray = parseSplitProposals(input, passages,
            "说明\n```json\n[{\"passageIds\":[\"one\"],\"summary\":\"a\"},{\"passageIds\":[\"two\"],\"summary\":\"b\"}]\n```")
        assertEquals(listOf("a", "b"), bareArray.map { it.summary })
    }

    @Test fun approveAllSkipsStaleShotsAndMultiCandidateAdoptionUsesSelectedIndex() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val first = session.shots.first()
        val second = session.shots.last()
        fixture.service.analyze(session.id, first.id)
        fixture.service.analyze(session.id, second.id)
        fixture.repository.update(session.id) { current -> current.copy(shots = current.shots.map { shot ->
            if (shot.id == second.id) shot.copy(versions = shot.versions.map { version ->
                if (version.id == shot.activeVersionId) version.copy(
                    frozenPrompt = version.frozenPrompt.copy(loreFingerprint = "stale-lore")
                ) else version
            }) else shot
        }) }
        val approved = fixture.service.approveAll(session.id)
        assertEquals(listOf(first.id), approved)
        val afterApprove = fixture.repository.get(session.id)
        assertEquals(ShotStatus.APPROVED, afterApprove.shots.first { it.id == first.id }.status)
        assertEquals(ShotStatus.REVIEW, afterApprove.shots.first { it.id == second.id }.status)

        fixture.service.generateApproved(session.id, listOf(first.id), candidatesPerShot = 2)
        val generated = fixture.repository.get(session.id).shots.first { it.id == first.id }
        assertEquals(ShotStatus.CANDIDATE, generated.status)
        val version = generated.activeVersion()
        assertEquals(2, version.candidates.size)
        assertEquals(0, version.selectedCandidateIndex)

        fixture.service.selectCandidate(session.id, first.id, version.id, 1)
        val result = fixture.service.adoptSelected(session.id, listOf(first.id))
        assertEquals(listOf(first.id), result.adopted)
        assertTrue(result.failed.isEmpty())
        val adoptedShot = fixture.repository.get(session.id).shots.first { it.id == first.id }
        assertEquals(version.id, adoptedShot.adoptedVersionId)
        assertEquals(1, adoptedShot.adoptedCandidateIndex)
        val adoptedVersion = adoptedShot.activeVersion()
        assertEquals(ShotStatus.ADOPTED, adoptedVersion.status)
        assertNotNull(adoptedVersion.candidateAssets()[1].assetId)
        assertTrue(File(adoptedVersion.candidateAssets()[1].path).exists())
        assertTrue(File(adoptedVersion.candidateAssets()[0].path).exists())
    }

    @Test fun staleLoreFingerprintBlocksGenerationUntilSnapshotIsRefreshedAndReviewedAgain() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val first = session.shots.first()
        fixture.approve(session, first)
        fixture.live = fixture.live.copy(lore = fixture.live.lore.copy(fingerprint = "lore-v2"))

        val stale = runCatching { fixture.service.generateApproved(session.id, listOf(first.id)) }.exceptionOrNull()
        assertNotNull(stale)
        assertEquals(ShotStatus.REVIEW, fixture.repository.get(session.id).shots.first { it.id == first.id }.status)
        assertTrue(fixture.gateway.sends.isEmpty())

        val refreshed = fixture.repository.replaceInput(session.id, fixture.live)
        assertEquals(ShotStatus.UNANALYZED, refreshed.shots.first { it.id == first.id }.status)
        assertNull(refreshed.shots.first { it.id == first.id }.activeVersionId)
        fixture.service.analyze(session.id, first.id)
        val analyzed = fixture.repository.get(session.id).shots.first { it.id == first.id }.activeVersion()
        fixture.service.approve(session.id, first.id, analyzed.frozenPrompt.fingerprint)
        fixture.service.generateApproved(session.id, listOf(first.id))
        assertEquals(listOf(first.id), fixture.gateway.sends)
    }
}
