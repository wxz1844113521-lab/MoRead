package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.library.IllustrationRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HostAdoptionRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()
    private val illustrations = mockk<IllustrationRepository>()
    private val sessions = mockk<IllustrationSessionRepository>()
    private val service = mockk<IllustrationSessionService>(relaxed = true)
    private val recovery = HostAdoptionRecovery(illustrations, sessions, service)

    @Test fun candidatesOnlyIncludeExactCurrentOccurrenceRecipeAndNonemptyFiles() = runTest {
        val image = image(14)
        val session = pendingSession()
        coEvery { sessions.get("session") } returns session
        every { illustrations.observeForReader(7) } returns flowOf(listOf(image,
            image.copy(id = 15, bookId = 8), image.copy(id = 16, chapterIndex = 3),
            image.copy(id = 17, charOffset = 10), image.copy(id = 18, textAnchorJson = "anchor-one"),
            image.copy(id = 19, recipeJson = "other"),
            image.copy(id = 20, imagePath = temporary.root.resolve("missing.png").absolutePath),
            image.copy(id = 21, imagePath = temporary.newFile("empty.png").absolutePath)))

        val options = recovery.options("session", "shot")

        assertEquals(listOf(14L), options.map { it.assetId })
        assertEquals(image.imagePath, options.single().path)
        coVerify(exactly = 0) { service.resolvePendingAdoption(any(), any(), any()) }
    }

    @Test fun historicalPendingWithKnownIdCannotMatchAnotherSameRecipeAsset() = runTest {
        val image = image(14)
        coEvery { sessions.get("session") } returns pendingSession(SessionAsset(image.imagePath, 14,
            recipeJson = "recipe", createdAt = 1))
        every { illustrations.observeForReader(7) } returns flowOf(listOf(image.copy(id = 15), image,
            image.copy(id = 16, imagePath = temporary.newFile("other.png").absolutePath)))

        assertEquals(listOf(14L), recovery.options("session", "shot").map { it.assetId })
    }

    @Test fun explicitResolutionRechecksCurrentReferenceAndUsesServiceConfirmationOnly() = runTest {
        val image = image(14)
        coEvery { sessions.get("session") } returns pendingSession()
        every { illustrations.observeForReader(7) } returns flowOf(listOf(image))

        recovery.resolve("session", "shot", 14)

        coVerify(exactly = 1) { service.resolvePendingAdoption("session", "shot", match {
            it.assetId == 14L && it.path == image.imagePath && it.recipeJson == "recipe"
        }) }
        every { illustrations.observeForReader(7) } returns flowOf(emptyList())
        assertTrue(runCatching { recovery.resolve("session", "shot", 14) }.isFailure)
        coVerify(exactly = 1) { service.resolvePendingAdoption(any(), any(), any()) }
        coVerify(exactly = 0) { service.adopt(any(), any(), any()) }
    }

    @Test fun noPendingOperationCannotListOrResolveAssets() = runTest {
        val session = pendingSession()
        coEvery { sessions.get("session") } returns session.copy(shots = session.shots.map {
            it.copy(adoptionPendingVersionId = null)
        })

        assertTrue(runCatching { recovery.options("session", "shot") }.isFailure)
        coVerify(exactly = 0) { service.resolvePendingAdoption(any(), any(), any()) }
    }

    private fun image(id: Long) = IllustrationEntity(id = id, bookId = 7, chapterIndex = 2,
        charOffset = 30, textAnchorJson = "anchor-two", prompt = "", recipeJson = "recipe",
        imagePath = temporary.newFile("image-$id.png").apply { writeBytes(byteArrayOf(1)) }.absolutePath,
        createdAt = 1)

    private suspend fun pendingSession(asset: SessionAsset = SessionAsset("candidate.png", recipeJson = "recipe", createdAt = 1)):
        GenerationSession {
        val input = sessionInput()
        val frozen = freezeDirectedPrompt(
            input,
            DirectorPlan(input.recipe, scene = "walking in rain", hits = LoreHits()),
            sessionCaps
        ) { error("测试不应调用英文整理") }
        val version = ShotVersion("version", frozenPrompt = frozen, status = ShotStatus.CANDIDATE,
            asset = asset, createdAt = 1)
        return GenerationSession("session", input, listOf(PlannedShot("shot", 0, listOf("two"), "",
            status = ShotStatus.UNKNOWN, versions = listOf(version), activeVersionId = version.id,
            adoptionPendingVersionId = version.id)), updatedAt = 1)
    }
}
