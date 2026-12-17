package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.DirectorPlan
import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.IllustrationSessionService
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.SessionAsset
import com.mozhi.reader.ai.illustrationv2.SessionEnvironment
import com.mozhi.reader.ai.illustrationv2.SessionGateway
import com.mozhi.reader.ai.illustrationv2.SessionValidity
import com.mozhi.reader.ai.illustrationv2.ShotStatus as SessionShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.illustrationv2.activeVersion
import com.mozhi.reader.ai.illustrationv2.freezeDirectedPrompt
import com.mozhi.reader.ai.illustrationv2.sessionCaps
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.illustrationv2.validateDirectedFields
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private fun draftRecipe() = ImageRecipe(
    style = StyleSpec(tags = "watercolor", negative = "text"),
    shot = ShotSpec(action = "月光下的白衣少女", setting = "雨夜"),
    size = "832x1216",
    seed = 17,
    generation = RecipeGenerationParameters(23, "k_euler_ancestral", 5f)
)

private fun draftInput() = GenerationSessionInput(
    bookId = 7,
    chapterIndex = 2,
    stableAnchor = "anchor-one",
    passages = listOf(SelectedPassage("one", 2, 10, 13, "雨停了", "anchor-one")),
    bodyHash = "body-v1",
    authorizedChapterIndexes = setOf(2),
    authorizedEndOffsets = mapOf(2 to 40),
    characterSnapshot = emptyList(),
    lore = LoreSnapshot(bookId = 7, libraryVersion = 1, fingerprint = "lore-v1"),
    recipe = draftRecipe(),
    schemeId = "scheme",
    configFingerprint = "config-v1",
    director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
)

/** NAI-10: non-English director output becomes an editable draft after at most one English rewrite attempt. */
class IllustrationPromptDraftRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()

    private class DraftGateway(private val directory: File) : SessionGateway {
        var analyses = 0
        var rewriteAttempts = 0
        var rewriteReply: String? = null
        val sends = mutableListOf<String>()

        override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): FrozenPrompt {
            analyses++
            val plan = DirectorPlan(
                recipe = input.recipe,
                scene = "月光下的白衣少女，雨夜",
                hits = LoreHits()
            )
            return freezeDirectedPrompt(input, plan, sessionCaps) {
                rewriteAttempts++
                rewriteReply ?: error("文本模型不可用")
            }
        }

        override suspend fun validateReview(input: GenerationSessionInput, prompt: FrozenPrompt) {
            require(prompt.approvedInputFingerprint == sessionFingerprint(input))
            validateDirectedFields(prompt.positive, prompt.negative, prompt.targetModelType, sessionCaps)
        }

        override suspend fun generate(input: GenerationSessionInput, shot: PlannedShot, prompt: FrozenPrompt,
            beforeSend: suspend () -> Unit, onSending: suspend () -> Unit): SessionAsset {
            beforeSend()
            onSending()
            sends += shot.id
            val file = File(directory, "candidate-${sends.size}.png").apply { writeText("test asset") }
            return SessionAsset(file.absolutePath, recipeJson = prompt.recipe.encode(), createdAt = 1)
        }

        override suspend fun adopt(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset,
            replaceAssetId: Long?): SessionAsset {
            val formal = File(directory, "formal.png")
            File(asset.path).copyTo(formal, overwrite = true)
            return asset.copy(path = formal.absolutePath, assetId = 1)
        }

        override suspend fun assetExists(asset: SessionAsset): Boolean = File(asset.path).isFile
        override suspend fun confirmAdoption(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset) =
            asset.assetId != null
    }

    private class Harness(directory: File) {
        val gateway = DraftGateway(directory)
        val repository = IllustrationSessionRepository(GenerationSessionStore(File(directory, "sessions.json")))
        var live = draftInput()
        val service = IllustrationSessionService(repository, gateway, SessionEnvironment {
            SessionValidity(live, true)
        })
    }

    @Test fun nonEnglishPlanBecomesEditableDraftAfterOneFailedRewrite() = runBlocking {
        val harness = Harness(temporary.newFolder())
        val session = harness.repository.create(harness.live, listOf(listOf("one")))
        val shotId = session.shots.first().id
        val preview = harness.service.analyze(session.id, shotId)
        val frozen = requireNotNull(preview.frozenPrompt)
        assertTrue(frozen.draft)
        assertTrue("original Chinese text must be kept", frozen.positive.contains("月光下的白衣少女"))
        assertEquals(1, harness.gateway.rewriteAttempts)
        assertEquals(SessionShotStatus.REVIEW, harness.repository.get(session.id).shots.first().status)
        assertTrue(harness.gateway.sends.isEmpty())
        assertTrue(runCatching { harness.service.approve(session.id, shotId, frozen.fingerprint) }.isFailure)
        assertEquals(SessionShotStatus.REVIEW, harness.repository.get(session.id).shots.first().status)
        assertTrue(harness.gateway.sends.isEmpty())
    }

    @Test fun successfulRewriteEntersNormalReviewAndCanGenerate() = runBlocking {
        val harness = Harness(temporary.newFolder())
        harness.gateway.rewriteReply = "white dress girl under moonlight, rainy night"
        val session = harness.repository.create(harness.live, listOf(listOf("one")))
        val shotId = session.shots.first().id
        val preview = harness.service.analyze(session.id, shotId)
        val frozen = requireNotNull(preview.frozenPrompt)
        assertFalse(frozen.draft)
        assertEquals(1, harness.gateway.rewriteAttempts)
        assertTrue(frozen.positive.contains("white dress girl under moonlight"))
        harness.service.approve(session.id, shotId, frozen.fingerprint)
        assertEquals(SessionShotStatus.APPROVED, harness.repository.get(session.id).shots.first().status)
        harness.service.generateApproved(session.id, listOf(shotId))
        assertEquals(1, harness.gateway.sends.size)
    }

    @Test fun draftRejectsChineseEditAndAcceptsEnglishEditBeforeReview() = runBlocking {
        val harness = Harness(temporary.newFolder())
        val session = harness.repository.create(harness.live, listOf(listOf("one")))
        val shotId = session.shots.first().id
        val analyzed = requireNotNull(harness.service.analyze(session.id, shotId).frozenPrompt)
        assertTrue(analyzed.draft)
        assertTrue(runCatching { harness.service.approve(session.id, shotId, analyzed.fingerprint) }.isFailure)
        assertTrue(runCatching {
            harness.service.editPrompt(session.id, shotId, "月光下的白衣少女", "text", emptyList())
        }.isFailure)
        val stillDraft = harness.repository.get(session.id).shots.first().activeVersion()
        assertTrue(stillDraft.frozenPrompt.draft)
        harness.service.editPrompt(
            session.id,
            shotId,
            "white dress girl under moonlight, rainy night",
            "text",
            emptyList()
        )
        val edited = harness.repository.get(session.id).shots.first().activeVersion()
        assertFalse(edited.frozenPrompt.draft)
        assertTrue(edited.manualPromptEdited)
        harness.service.approve(session.id, shotId, edited.frozenPrompt.fingerprint)
        assertEquals(SessionShotStatus.APPROVED, harness.repository.get(session.id).shots.first().status)
        harness.service.generateApproved(session.id, listOf(shotId))
        assertEquals(1, harness.gateway.sends.size)
    }

    @Test fun draftSurvivesRestartAndStaysBlockedUntilEdited() = runBlocking {
        val directory = temporary.newFolder()
        val first = Harness(directory)
        val session = first.repository.create(first.live, listOf(listOf("one")))
        val shotId = session.shots.first().id
        val frozen = requireNotNull(first.service.analyze(session.id, shotId).frozenPrompt)
        assertTrue(frozen.draft)
        val second = Harness(directory)
        val reloaded = second.repository.get(session.id)
        val shot = reloaded.shots.first()
        assertEquals(SessionShotStatus.REVIEW, shot.status)
        val version = shot.activeVersion()
        assertTrue(version.frozenPrompt.draft)
        assertTrue(version.frozenPrompt.positive.contains("月光下的白衣少女"))
        assertTrue(second.gateway.sends.isEmpty())
        assertTrue(runCatching { second.service.approve(session.id, shotId, version.frozenPrompt.fingerprint) }.isFailure)
        assertTrue(second.gateway.sends.isEmpty())
    }

    @Test fun changingConfigInvalidatesDraftUntilSnapshotRefreshed() = runBlocking {
        val harness = Harness(temporary.newFolder())
        val session = harness.repository.create(harness.live, listOf(listOf("one")))
        val shotId = session.shots.first().id
        harness.service.analyze(session.id, shotId)
        harness.live = harness.live.copy(configFingerprint = "config-v2")
        assertTrue(runCatching {
            harness.service.editPrompt(session.id, shotId, "white dress girl, rainy night", "text", emptyList())
        }.isFailure)
        val stale = harness.repository.get(session.id).shots.first().activeVersion()
        assertTrue(stale.frozenPrompt.draft)
        assertTrue(stale.error.isNotBlank())
    }

    @Test fun mapperFlagsDraftWithoutReviewAndKeepsEditAvailable() = runBlocking {
        val harness = Harness(temporary.newFolder())
        val session = harness.repository.create(harness.live, listOf(listOf("one")))
        val shotId = session.shots.first().id
        harness.service.analyze(session.id, shotId)
        val loaded = harness.repository.get(session.id)
        val shot = loaded.shots.first()
        val ui = shot.toIllustrationUi(loaded, null, loaded.input, false, "镜头 1", "原文位置 10–13")
        assertTrue(ui.promptDraft)
        assertFalse(ui.canReview)
        assertFalse(ui.canGenerate)
        assertTrue(ui.canEditPrompt)
        harness.service.editPrompt(
            session.id,
            shotId,
            "white dress girl, rainy night",
            "text",
            emptyList()
        )
        val after = harness.repository.get(session.id)
        val editedUi = after.shots.first().toIllustrationUi(after, null, after.input, false, "镜头 1", "原文位置 10–13")
        assertFalse(editedUi.promptDraft)
        assertTrue(editedUi.canReview)
    }

    @Test fun editedTagsWithoutSpaceAfterCommaAreNormalizedBeforeReview() = runBlocking {
        val harness = Harness(temporary.newFolder())
        val session = harness.repository.create(harness.live, listOf(listOf("one")))
        val shotId = session.shots.first().id
        harness.service.analyze(session.id, shotId)
        harness.service.editPrompt(session.id, shotId, "white dress girl,rainy night", "text", emptyList())
        val edited = harness.repository.get(session.id).shots.first().activeVersion()
        assertEquals("white dress girl, rainy night", edited.frozenPrompt.positive)
        assertFalse(edited.frozenPrompt.draft)
        assertTrue(edited.manualPromptEdited)
    }

    @Test fun asyncQueueStatusReplyNeverBecomesDraft() = runBlocking {
        val input = draftInput()
        val status = "✅ 请求已进入后台并发处理（并发路数：1），请稍后重新发送本条消息获取结果。"
        val plan = DirectorPlan(recipe = input.recipe, scene = status, hits = LoreHits())
        var rewrites = 0
        val error = runCatching {
            freezeDirectedPrompt(input, plan, sessionCaps) {
                rewrites++
                status
            }
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message.orEmpty().contains("异步排队状态文案"))
        assertEquals(0, rewrites)
    }

    @Test fun naturalLanguageProviderKeepsEnglishSentenceWithoutTagsDraftRecovery() = runBlocking {
        val input = draftInput()
        val sentence = "A white-dressed girl stands under the moonlight on a rainy night."
        val plan = DirectorPlan(recipe = input.recipe, scene = sentence, hits = LoreHits())
        val naturalCaps = ImageCapabilities(maxReferences = 3, seed = true, multilingual = true,
            imageToImage = true, maxPromptChars = 4000)
        var rewrites = 0
        val frozen = freezeDirectedPrompt(input, plan, naturalCaps, novelAiProtocol = false) {
            rewrites++
            error("自然语言模型不应触发英文整理")
        }
        assertFalse(frozen.draft)
        assertTrue(frozen.positive.contains(sentence))
        assertEquals(0, rewrites)
        validateDirectedFields(frozen.positive, frozen.negative, frozen.targetModelType, naturalCaps)
    }

    @Test fun asyncStatusRewriteReplyIsDiscardedAndOriginalSceneKeptAsDraft() = runBlocking {
        val input = draftInput()
        val plan = DirectorPlan(recipe = input.recipe, scene = "月光下的白衣少女，雨夜", hits = LoreHits())
        var rewrites = 0
        val frozen = freezeDirectedPrompt(input, plan, sessionCaps) {
            rewrites++
            "✅ 请求已进入后台并发处理（并发路数：1），请稍后重新发送本条消息获取结果。"
        }
        assertTrue(frozen.draft)
        assertTrue(frozen.positive.contains("月光下的白衣少女"))
        assertFalse(frozen.positive.contains("后台并发"))
        assertEquals(1, rewrites)
    }
}
