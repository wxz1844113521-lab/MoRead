package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.media.ShotParser
import com.mozhi.reader.core.illustrationv2.host.parseSceneSelection
import java.io.File
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Wave1ParserAndResilienceTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun chapterScenePickerAndShotParserStripThinkingBlocksContainingJson() {
        val sceneReply = "<think>我先对比 [1, 2] 和 {\"paragraphs\":[1]} 的区别</think>\n{\"paragraphs\":[2]}"
        assertEquals(listOf(2), parseSceneSelection(sceneReply, limit = 2, fragmentCount = 3))

        val shotReply = """
            <reasoning>先思考 {"bad": true}</reasoning>
            ```json
            {"action":"walking in rain","setting":"street","cast":["hero"]}
            ```
        """.trimIndent()
        val shot = ShotParser.parse(shotReply, setOf("hero"))
        assertEquals("walking in rain", shot.action)
        assertEquals(listOf("hero"), shot.cast)
    }

    @Test
    fun explicitServerRejectionsBecomeFailedWhileTransportOrTimeoutStayUnknown() {
        val fixtureVersion = ShotVersion(
            id = "v1",
            frozenPrompt = sessionFrozen(),
            status = ShotStatus.REQUESTING,
            createdAt = 1L
        )
        listOf(
            AiClientException.Http(400, "bad"),
            AiClientException.Http(500, "server error"),
            AiClientException.Http(502, "bad gateway"),
            AiClientException.InvalidKey(401),
            AiClientException.RateLimited(),
            AiClientException.Unsupported("english only"),
            AiClientException.ContentFiltered("safety"),
            AiClientException.Malformed("bad json"),
            AiClientException.Empty()
        ).forEach { rejection ->
            val disposition = shotFailureDisposition(rejection, fixtureVersion, sending = true, continueOnShotFailure = true)
            assertEquals(rejection.javaClass.simpleName, ShotStatus.FAILED, disposition.versionStatus)
        }
        listOf(
            AiClientException.Timeout(),
            AiClientException.Network(),
            SocketTimeoutException("read timed out")
        ).forEach { transport ->
            val disposition = shotFailureDisposition(transport, fixtureVersion, sending = true, continueOnShotFailure = true)
            assertEquals(transport.javaClass.simpleName, ShotStatus.UNKNOWN, disposition.versionStatus)
        }
    }

    @Test
    fun perSessionLockLetsOtherSessionAndRecoverRunWhileSlowGenerationIsInFlight() = runBlocking {
        withTimeout(5_000) {
            val fixture = SessionFixture(temporary.newFolder())
            val sessionA = fixture.create()
            val sessionB = fixture.create()
            sessionA.shots.forEach { fixture.approve(sessionA, it) }

            val startedA = CompletableDeferred<Unit>()
            val finishA = CompletableDeferred<Unit>()
            val slowFirst = sessionA.shots.first().id
            fixture.gateway.sending = { shotId ->
                if (shotId == slowFirst) {
                    startedA.complete(Unit)
                    finishA.await()
                }
            }

            val jobA = async { fixture.service.generateApproved(sessionA.id, sessionA.shots.map { it.id }) }
            startedA.await()

            // Session B analyze / edit / approve / generate must NOT block on Session A's network IO.
            val previewB = fixture.service.analyze(sessionB.id, sessionB.shots.first().id)
            fixture.service.approve(sessionB.id, sessionB.shots.first().id, previewB.frozenPrompt!!.fingerprint)
            fixture.service.generateApproved(sessionB.id, listOf(sessionB.shots.first().id))
            assertEquals(ShotStatus.CANDIDATE, fixture.repository.get(sessionB.id).shots.first().status)

            // recover() must not clobber Session A while Session A is actively generating in-process.
            fixture.service.recover()
            assertEquals(SessionStatus.RUNNING, fixture.repository.get(sessionA.id).status)

            finishA.complete(Unit)
            jobA.await()
            val afterA = fixture.repository.get(sessionA.id)
            assertEquals(SessionStatus.COMPLETE, afterA.status)
            assertTrue(afterA.shots.all { it.status == ShotStatus.CANDIDATE && File(it.activeVersion().asset!!.path).exists() })
        }
    }

    private fun sessionFrozen() = FrozenPrompt(
        recipe = com.mozhi.reader.ai.media.ImageRecipe(),
        positive = "1girl, solo",
        negative = "lowres",
        character = emptyList(),
        loreFingerprint = "lore",
        configFingerprint = "cfg",
        bodyHash = "body",
        fingerprint = "fp"
    )
}
