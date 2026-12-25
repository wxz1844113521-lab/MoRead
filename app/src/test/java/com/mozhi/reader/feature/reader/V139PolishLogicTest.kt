package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.core.novel.VnAutoAdvancePolicy
import com.mozhi.reader.core.speech.AmbientAudioCoordinator
import com.mozhi.reader.core.speech.AmbientOwner
import com.mozhi.reader.core.speech.PronunciationOverride
import com.mozhi.reader.core.speech.StageDuckingPolicy
import com.mozhi.reader.feature.characters.UnifiedCharacterCard
import com.mozhi.reader.feature.characters.dedupeCharacterSummary
import com.mozhi.reader.feature.characters.isEnglishOnlyAppearance
import com.mozhi.reader.feature.characters.resolveReadableCharacterSummary
import com.mozhi.reader.feature.reader.novelvn.VnTapZoneAction
import com.mozhi.reader.feature.reader.novelvn.vnTapZoneAction
import com.mozhi.reader.feature.settings.batchShouldPin
import com.mozhi.reader.feature.settings.invertVoiceSelection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V139PolishLogicTest {

    @After fun cleanup() {
        AmbientAudioCoordinator.resetForTest()
    }

    // 1. VN tap zone routing
    @Test fun vnTapZoneRoutesLeftEdgeToPreviousAndCenterRightToAdvance() {
        assertEquals(VnTapZoneAction.PREVIOUS, vnTapZoneAction(0f, 1000f))
        assertEquals(VnTapZoneAction.PREVIOUS, vnTapZoneAction(279f, 1000f))
        assertEquals(VnTapZoneAction.ADVANCE, vnTapZoneAction(280f, 1000f))
        assertEquals(VnTapZoneAction.ADVANCE, vnTapZoneAction(500f, 1000f))
        assertEquals(VnTapZoneAction.ADVANCE, vnTapZoneAction(950f, 1000f))
    }

    // 2. VN voice-follow waiting & prefetch
    @Test fun vnVoiceFollowWaitsUntilCurrentBeatFinishesAndPrefetchesNextTwo() {
        assertTrue(VnAutoAdvancePolicy.shouldWaitForVoice(true, true, "0:1", null, speechBusy = true))
        assertTrue(VnAutoAdvancePolicy.shouldWaitForVoice(true, true, "0:1", "0:0", speechBusy = false))
        assertFalse(VnAutoAdvancePolicy.shouldWaitForVoice(true, true, "0:1", "0:1", speechBusy = false))
        assertFalse(VnAutoAdvancePolicy.shouldWaitForVoice(true, false, "0:1", null, speechBusy = true))
        assertEquals(listOf(2, 3), VnAutoAdvancePolicy.prefetchIndices(1, 6, 2))
        assertEquals(listOf(5), VnAutoAdvancePolicy.prefetchIndices(4, 6, 2))
        assertEquals(emptyList<Int>(), VnAutoAdvancePolicy.prefetchIndices(5, 6, 2))
    }

    // 3. Ambient mutual exclusion & Stage speech ducking
    @Test fun ambientCoordinatorPreventsDualPlaybackAndStageDucksDuringSpeech() {
        var theaterYielded = 0
        var stageYielded = 0
        AmbientAudioCoordinator.registerTheater { theaterYielded++ }
        AmbientAudioCoordinator.registerStage { stageYielded++ }

        AmbientAudioCoordinator.acquire(AmbientOwner.THEATER)
        assertEquals(AmbientOwner.THEATER, AmbientAudioCoordinator.activeOwner)
        AmbientAudioCoordinator.acquire(AmbientOwner.STAGE)
        assertEquals(1, theaterYielded)
        assertEquals(AmbientOwner.STAGE, AmbientAudioCoordinator.activeOwner)
        AmbientAudioCoordinator.acquire(AmbientOwner.THEATER)
        assertEquals(1, stageYielded)
        AmbientAudioCoordinator.release(AmbientOwner.THEATER)
        assertEquals(AmbientOwner.NONE, AmbientAudioCoordinator.activeOwner)

        assertEquals(0f, StageDuckingPolicy.targetGain(false, true, false, false), 0.001f)
        assertEquals(0f, StageDuckingPolicy.targetGain(true, false, false, false), 0.001f)
        assertEquals(StageDuckingPolicy.SPEECH_DUCK_FACTOR, StageDuckingPolicy.targetGain(true, true, false, true), 0.001f)
        assertEquals(0.3f, StageDuckingPolicy.targetGain(true, true, true, false), 0.001f)
        assertEquals(1f, StageDuckingPolicy.targetGain(true, true, false, false), 0.001f)
    }

    // 4. Pronunciation override applies only to TTS copy
    @Test fun pronunciationOverrideReplacesLongestRulesWithoutMutatingInput() {
        val original = "重逢之时，乐曲响起。"
        val spoken = PronunciationOverride.apply(original, "重=chong\n乐曲=yuequ, 乐=le")
        assertEquals("chong逢之时，yuequ响起。", spoken)
        assertEquals("重逢之时，乐曲响起。", original)
        assertEquals(original, PronunciationOverride.apply(original, ""))
    }

    // 5. Voice library batch helpers
    @Test fun voiceBatchInvertAndPinDirectionWork() {
        val visible = setOf(1L, 2L, 3L)
        assertEquals(setOf(2L, 3L, 9L), invertVoiceSelection(visible, setOf(1L, 9L)))
        assertTrue(batchShouldPin(listOf(true, false)))
        assertFalse(batchShouldPin(listOf(true, true)))
    }

    // 6. Inline art style-change detector & targeted tweak advice
    @Test fun inlineArtDetectsStyleChangeAndLocksStyleOnLocalTweaks() {
        assertTrue(ReaderInlineArtPrompts.isStyleChangeInstruction("换画风：水墨"))
        assertFalse(ReaderInlineArtPrompts.isStyleChangeInstruction("换表情：微笑"))
        val localAdvice = ReaderInlineArtPrompts.tweakAdvice("换表情：微笑", "雪夜廊下")
        assertTrue(localAdvice.contains("严禁改写或丢弃原有画风"))
    }

    // 7. Character card dedupe, English-only detection & unbound voice flag
    @Test fun characterSummaryDedupesOverlapAndPrefersChineseAndFlagsUnboundVoice() {
        val dup = dedupeCharacterSummary("裙摆下可见白色绸丝凤纹绣鞋", "裙摆下可见白色绸丝凤纹绣鞋")
        assertEquals("裙摆下可见白色绸丝凤纹绣鞋", dup)
        val contained = dedupeCharacterSummary("银发蓝眸，裙摆下可见白色绸丝凤纹绣鞋", "裙摆下可见白色绸丝凤纹绣鞋")
        assertEquals("银发蓝眸，裙摆下可见白色绸丝凤纹绣鞋", contained)
        assertTrue(isEnglishOnlyAppearance("1girl, silver hair, white robe"))
        assertFalse(isEnglishOnlyAppearance("银发少女, white robe"))
        assertEquals(
            "银发少女，白袍",
            resolveReadableCharacterSummary("1girl, silver hair", "", "银发少女，白袍", "")
        )
        val unbound = UnifiedCharacterCard(
            characterKey = "c1", name = "林晚", aliases = "", gender = "FEMALE",
            permanentAppearance = "", defaultOutfit = "", outfitCleared = false,
            legacyAppearance = "", appearanceLocked = false, confirmed = true,
            sinceChapter = 0, referenceIds = emptyList(), primaryImagePath = null,
            looksCount = 0, voiceEngine = "AI", voiceId = "", voiceLabel = "未绑定声线",
            audiobookRoleId = null
        )
        assertTrue(unbound.isVoiceUnbound)
        assertFalse(unbound.copy(voiceId = "voice-1").isVoiceUnbound)
        assertFalse(unbound.copy(voiceEngine = "SYSTEM").isVoiceUnbound)
    }
}
