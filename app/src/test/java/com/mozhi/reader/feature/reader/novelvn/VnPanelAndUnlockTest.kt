package com.mozhi.reader.feature.reader.novelvn

import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageChannelRotation
import com.mozhi.reader.ai.media.ImageGenerationChannel
import com.mozhi.reader.ai.media.ImageGenerationChannelResolver
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.novel.GenerationDraft
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.WardrobeCastKey
import com.mozhi.reader.ai.novel.automaticGenerationPlan
import com.mozhi.reader.ai.novel.buildCharacterWardrobe
import com.mozhi.reader.ai.novel.currentChapterUndrawnOutfits
import com.mozhi.reader.ai.novel.detectProtagonistKeys
import com.mozhi.reader.ai.novel.outfitSignature
import com.mozhi.reader.ai.novel.resolvePreferredOutfitAsset
import com.mozhi.reader.ai.novel.shouldAutoDrawOutfit
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import com.mozhi.reader.core.datastore.NovelOutfitPolicy
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageBillingRisk
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelMarksCodec
import com.mozhi.reader.core.novel.NovelOutfitChange
import com.mozhi.reader.core.novel.NovelQuoteMark
import com.mozhi.reader.feature.reader.sanitizeBillingSummaryForDisplay
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VnPanelAndUnlockTest {

    @Test
    fun mainPanelOnlyShowsUndrawnOutfitsFromCurrentChapter() {
        val outfits = listOf(
            NovelPendingOutfit("c1", "林晚", 0, "travel robe", "旧章长衫", "sig-0"),
            NovelPendingOutfit("c1", "林晚", 2, "crimson dress", "本章绯红长裙", "sig-2"),
            NovelPendingOutfit("c2", "沈砚", 1, "rain cloak", "上一章蓑衣", "sig-1")
        )
        val active = currentChapterUndrawnOutfits(outfits, currentChapterIndex = 2)
        assertEquals(listOf("sig-2"), active.map { it.signature })
        assertTrue(currentChapterUndrawnOutfits(outfits, currentChapterIndex = 3).isEmpty())
    }

    @Test
    fun wardrobeAggregatesDrawnAndTextOnlyOutfitsPerCharacter() {
        val ch0Marks = NovelMarksCodec.encode(
            NovelMarkResult(
                lines = mapOf(1 to listOf(NovelQuoteMark("林晚", "微笑"), NovelQuoteMark("林晚", "点头"))),
                places = emptyList(),
                cast = emptyList(),
                cg = null,
                outfits = listOf(NovelOutfitChange("林晚", "winter cloak", "素白冬氅"))
            )
        )
        val ch2Marks = NovelMarksCodec.encode(
            NovelMarkResult(
                lines = mapOf(1 to listOf(NovelQuoteMark("沈砚", "平静"))),
                places = emptyList(),
                cast = emptyList(),
                cg = null,
                outfits = listOf(
                    NovelOutfitChange("林晚", "crimson gown", "绯红礼服"),
                    NovelOutfitChange("沈砚", "ink robe", "玄墨常衫")
                )
            )
        )
        val entities = listOf(
            ChapterStageMarkEntity(
                bookId = 1L,
                chapterIndex = 0,
                sourceRevision = "rev",
                status = NovelMarkDirector.STATUS_DONE,
                error = null,
                marksJson = ch0Marks,
                cgIllustrationId = null,
                updatedAt = 1L
            ),
            ChapterStageMarkEntity(
                bookId = 1L,
                chapterIndex = 2,
                sourceRevision = "rev",
                status = NovelMarkDirector.STATUS_DONE,
                error = null,
                marksJson = ch2Marks,
                cgIllustrationId = null,
                updatedAt = 2L
            )
        )
        val sigCrimson = outfitSignature("linwan", "crimson gown")
        val baseSprite = StageArtAssetEntity(1L, NovelStageRepository.ASSET_SPRITE, "林晚", 10L, "white dress", 1L)
        val drawnOutfit = StageArtAssetEntity(
            1L, NovelStageRepository.ASSET_SPRITE_OUTFIT, "linwan@2#$sigCrimson", 11L, "2|$sigCrimson|crimson gown", 2L
        )
        val images = mapOf(
            10L to IllustrationEntity(id = 10L, bookId = 1L, imagePath = "/tmp/base.png", prompt = "base", createdAt = 1L),
            11L to IllustrationEntity(id = 11L, bookId = 1L, imagePath = "/tmp/crimson.png", prompt = "crimson", createdAt = 2L)
        )
        val castMap = mapOf(
            "林晚" to WardrobeCastKey("linwan", "林晚", "white dress"),
            "沈砚" to WardrobeCastKey("shenyan", "沈砚", "grey shirt")
        )
        val protagonists = detectProtagonistKeys(emptySet(), entities) { speaker, _ -> castMap.getValue(speaker).key }
        assertEquals(setOf("linwan"), protagonists)

        val wardrobe = buildCharacterWardrobe(
            bookId = 1L,
            marksEntities = entities,
            validAssets = listOf(baseSprite, drawnOutfit),
            validImages = images,
            preferredOutfits = mapOf("1:linwan" to sigCrimson),
            protagonistKeys = protagonists,
            findBaseSprite = { cast -> if (cast.key == "linwan") baseSprite else null },
            resolveCast = { name, _ -> castMap.getValue(name) }
        )

        assertEquals(listOf("linwan", "shenyan"), wardrobe.map { it.characterKey })
        val lead = wardrobe.first()
        assertTrue(lead.isProtagonist)
        assertEquals(2, lead.drawnCount) // base + crimson gown
        assertEquals(1, lead.undrawnCount) // winter cloak text-only
        assertTrue(lead.items.any { it.signature == sigCrimson && it.isPreferred && it.imagePath == "/tmp/crimson.png" })
        assertTrue(lead.items.any { it.isBase && !it.isPreferred })
        assertTrue(lead.items.any { !it.isDrawn && it.summary == "素白冬氅" })
        val side = wardrobe.last()
        assertEquals(0, side.drawnCount)
        assertEquals(1, side.undrawnCount)
    }

    @Test
    fun threeTierOutfitPolicyAndPreferredSpriteResolution() {
        assertFalse(shouldAutoDrawOutfit(NovelOutfitPolicy.MANUAL, spriteEnabled = true, isProtagonist = true))
        assertFalse(shouldAutoDrawOutfit(NovelOutfitPolicy.MANUAL, spriteEnabled = true, isProtagonist = false))
        assertTrue(shouldAutoDrawOutfit(NovelOutfitPolicy.PROTAGONIST_ONLY, spriteEnabled = true, isProtagonist = true))
        assertFalse(shouldAutoDrawOutfit(NovelOutfitPolicy.PROTAGONIST_ONLY, spriteEnabled = true, isProtagonist = false))
        assertTrue(shouldAutoDrawOutfit(NovelOutfitPolicy.ALL_AUTO, spriteEnabled = true, isProtagonist = false))
        assertFalse(shouldAutoDrawOutfit(NovelOutfitPolicy.ALL_AUTO, spriteEnabled = false, isProtagonist = true))

        val ch1Asset = StageArtAssetEntity(1L, NovelStageRepository.ASSET_SPRITE_OUTFIT, "linwan@1#sig1", 11L, "1|sig1|o1", 10L)
        val ch3Asset = StageArtAssetEntity(1L, NovelStageRepository.ASSET_SPRITE_OUTFIT, "linwan@3#sig3", 12L, "3|sig3|o3", 20L)
        val all = listOf(ch1Asset, ch3Asset)
        assertNull(resolvePreferredOutfitAsset(all, "linwan", 4, StageSettings.BASE_OUTFIT_CHOICE))
        assertEquals(ch1Asset, resolvePreferredOutfitAsset(all, "linwan", 4, "sig1"))
        assertEquals(ch3Asset, resolvePreferredOutfitAsset(all, "linwan", 4, null))
        assertEquals(ch1Asset, resolvePreferredOutfitAsset(all, "linwan", 2, null))
    }

    @Test
    fun stageSettingsPersistsOutfitPolicyAndPreferredMapWithLegacyDefaults() {
        val legacy = StageSettings.decode("""{"novelCg":true,"revision":5}""")
        assertEquals(NovelOutfitPolicy.MANUAL, legacy.novelOutfitPolicy)
        assertTrue(legacy.novelPreferredOutfits.isEmpty())

        val updated = legacy
            .copy(novelOutfitPolicy = NovelOutfitPolicy.PROTAGONIST_ONLY)
            .withPreferredOutfit(7L, "linwan", "sig-abc")
        val decoded = StageSettings.decode(StageSettings.encode(updated))
        assertEquals(NovelOutfitPolicy.PROTAGONIST_ONLY, decoded.novelOutfitPolicy)
        assertEquals("sig-abc", decoded.preferredOutfitFor(7L, "linwan"))
        assertNull(decoded.withPreferredOutfit(7L, "linwan", null).preferredOutfitFor(7L, "linwan"))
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
            task = task, draft = draft, historical = null, selected = null,
            dispatch = ImageGenerationDispatchSettings(enabled = true),
            resolver = resolver, rotation = ImageChannelRotation(),
            seedOffset = 0, billingConfirmed = true, text = { id -> "res:$id" }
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
                task = task, draft = draft, historical = null, selected = null,
                dispatch = ImageGenerationDispatchSettings(enabled = true),
                resolver = resolver, rotation = ImageChannelRotation(),
                seedOffset = 0, billingConfirmed = true, text = { id -> "res:$id" }
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals("res:${com.mozhi.reader.R.string.image_routing_sfw_blocked}", failure?.message)
    }
}
