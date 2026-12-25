package com.mozhi.reader.feature.reader.novelvn

import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageChannelRotation
import com.mozhi.reader.ai.media.ImageGenerationChannel
import com.mozhi.reader.ai.media.ImageGenerationChannelResolver
import com.mozhi.reader.ai.media.ImageGenerationClient
import com.mozhi.reader.ai.novel.GenerationDraft
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.automaticGenerationPlan
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageBillingRisk
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.feature.reader.sanitizeBillingSummaryForDisplay
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VnPanelAndUnlockTest {

    @Test
    fun ignoreAllPendingOutfitsClearsAllUniqueSignatures() = runTest {
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val ignored = mutableListOf<Pair<Long, String>>()
        coEvery { settings.ignoreNovelOutfit(any(), any()) } coAnswers {
            ignored += firstArg<Long>() to secondArg<String>()
        }
        val scope = CoroutineScope(SupervisorJob())
        val repo = NovelStageRepository(
            markDirector = mockk<NovelMarkDirector>(relaxed = true),
            novelStageDao = mockk(relaxed = true),
            libraryRepository = mockk(relaxed = true),
            audiobookRepository = mockk(relaxed = true),
            illustrations = mockk(relaxed = true),
            mediaGeneration = dagger.Lazy { mockk<com.mozhi.reader.ai.media.AiMediaGenerationService>(relaxed = true) },
            settingsRepository = settings,
            bookCharactersRepository = mockk(relaxed = true),
            imageConsistencyRepository = mockk(relaxed = true),
            imageApiSettings = mockk(relaxed = true),
            applicationScope = scope
        )

        val outfits = listOf(
            NovelPendingOutfit("c1", "林晚", 2, "blue coat", "蓝色大衣", "sig-1"),
            NovelPendingOutfit("c2", "沈砚", 1, "black cloak", "黑色斗篷", "sig-2"),
            NovelPendingOutfit("c1", "林晚", 3, "blue coat", "蓝色大衣（重复）", "sig-1")
        )
        val cleared = repo.ignoreAllPendingOutfits(42L, outfits)

        assertEquals(2, cleared)
        assertEquals(listOf(42L to "sig-1", 42L to "sig-2"), ignored)
        coVerify(exactly = 1) { settings.ignoreNovelOutfit(42L, "sig-1") }
        coVerify(exactly = 1) { settings.ignoreNovelOutfit(42L, "sig-2") }
        scope.cancel()
    }

    @Test
    fun sortPendingOutfitsPrioritizesCurrentChapter() {
        val outfits = listOf(
            NovelPendingOutfit("a", "A", 0, "o0", "s0", "sig-0"),
            NovelPendingOutfit("b", "B", 5, "o5", "s5", "sig-5"),
            NovelPendingOutfit("c", "C", 2, "o2", "s2", "sig-2"),
            NovelPendingOutfit("d", "D", 3, "o3", "s3", "sig-3")
        )
        val ordered = sortPendingOutfitsForChapter(outfits, currentChapterIndex = 2)
        assertEquals(listOf("sig-2", "sig-3", "sig-0", "sig-5"), ordered.map { it.signature })
    }

    @Test
    fun sanitizeBillingSummaryRemovesLegacyRelayWarningButKeepsSpecs() {
        assertEquals(
            "832x1216 · 23步",
            sanitizeBillingSummaryForDisplay("832x1216 · 23步 · 实际费用未知，不能保证不扣费")
        )
        assertEquals(
            "832x1216 · 23步 · free 免费档",
            sanitizeBillingSummaryForDisplay("832x1216 · 23步 · free 免费档")
        )
        assertNull(sanitizeBillingSummaryForDisplay("实际费用未知，不能保证不扣费"))
        assertNull(sanitizeBillingSummaryForDisplay("   "))
    }

    @Test
    fun relayBillingRiskDoesNotPauseAutomationWhileOfficialPaidStillDoes() {
        val relay = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://relay.example.test",
            model = "nai-diffusion-4-5-full",
            size = "832x1216",
            steps = 23,
            freeTierOnly = true
        )
        assertEquals(ImageBillingRisk.RELAY_UNKNOWN, relay.billingRisk())
        assertFalse(relay.billingDecision().pausesAutomation)

        val officialPaid = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "nai-diffusion-4-5-full",
            size = "1024x1536",
            steps = 35,
            freeTierOnly = false
        )
        assertEquals(ImageBillingRisk.OFFICIAL_PAID_OR_UNKNOWN, officialPaid.billingRisk())
        assertTrue(officialPaid.billingDecision().pausesAutomation)
    }

    @Test
    fun automaticGenerationPlanFallsBackToDefaultChannelWhenDispatchReturnsEmpty() = runTest {
        val client = mockk<ImageGenerationClient>()
        every { client.capabilities } returns ImageCapabilities(tags = true, seed = true, multilingual = true)
        val defaultChannel = ImageGenerationChannel(
            name = "Default Relay",
            presetId = "default-relay",
            resolved = ResolvedImageGeneration(
                client = client,
                label = "NovelAI nai-diffusion-4-5-full",
                presetId = "default-relay",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://relay.example.test",
                    model = "nai-diffusion-4-5-full",
                    size = "832x1216",
                    steps = 23,
                    freeTierOnly = true,
                    sfwOnly = false
                )
            )
        )
        val resolver = mockk<ImageGenerationChannelResolver>()
        coEvery { resolver.resolve(any(), any()) } returns emptyList()
        coEvery { resolver.resolveOne(null) } returns defaultChannel

        val task = NovelWorkbenchTaskEntity(
            id = "t1", bookId = 1L, chapterIndex = 0, kind = "BACKGROUND",
            assetKey = "inn", label = "Inn", prompt = "cozy inn",
            sourceRevision = "v1", createdAt = 1L, updatedAt = 1L
        )
        val draft = GenerationDraft(
            taskId = "t1", positive = "cozy inn, lantern light",
            size = "1216x832", automaticRouting = true, nsfw = false
        )

        val snapshot = automaticGenerationPlan(
            task = task,
            draft = draft,
            historical = null,
            selected = null,
            dispatch = ImageGenerationDispatchSettings(enabled = true),
            resolver = resolver,
            rotation = ImageChannelRotation(),
            seedOffset = 0,
            billingConfirmed = true,
            text = { id -> "res:$id" }
        )

        assertEquals(1, snapshot.channels.size)
        assertEquals("default-relay", snapshot.channels.single().presetId)
        assertFalse(snapshot.recipe.automaticRouting)
    }

    @Test
    fun automaticGenerationPlanStillBlocksNsfwWhenFallbackChannelIsSfwOnly() = runTest {
        val client = mockk<ImageGenerationClient>()
        every { client.capabilities } returns ImageCapabilities(tags = true, seed = true, multilingual = true)
        val sfwChannel = ImageGenerationChannel(
            name = "SFW Channel",
            presetId = "sfw-preset",
            resolved = ResolvedImageGeneration(
                client = client,
                label = "OpenAI gpt-image-1",
                presetId = "sfw-preset",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.OPENAI_IMAGES,
                    baseUrl = "https://safe.example.test/v1",
                    model = "gpt-image-1",
                    size = "1024x1024",
                    sfwOnly = true
                )
            )
        )
        val resolver = mockk<ImageGenerationChannelResolver>()
        coEvery { resolver.resolve(any(), any()) } returns emptyList()
        coEvery { resolver.resolveOne(null) } returns sfwChannel

        val task = NovelWorkbenchTaskEntity(
            id = "t2", bookId = 1L, chapterIndex = 0, kind = "CG",
            assetKey = "cg-0", label = "CG", prompt = "scene",
            sourceRevision = "v1", createdAt = 1L, updatedAt = 1L
        )
        val draft = GenerationDraft(
            taskId = "t2", positive = "dramatic scene",
            size = "1024x1024", automaticRouting = true, nsfw = true
        )

        val failure = runCatching {
            automaticGenerationPlan(
                task = task,
                draft = draft,
                historical = null,
                selected = null,
                dispatch = ImageGenerationDispatchSettings(enabled = true),
                resolver = resolver,
                rotation = ImageChannelRotation(),
                seedOffset = 0,
                billingConfirmed = true,
                text = { id -> "res:$id" }
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals("res:${com.mozhi.reader.R.string.image_routing_sfw_blocked}", failure?.message)
    }
}
