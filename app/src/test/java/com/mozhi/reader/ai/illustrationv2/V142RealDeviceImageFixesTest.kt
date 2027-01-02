package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.database.dao.IllustrationAutomationDao
import com.mozhi.reader.core.database.entity.IllustrationAutomationTaskEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.host.toIllustrationUi
import com.mozhi.reader.feature.reader.ReaderSourceSelection
import com.mozhi.reader.feature.reader.resolveReaderIllustrationSelection
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression suite for the real-device image generation test fixes:
 * 1) CharacterSlotGuard mutual gaze gender detection (boy looking at woman + girl looking at man -> 1girl, 1boy, never 2boys).
 * 2) Reverse-order multi-passage selection sorted into ascending reading order.
 * 3) IllustrationSessionUiMapper character field label matching by characterKeys + STALE re-analysis unblock.
 * 4) IllustrationAutomationRepository.saveProgress refuses to overwrite CANCELLED tasks and throws CancellationException.
 */
class V142RealDeviceImageFixesTest {

    @Test
    fun characterSlotGuardPreservesBoyAndGirlWhenSlotsMentionOppositeGenderInGaze() {
        val boySlot = "boy, young adult, handsome male, standing, facing right, looking at the black-haired woman, on left"
        val girlSlot = "girl, young woman, tall, jet black hair, standing, facing left, looking at the young man, on right"

        val guarded = CharacterSlotGuard.guard(
            positive = "chinese ink wash painting, nsfw, rating:explicit, 1girl, cowboy shot, misty mountains",
            characterPrompts = listOf(boySlot, girlSlot),
            characterCenters = listOf("0.25,0.5", "0.75,0.5"),
            characterKeys = listOf("", ""),
            useTags = true
        )

        val tags = guarded.positive.split(",").map { it.trim().lowercase() }
        assertTrue("Expected 1girl in ${guarded.positive}", "1girl" in tags)
        assertTrue("Expected 1boy in ${guarded.positive}", "1boy" in tags)
        assertFalse("Must not emit 2boys in ${guarded.positive}", "2boys" in tags)
        assertFalse("Must not emit 2girls in ${guarded.positive}", "2girls" in tags)
    }

    @Test
    fun resolveReaderIllustrationSelectionSortsReversePickedPassagesByStartOffset() = runTest {
        val body = "第一段宫装女子抱起李清卿。\n\n第二段她跃上层层叠叠的屋檐之外。"
        val secondStart = body.indexOf("第二段")
        val secondRange = secondStart until body.length
        val firstRange = 0 until body.indexOf("\n\n")
        val req = resolveReaderIllustrationSelection(
            bookId = 9L,
            chapterIndex = 20,
            ranges = listOf(secondRange, firstRange),
            sourceBody = { body },
            resolve = { range ->
                ReaderSourceSelection(
                    start = range.first,
                    end = range.last + 1,
                    text = body.substring(range.first, range.last + 1),
                    textAnchorJson = "anchor:${range.first}:${range.last + 1}"
                )
            }
        )!!

        assertEquals(2, req.passages.size)
        assertTrue(req.passages[0].startOffset < req.passages[1].startOffset)
        assertTrue(req.passages[0].text.startsWith("第一段"))
        assertTrue(req.passages[1].text.startsWith("第二段"))
    }

    @Test
    fun uiMapperMatchesCharacterFieldsByKeyAndAllowsReanalyzingStaleConfigShots() {
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 22,
            stableAnchor = "anchor",
            passages = listOf(SelectedPassage("p1", 22, 0, 10, "正文", "anchor")),
            bodyHash = "same-body",
            authorizedChapterIndexes = setOf(22),
            authorizedEndOffsets = mapOf(22 to 10),
            characterSnapshot = listOf(
                CharacterSnapshot("song", "宋怜月", "温婉", "", 0, 10),
                CharacterSnapshot("xie", "谢盛", "俊朗", "", 0, 10)
            ),
            lore = LoreSnapshot(bookId = 1L, libraryVersion = 1, fingerprint = "lore-v1"),
            recipe = ImageRecipe(style = StyleSpec(tags = "anime"), shot = ShotSpec()),
            schemeId = "scheme-1",
            configFingerprint = "cfg-v1",
            director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
        )
        val version = ShotVersion(
            id = "v1",
            frozenPrompt = FrozenPrompt(
                recipe = input.recipe,
                positive = "1boy, 1girl",
                negative = "lowres",
                character = listOf("boy, young adult", "girl, red lotus mark"),
                loreFingerprint = input.lore.fingerprint,
                configFingerprint = input.configFingerprint,
                bodyHash = input.bodyHash,
                fingerprint = "fp-1",
                approvedInputFingerprint = sessionFingerprint(input),
                directorPresetId = input.director.id,
                directorPresetName = input.director.name,
                targetModelType = input.director.targetModelType,
                qualityPrefix = input.director.qualityPrefix
            ),
            status = ShotStatus.APPROVED,
            createdAt = 1L
        )
        // Unregistered ST slots (empty characterKeys) must not mislabel as 宋怜月 / 谢盛.
        val unregisteredShot = PlannedShot(
            id = "s1",
            order = 0,
            passageIds = listOf("p1"),
            summary = "对峙",
            status = ShotStatus.APPROVED,
            versions = listOf(version),
            activeVersionId = "v1",
            characterKeys = listOf("", "")
        )
        val session = GenerationSession("sess", input, listOf(unregisteredShot), updatedAt = 1L)
        val staleConfig = input.copy(configFingerprint = "cfg-v2")
        val uiStale = unregisteredShot.toIllustrationUi(
            session = session,
            liveInput = staleConfig,
            title = "镜头 1",
            anchorLabel = "原文"
        )

        assertEquals(listOf("#1", "#2"), uiStale.characterFields.map { it.first })
        assertEquals(ReviewStatus.STALE, uiStale.review)
        assertTrue("Stale config shot with intact body must allow re-analysis", uiStale.canAnalyze)

        val staleBody = input.copy(bodyHash = "different-body")
        val uiBodyChanged = unregisteredShot.toIllustrationUi(
            session = session,
            liveInput = staleBody,
            title = "镜头 1",
            anchorLabel = "原文"
        )
        assertFalse("Body-changed shot must still require chapter re-plan", uiBodyChanged.canAnalyze)

        // Registered key matching should map in key order even when reversed vs chapter snapshot order.
        val keyedShot = unregisteredShot.copy(characterKeys = listOf("xie", "song"))
        val uiKeyed = keyedShot.toIllustrationUi(
            session = session.copy(shots = listOf(keyedShot)),
            liveInput = input,
            title = "镜头 1",
            anchorLabel = "原文"
        )
        assertEquals(listOf("谢盛", "宋怜月"), uiKeyed.characterFields.map { it.first })
    }

    @Test
    fun saveProgressDoesNotOverwriteCancelledAutomationTask() = runTest {
        val dao = mockk<IllustrationAutomationDao>(relaxed = true)
        val cancelledEntity = IllustrationAutomationTaskEntity(
            id = "task-23",
            bookId = 1L,
            chapterIndex = 22,
            sourceFingerprint = "fp",
            origin = IllustrationAutomationTask.Origin.CURRENT.name,
            mode = IllustrationAutomationMode.IMMERSIVE.name,
            status = IllustrationAutomationTask.Status.CANCELLED.name,
            error = "用户已取消",
            createdAt = 1L,
            updatedAt = 2L
        )
        coEvery { dao.task("task-23") } returns cancelledEntity
        val repo = IllustrationAutomationRepository(dao)
        val runningUpdate = IllustrationAutomationTask(
            id = "task-23",
            bookId = 1L,
            chapterIndex = 22,
            sourceFingerprint = "fp",
            origin = IllustrationAutomationTask.Origin.CURRENT,
            mode = IllustrationAutomationMode.IMMERSIVE,
            status = IllustrationAutomationTask.Status.GENERATING,
            expectedImages = 4,
            generatedImages = 1,
            createdAt = 1L,
            updatedAt = 3L
        )

        var caughtCancel = false
        try {
            repo.saveProgress(runningUpdate)
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue("Expected CancellationException when saving progress for a cancelled task", caughtCancel)
        coVerify(exactly = 0) { dao.saveTask(any()) }
    }
}
