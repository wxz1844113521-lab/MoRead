package com.mozhi.reader.feature.illustrationv2.host

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.SessionAsset
import com.mozhi.reader.ai.illustrationv2.ShotStatus as SessionShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi
import com.mozhi.reader.feature.illustrationv2.ShotStatus
import com.mozhi.reader.feature.illustrationv2.center.StoryboardShotCard
import com.mozhi.reader.ui.theme.MoReadTheme
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IllustrationStoryboardDeleteTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun runtimeWithStore(
        sessionsRepo: IllustrationSessionRepository,
        illustrations: IllustrationRepository
    ): NovelAiIllustrationRuntime {
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        every { runtime.sessions } returns sessionsRepo
        every { runtime.illustrations } returns illustrations
        return runtime
    }

    private fun sessionFixture(shots: List<PlannedShot>, id: String = "sess-1"): GenerationSession {
        val recipe = ImageRecipe(size = "832x1216", seed = 1L, backend = "novelai")
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 2,
            stableAnchor = "a",
            passages = listOf(SelectedPassage("p1", 2, 0, 10, "正文", "a")),
            bodyHash = "b",
            authorizedChapterIndexes = setOf(2),
            authorizedEndOffsets = mapOf(2 to 100),
            characterSnapshot = emptyList(),
            lore = LoreSnapshot.EMPTY,
            recipe = recipe,
            schemeId = "sc1",
            configFingerprint = "cfg"
        )
        return GenerationSession(id = id, input = input, shots = shots, updatedAt = 10L)
    }

    private fun adoptedShot(id: String, order: Int, assetId: Long): PlannedShot {
        val prompt = FrozenPrompt(
            recipe = ImageRecipe(size = "832x1216", seed = 1L, backend = "novelai"),
            positive = "1girl",
            negative = "",
            character = emptyList(),
            loreFingerprint = "l",
            configFingerprint = "cfg",
            bodyHash = "b",
            fingerprint = "fp-$id",
            approvedInputFingerprint = "fp"
        )
        val asset = SessionAsset(path = "/tmp/$id.png", assetId = assetId, recipeJson = "{}", createdAt = 1L)
        val version = ShotVersion(
            id = "v-$id",
            frozenPrompt = prompt,
            status = SessionShotStatus.ADOPTED,
            asset = asset,
            createdAt = 1L
        )
        return PlannedShot(
            id = id,
            order = order,
            passageIds = listOf("p1"),
            summary = "镜头 $order",
            status = SessionShotStatus.ADOPTED,
            versions = listOf(version),
            activeVersionId = version.id,
            adoptedVersionId = version.id
        )
    }

    @Test fun deleteShotRemovesShotAndAdoptedAssetAndDeletesEmptySession() = runTest {
        val store = GenerationSessionStore(tmp.newFile("sessions.json"))
        val sessionsRepo = IllustrationSessionRepository(store)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val entity1 = IllustrationEntity(id = 101L, bookId = 1L, prompt = "p", imagePath = "/tmp/s1.png", createdAt = 1L)
        val entity2 = IllustrationEntity(id = 102L, bookId = 1L, prompt = "p", imagePath = "/tmp/s2.png", createdAt = 2L)
        coEvery { illustrations.get(101L) } returns entity1
        coEvery { illustrations.get(102L) } returns entity2

        val initial = sessionFixture(listOf(adoptedShot("s1", 0, 101L), adoptedShot("s2", 1, 102L)))
        store.update { listOf(initial) }
        val runtime = runtimeWithStore(sessionsRepo, illustrations)

        val removed1 = deleteShotFromSession(runtime, initial.id, "s1")
        assertFalse(removed1)
        assertEquals(listOf("s2"), store.load().sessions.single().shots.map { it.id })
        assertEquals(0, store.load().sessions.single().shots.single().order)
        coVerify(exactly = 1) { illustrations.delete(entity1, confirmedUses = true) }

        val removed2 = deleteShotFromSession(runtime, initial.id, "s2")
        assertTrue(removed2)
        assertTrue(store.load().sessions.isEmpty())
        coVerify(exactly = 1) { illustrations.delete(entity2, confirmedUses = true) }
    }

    @Test fun clearChapterSessionsRemovesAllAdoptedAssets() = runTest {
        val store = GenerationSessionStore(tmp.newFile("clear.json"))
        val sessionsRepo = IllustrationSessionRepository(store)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val entity = IllustrationEntity(id = 201L, bookId = 1L, prompt = "p", imagePath = "/tmp/s1.png", createdAt = 1L)
        coEvery { illustrations.get(201L) } returns entity
        store.update { listOf(sessionFixture(listOf(adoptedShot("s1", 0, 201L)), id = "sess-a")) }

        val runtime = runtimeWithStore(sessionsRepo, illustrations)
        assertEquals(1, clearChapterSessionsAndAdopted(runtime, bookId = 1L, chapterIndex = 2))
        assertTrue(store.load().sessions.isEmpty())
        coVerify(exactly = 1) { illustrations.delete(entity, confirmedUses = true) }
    }

    @Test fun shotCardShowsLocalizedAdoptedBadgeAndConfirmsDelete() {
        var deleted = 0
        val shot = IllustrationShotUi(
            id = "s1",
            title = "镜头 1",
            anchorLabel = "第 2 章",
            description = "雨夜玄关",
            status = ShotStatus.ADOPTED,
            generationAllowed = true
        )
        assertFalse(shot.canGenerate)
        compose.setContent {
            MoReadTheme {
                StoryboardShotCard(
                    shot = shot,
                    busy = false,
                    onOpenDetail = {},
                    onGenerate = {},
                    onRedraw = {},
                    onAdopt = { _, _ -> },
                    onSelectCandidate = { _, _ -> },
                    onRetry = {},
                    onSaveInlinePrompt = {},
                    onDelete = { deleted++ }
                )
            }
        }
        compose.onNodeWithText("已上屏").assertIsDisplayed()
        compose.onNodeWithText("ADOPTED").assertDoesNotExist()
        compose.onNodeWithTag("storyboard-delete-s1").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("storyboard-delete-confirm-s1").performClick()
        compose.runOnIdle { assertEquals(1, deleted) }
    }
}
