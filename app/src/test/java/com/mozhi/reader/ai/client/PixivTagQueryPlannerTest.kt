package com.mozhi.reader.ai.client

import com.mozhi.reader.core.media.ImagePurpose
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivRatingMode
import com.mozhi.reader.core.media.PixivShotKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PixivTagQueryPlannerTest {

    @Test
    fun extractsJapaneseCoreTagsFromEnglishDanbooruAndStripsNoise() {
        val planned = PixivTagQueryPlanner.plan(
            prompt = "masterpiece, best quality, absurdres, 1girl, reading, book, study, warm_lighting, detailed_background",
            settings = PixivCompanionSettings()
        )
        assertEquals(PixivShotKind.NORMAL, planned.shotKind)
        assertEquals(PixivRatingMode.SAFE, planned.effectiveMode)
        assertTrue(planned.coreTags.size in 1..3)
        assertTrue("読書" in planned.coreTags)
        assertTrue("書斎" in planned.coreTags)
        assertFalse(planned.searchWord.contains("masterpiece"))
        assertFalse(planned.searchWord.contains("absurdres"))
    }

    @Test
    fun extractsJapaneseTagsFromChineseSceneDescription() {
        val planned = PixivTagQueryPlanner.plan(
            prompt = "银发少女在雨夜的咖啡馆窗边微笑看书",
            settings = PixivCompanionSettings()
        )
        assertEquals(PixivShotKind.NORMAL, planned.shotKind)
        assertTrue(planned.coreTags.size in 1..3)
        assertTrue(planned.coreTags.any { it in setOf("カフェ", "雨", "読書", "銀髪", "窓", "笑顔") })
    }

    @Test
    fun preservesDirectJapaneseTagsWithKana() {
        val planned = PixivTagQueryPlanner.plan(
            prompt = "カフェ, ロングヘア, 夕暮れ",
            settings = PixivCompanionSettings()
        )
        assertTrue("カフェ" in planned.coreTags)
        assertTrue("ロングヘア" in planned.coreTags)
    }

    @Test
    fun classifiesEmptySceneAndAppliesPurificationTokens() {
        val planned = PixivTagQueryPlanner.plan(
            prompt = "1girl, night sky, rainy street, no humans",
            settings = PixivCompanionSettings(scenePurify = true),
            purpose = ImagePurpose.BACKGROUND
        )
        assertEquals(PixivShotKind.SCENE, planned.shotKind)
        assertFalse("女の子" in planned.coreTags)
        assertTrue(Regex("(風景|背景|誰もいない|夜景|自然)").containsMatchIn(planned.searchWord))
        assertTrue(planned.searchWord.contains("-1girl"))
        assertTrue(planned.searchWord.contains("-女の子"))

        val cafeScene = PixivTagQueryPlanner.plan(
            prompt = "cafe",
            settings = PixivCompanionSettings(scenePurify = true),
            purpose = ImagePurpose.BACKGROUND
        )
        assertTrue(cafeScene.searchWord.contains("風景"))
    }

    @Test
    fun scenePurifyOffSkipsExclusionSuffix() {
        val planned = PixivTagQueryPlanner.plan(
            prompt = "empty night street",
            settings = PixivCompanionSettings(scenePurify = false),
            purpose = ImagePurpose.BACKGROUND
        )
        assertEquals(PixivShotKind.SCENE, planned.shotKind)
        assertFalse(planned.searchWord.contains("-1girl"))
    }

    @Test
    fun classifiesIntimateCgAppliesExcludesAndRespectsCgForceR18() {
        val planned = PixivTagQueryPlanner.plan(
            prompt = "couple kissing in bedroom, intimate embrace",
            settings = PixivCompanionSettings(mode = PixivRatingMode.SAFE, cgForceR18 = true),
            purpose = ImagePurpose.CG,
            nsfw = true
        )
        assertEquals(PixivShotKind.CG, planned.shotKind)
        assertEquals(PixivRatingMode.R18, planned.effectiveMode)
        assertEquals("R-18", planned.coreTags.first())
        assertTrue(planned.searchWord.contains("-立ち絵"))
        assertTrue(planned.searchWord.contains("-落書き"))
        assertTrue(planned.searchWord.contains("-漫画"))
    }

    @Test
    fun fallsBackGracefullyWhenPromptHasUnknownEnglishWords() {
        val planned = PixivTagQueryPlanner.plan(
            prompt = "zzzyyyxxx unknownword qwerty",
            settings = PixivCompanionSettings()
        )
        assertEquals(listOf("女の子"), planned.coreTags)

        val sceneFallback = PixivTagQueryPlanner.plan(
            prompt = "zzzyyyxxx",
            settings = PixivCompanionSettings(),
            purpose = ImagePurpose.BACKGROUND
        )
        assertEquals("風景", sceneFallback.coreTags.first())
    }

    @Test
    fun masksAndScrubsPhpSessIdWithoutLeakingSecret() {
        val cookie = "12345678_AbCdEfGhIjKlMnOpQrSt"
        val masked = PixivCompanionSettings.maskPhpSessId(cookie)
        assertEquals("12345678_••••QrSt", masked)
        assertEquals("12345678", PixivCompanionSettings.extractUserId(cookie))

        val scrubbed = PixivCompanionSettings.scrubCookieSecret("failed with $cookie and AbCdEfGhIjKlMnOpQrSt", cookie)
        assertFalse(scrubbed.contains("AbCdEfGhIjKlMnOpQrSt"))
        assertFalse(scrubbed.contains(cookie))
    }

    @Test
    fun filtersBlockedAiMangaUgoiraAndPurifiesSceneAndCgPools() {
        val items = listOf(
            PixivIllustItem(id = "1", tags = listOf("風景", "夜景"), illustType = 0, aiType = 1, regularUrl = "https://i.pximg.net/1.jpg"),
            PixivIllustItem(id = "2", tags = listOf("女の子", "夜景"), illustType = 0, aiType = 1, regularUrl = "https://i.pximg.net/2.jpg"),
            PixivIllustItem(id = "3", tags = listOf("風景", "漫画"), illustType = 1, aiType = 1, regularUrl = "https://i.pximg.net/3.jpg"),
            PixivIllustItem(id = "4", tags = listOf("風景"), illustType = 2, aiType = 2, regularUrl = "https://i.pximg.net/4.jpg"),
            PixivIllustItem(id = "5", tags = listOf("R-18G", "風景"), illustType = 0, aiType = 1, regularUrl = "https://i.pximg.net/5.jpg")
        )
        val settings = PixivCompanionSettings(
            aiFilter = com.mozhi.reader.core.media.PixivAiFilter.HIDE_AI,
            hideManga = true,
            hideUgoira = true,
            scenePurify = true
        )
        val sceneFiltered = PixivPoolProcessor.filterItems(items, settings, PixivShotKind.SCENE)
        assertEquals(listOf("1"), sceneFiltered.map { it.id })

        val cgItems = listOf(
            PixivIllustItem(id = "10", tags = listOf("一枚絵", "逆光"), regularUrl = "https://i.pximg.net/10.jpg"),
            PixivIllustItem(id = "11", tags = listOf("立ち絵"), regularUrl = "https://i.pximg.net/11.jpg")
        )
        val cgFiltered = PixivPoolProcessor.filterItems(cgItems, settings, PixivShotKind.CG)
        assertEquals(listOf("10"), cgFiltered.map { it.id })
    }

    @Test
    fun relaxToPrimaryTagKeepsR18AndReducesCoreTags() {
        val settings = PixivCompanionSettings(mode = PixivRatingMode.SAFE)
        val normal = PixivPlannedQuery(
            coreTags = listOf("カフェ", "雨", "読書"),
            searchWord = "カフェ 雨 読書",
            shotKind = PixivShotKind.NORMAL,
            effectiveMode = PixivRatingMode.SAFE
        )
        val relaxedNormal = PixivTagQueryPlanner.relaxToPrimaryTag(normal, settings)
        assertEquals(listOf("カフェ"), relaxedNormal?.coreTags)
        assertEquals(PixivRatingMode.SAFE, relaxedNormal?.effectiveMode)

        val r18 = PixivPlannedQuery(
            coreTags = listOf("R-18", "カフェ", "雨"),
            searchWord = "R-18 カフェ 雨 -立ち絵 -落書き -漫画 -4コマ",
            shotKind = PixivShotKind.CG,
            effectiveMode = PixivRatingMode.R18
        )
        val relaxedR18 = PixivTagQueryPlanner.relaxToPrimaryTag(r18, settings)
        assertEquals(listOf("R-18", "カフェ"), relaxedR18?.coreTags)
        assertEquals(PixivRatingMode.R18, relaxedR18?.effectiveMode)
        assertEquals("R-18 カフェ -立ち絵 -落書き -漫画 -4コマ", relaxedR18?.searchWord)

        // Already minimal tags cannot be relaxed further.
        assertEquals(null, PixivTagQueryPlanner.relaxToPrimaryTag(relaxedNormal!!, settings))
        assertEquals(null, PixivTagQueryPlanner.relaxToPrimaryTag(relaxedR18!!, settings))
    }
}
