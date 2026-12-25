package com.mozhi.reader.feature.characters

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageArtRunResult
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.WardrobeCastKey
import com.mozhi.reader.ai.novel.buildCharacterWardrobe
import com.mozhi.reader.ai.novel.outfitSignature
import com.mozhi.reader.ai.novel.resolvePreferredOutfitAsset
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelMarksCodec
import com.mozhi.reader.core.novel.NovelOutfitChange
import com.mozhi.reader.core.novel.NovelQuoteMark
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedCharacterWardrobeTest {

    private fun sampleCard(
        key: String,
        name: String,
        aliases: String = "",
        isNarrator: Boolean = false
    ) = UnifiedCharacterCard(
        characterKey = key,
        name = name,
        aliases = aliases,
        gender = "F",
        permanentAppearance = "长发，杏眼",
        defaultOutfit = "素白长裙",
        outfitCleared = false,
        legacyAppearance = "",
        appearanceLocked = true,
        confirmed = true,
        sinceChapter = 0,
        referenceIds = emptyList(),
        primaryImagePath = null,
        looksCount = 0,
        voiceEngine = "AI",
        voiceId = "v1",
        voiceLabel = "温柔女声",
        audiobookRoleId = 1L,
        isNarrator = isNarrator
    )

    private fun sampleEntry(
        key: String = "linwan",
        name: String = "林晚",
        preferred: String? = null
    ) = CharacterWardrobeEntry(
        characterKey = key,
        characterName = name,
        isProtagonist = true,
        baseSpritePath = "/tmp/base.png",
        preferredChoice = preferred,
        items = listOf(
            CharacterWardrobeItem(
                signature = StageSettings.BASE_OUTFIT_CHOICE,
                characterKey = key,
                characterName = name,
                chapterIndex = 0,
                outfit = "white dress",
                summary = "",
                imagePath = "/tmp/base.png",
                isDrawn = true,
                isPreferred = preferred == StageSettings.BASE_OUTFIT_CHOICE,
                isBase = true
            ),
            CharacterWardrobeItem(
                signature = "sig-crimson",
                characterKey = key,
                characterName = name,
                chapterIndex = 1,
                outfit = "crimson dress",
                summary = "绯红暗纹长裙",
                imagePath = "/tmp/crimson.png",
                isDrawn = true,
                isPreferred = preferred == "sig-crimson"
            ),
            CharacterWardrobeItem(
                signature = "sig-rain",
                characterKey = key,
                characterName = name,
                chapterIndex = 2,
                outfit = "rain cloak",
                summary = "墨青雨披",
                isDrawn = false
            )
        )
    )

    @Test
    fun matchWardrobeEntryMatchesByKeyNameAliasAndSkipsNarrator() {
        val entries = listOf(sampleEntry(key = "char-linwan", name = "林晚"))
        assertNotNull(matchWardrobeEntryForCard(sampleCard("char-linwan", "其他名"), entries))
        assertNotNull(matchWardrobeEntryForCard(sampleCard("manual-1", "林晚"), entries))
        assertNotNull(matchWardrobeEntryForCard(sampleCard("manual-2", "晚儿", aliases = "林晚, 小晚"), entries))
        assertNull(matchWardrobeEntryForCard(sampleCard("char-linwan", "旁白", isNarrator = true), entries))
    }

    @Test
    fun applyWardrobeToCardsAttachesEntriesAndCounts() {
        val cards = listOf(
            sampleCard("linwan", "林晚"),
            sampleCard("shenyan", "沈砚")
        )
        val attached = applyWardrobeToCards(cards, listOf(sampleEntry("linwan", "林晚")))
        assertEquals(3, attached[0].wardrobeCount)
        assertEquals(0, attached[1].wardrobeCount)
        assertNull(attached[1].wardrobeEntry)
    }

    @Test
    fun updateWardrobePreferredLocalSwitchesOutfitBaseAndAutoTimeline() {
        val initial = listOf(sampleEntry("linwan", "林晚", preferred = null))

        val crimson = updateWardrobePreferredLocal(initial, "linwan", "sig-crimson").single()
        assertEquals("sig-crimson", crimson.preferredChoice)
        assertTrue(crimson.items.first { it.signature == "sig-crimson" }.isPreferred)
        assertFalse(crimson.items.first { it.isBase }.isPreferred)

        val base = updateWardrobePreferredLocal(listOf(crimson), "linwan", StageSettings.BASE_OUTFIT_CHOICE).single()
        assertEquals(StageSettings.BASE_OUTFIT_CHOICE, base.preferredChoice)
        assertTrue(base.items.first { it.isBase }.isPreferred)
        assertFalse(base.items.first { it.signature == "sig-crimson" }.isPreferred)

        val auto = updateWardrobePreferredLocal(listOf(base), "linwan", null).single()
        assertNull(auto.preferredChoice)
        assertTrue(auto.items.none { it.isPreferred })
    }

    @Test
    fun persistWardrobeOutfitChoiceWritesPreferredSignatureAndReturnsNotice() = runTest {
        val context = mockk<Context>()
        every { context.getString(R.string.wc_outfit_switched_notice) } returns "switched"
        every { context.getString(R.string.wc_outfit_reset_notice) } returns "reset"
        val repo = mockk<NovelStageRepository>()
        coEvery { repo.setPreferredOutfit(any(), any(), any()) } just runs

        assertEquals("switched", persistWardrobeOutfitChoice(context, repo, 7L, "linwan", "sig-crimson"))
        assertEquals("switched", persistWardrobeOutfitChoice(context, repo, 7L, "linwan", StageSettings.BASE_OUTFIT_CHOICE))
        assertEquals("reset", persistWardrobeOutfitChoice(context, repo, 7L, "linwan", null))

        coVerify(exactly = 1) { repo.setPreferredOutfit(7L, "linwan", "sig-crimson") }
        coVerify(exactly = 1) { repo.setPreferredOutfit(7L, "linwan", StageSettings.BASE_OUTFIT_CHOICE) }
        coVerify(exactly = 1) { repo.setPreferredOutfit(7L, "linwan", null) }
    }

    @Test
    fun executeWardrobeOutfitDrawReportsSuccessEmptyAndFailure() = runTest {
        val context = mockk<Context>()
        every { context.getString(R.string.wc_outfit_draw_done) } returns "done"
        every { context.getString(R.string.wc_outfit_draw_empty) } returns "empty"
        val repo = mockk<NovelStageRepository>()
        val pending = NovelPendingOutfit("linwan", "林晚", 2, "rain cloak", "墨青雨披", "sig-rain")

        coEvery { repo.confirmOutfitSprite(7L, pending) } returns NovelStageArtRunResult(1, emptyList())
        assertEquals(WardrobeDrawOutcome(notice = "done"), executeWardrobeOutfitDraw(context, repo, 7L, pending))

        coEvery { repo.confirmOutfitSprite(7L, pending) } returns NovelStageArtRunResult(0, emptyList())
        assertEquals(WardrobeDrawOutcome(notice = "empty"), executeWardrobeOutfitDraw(context, repo, 7L, pending))

        coEvery { repo.confirmOutfitSprite(7L, pending) } returns NovelStageArtRunResult(0, listOf("新服装" to "timeout"))
        assertEquals(WardrobeDrawOutcome(error = "timeout"), executeWardrobeOutfitDraw(context, repo, 7L, pending))
    }

    @Test
    fun unifiedCardSharesSameWardrobeAggregationAndBaseResolutionAsVn() {
        val marksJson = NovelMarksCodec.encode(
            NovelMarkResult(
                lines = mapOf(1 to listOf(NovelQuoteMark("林晚", "微笑"), NovelQuoteMark("林晚", "点头"))),
                places = emptyList(),
                cast = emptyList(),
                cg = null,
                outfits = listOf(
                    NovelOutfitChange("林晚", "crimson gown", "绯红礼服"),
                    NovelOutfitChange("林晚", "rain cloak", "墨青雨披")
                )
            )
        )
        val entities = listOf(
            ChapterStageMarkEntity(
                bookId = 1L, chapterIndex = 1, sourceRevision = "rev",
                status = NovelMarkDirector.STATUS_DONE, error = null,
                marksJson = marksJson, cgIllustrationId = null, updatedAt = 1L
            )
        )
        val sigCrimson = outfitSignature("linwan", "crimson gown")
        val baseSprite = StageArtAssetEntity(1L, NovelStageRepository.ASSET_SPRITE, "林晚", 10L, "white dress", 1L)
        val drawnOutfit = StageArtAssetEntity(
            1L, NovelStageRepository.ASSET_SPRITE_OUTFIT, "linwan@1#$sigCrimson", 11L, "1|$sigCrimson|crimson gown", 2L
        )
        val images = mapOf(
            10L to IllustrationEntity(id = 10L, bookId = 1L, imagePath = "/tmp/base.png", prompt = "base", createdAt = 1L),
            11L to IllustrationEntity(id = 11L, bookId = 1L, imagePath = "/tmp/crimson.png", prompt = "crimson", createdAt = 2L)
        )
        val wardrobe = buildCharacterWardrobe(
            bookId = 1L,
            marksEntities = entities,
            validAssets = listOf(baseSprite, drawnOutfit),
            validImages = images,
            preferredOutfits = mapOf("1:linwan" to sigCrimson),
            protagonistKeys = setOf("linwan"),
            findBaseSprite = { baseSprite },
            resolveCast = { _, _ -> WardrobeCastKey("linwan", "林晚", "white dress") }
        )
        val cards = applyWardrobeToCards(listOf(sampleCard("linwan", "林晚")), wardrobe)
        val attached = cards.single().wardrobeEntry!!
        assertEquals(3, attached.items.size)
        assertEquals(2, attached.drawnCount)
        assertEquals(1, attached.undrawnCount)
        assertTrue(attached.items.first { it.signature == sigCrimson }.isPreferred)
        assertNull(resolvePreferredOutfitAsset(listOf(drawnOutfit), "linwan", 1, StageSettings.BASE_OUTFIT_CHOICE))
        assertEquals(drawnOutfit, resolvePreferredOutfitAsset(listOf(drawnOutfit), "linwan", 1, sigCrimson))
    }
}
