package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.BuiltinMultiShotPlanner
import com.mozhi.reader.ai.illustrationv2.BuiltinPlanRequest
import com.mozhi.reader.core.illustrationv2.host.HighFidelityPromptSupport
import com.mozhi.reader.core.media.ChapterNsfwMode
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterNsfwAndCompositionUpgradeTest {

    @Test fun chapterNsfwDetectorAvoidsFalsePositivesOnOrdinaryChapters() {
        val ordinary = """
            雨停了，青石板街泛着微光。林清欢握紧长剑，目光穿过茶楼二层雕花木窗，
            望着远处逐渐逼近的马车。她轻轻叹了口气，转身向同伴低声交代今夜的路线。
        """.trimIndent()
        val result = ChapterNsfwDetector.detect(ordinary, "第12章 雨夜茶楼")
        assertFalse(result.isNsfw)
        assertEquals(0, result.score)
        assertFalse(ChapterNsfwDetector.resolveChapterNsfw(ChapterNsfwMode.AUTO_DETECT, ordinary))
        assertTrue(ChapterNsfwDetector.resolveChapterNsfw(ChapterNsfwMode.ALWAYS_ON, ordinary))
        assertFalse(ChapterNsfwDetector.resolveChapterNsfw(ChapterNsfwMode.OFF, ordinary))
    }

    @Test fun chapterNsfwDetectorIdentifiesExplicitAndIntimateChaptersInChineseAndEnglish() {
        val explicitZh = "红烛摇曳间，她褪去衣衫，两人赤身裸体相拥在锦被之中，低声娇喘。"
        val zhResult = ChapterNsfwDetector.detect(explicitZh)
        assertTrue(zhResult.isNsfw)
        assertTrue(zhResult.score >= ChapterNsfwDetector.DEFAULT_THRESHOLD)

        val moderateZh = "薄纱睡衣滑落肩头，她香肩半露，滚烫的唇贴近锁骨，锦被间满是暧昧气息与喘息。"
        assertTrue(ChapterNsfwDetector.detect(moderateZh).isNsfw)
        assertFalse(ChapterNsfwDetector.resolveChapterNsfw(ChapterNsfwMode.OFF, explicitZh))

        val explicitEn = "Under the dim bedside lamp, she stood topless beside the tangled sheets in an intimate embrace."
        assertTrue(ChapterNsfwDetector.detect(explicitEn).isNsfw)
    }

    @Test fun uncensoredSettingsStorePersistsChapterNsfwModeInMemory() = runBlocking {
        val store = UncensoredPromptSettingsStore.inMemory()
        assertEquals(ChapterNsfwMode.AUTO_DETECT, store.current().chapterNsfwMode)
        store.setChapterNsfwMode(ChapterNsfwMode.ALWAYS_ON)
        assertEquals(ChapterNsfwMode.ALWAYS_ON, store.current().chapterNsfwMode)
        store.setChapterNsfwMode(ChapterNsfwMode.OFF)
        assertEquals(ChapterNsfwMode.OFF, store.current().chapterNsfwMode)
    }

    @Test fun builtinPlannerAndDirectorPresetsEnforceCompositionDiversityAndNsfwGuidance() {
        val tagMessages = BuiltinMultiShotPlanner.buildMessages(
            BuiltinPlanRequest(
                text = "她回眸望向窗外骤雨。",
                imageLimit = 3,
                useTags = true,
                isNsfw = true,
                previousCompositions = listOf("close-up / side view", "wide shot / from below")
            )
        )
        val systemTag = tagMessages.first().content
        val userTag = tagMessages.last().content
        assertTrue(systemTag.contains("over-the-shoulder"))
        assertTrue(systemTag.contains("avoid default front-facing standing poses"))
        assertTrue(systemTag.contains("Uncensored NSFW chapter mode"))
        assertTrue(userTag.contains("close-up / side view"))
        assertTrue(userTag.contains("wide shot / from below"))

        val naturalMessages = BuiltinMultiShotPlanner.buildMessages(
            BuiltinPlanRequest(text = "Rain fell outside.", imageLimit = 2, useTags = false, isNsfw = false)
        )
        assertTrue(naturalMessages.first().content.contains("avoid repetitive front-facing standing portraits"))

        val builtInDirectors = DirectorPresets.builtIn()
        assertEquals(2, builtInDirectors.size)
        builtInDirectors.forEach { preset ->
            assertTrue(preset.systemPrompt.contains("Dynamic composition"))
            assertTrue(preset.systemPrompt.contains("Avoid default front-facing standing poses"))
        }
    }

    @Test fun highFidelityBoostsSamplingStepsSafelyWithoutMutatingGlobalSettings() {
        val freeLocked = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            model = "nai-diffusion-4-5-full",
            steps = 26,
            scale = 5.5f,
            sampler = "k_euler_ancestral",
            freeTierOnly = true
        )
        val freeBoosted = HighFidelityPromptSupport.enhanceGenerationParameters(null, freeLocked)
        assertEquals(ImageApiSettingsStore.FREE_TIER_MAX_STEPS, freeBoosted?.steps)
        assertEquals(26, freeLocked.steps)

        val unlocked = freeLocked.copy(freeTierOnly = false, steps = 28)
        val paidBoosted = HighFidelityPromptSupport.enhanceGenerationParameters(null, unlocked)
        assertEquals(32, paidBoosted?.steps)

        val gemini = ImageApiSettings(
            provider = ImageApiProvider.GEMINI,
            model = "gemini-2.5-flash-image",
            aspectRatio = "2:3"
        )
        assertNull(HighFidelityPromptSupport.enhanceGenerationParameters(null, gemini))
        assertTrue(HighFidelityPromptSupport.buildGuidance(useTags = true).contains("高还原精画模式"))
        assertTrue(HighFidelityPromptSupport.buildGuidance(useTags = false).contains("高还原精画模式"))
    }
}
