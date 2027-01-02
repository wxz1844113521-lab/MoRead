package com.mozhi.reader.core.speech

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceEnhancementProfileTest {

    @get:Rule
    val temporary = TemporaryFolder()

    @After
    fun tearDown() {
        ActiveTheaterVoicePrefs.reset()
    }

    @Test
    fun fourProfilesHaveDistinctBoundedFiveBandCurves() {
        val profiles = VoiceEnhancementProfile.entries
        assertEquals(
            listOf(
                VoiceEnhancementProfile.ORIGINAL,
                VoiceEnhancementProfile.WARM,
                VoiceEnhancementProfile.CRISP,
                VoiceEnhancementProfile.NEAR_EAR
            ),
            profiles
        )
        profiles.forEach { profile ->
            val bands = VoiceDspCurves.eqBandsFor(profile)
            assertEquals("Expected 5 bands for $profile", 5, bands.size)
            bands.forEach { band ->
                assertTrue(
                    "Gain out of safe bounds for $profile @ ${band.centerFreqHz}Hz: ${band.gainDb}",
                    band.gainDb in -VoiceDspCurves.MAX_ABS_EQ_GAIN_DB..VoiceDspCurves.MAX_ABS_EQ_GAIN_DB
                )
            }
            for (i in 0 until bands.lastIndex) {
                assertTrue(
                    "Cutoff frequencies must strictly increase",
                    bands[i].cutoffFreqHz < bands[i + 1].cutoffFreqHz
                )
            }
        }
        val warm = VoiceDspCurves.eqBandsFor(VoiceEnhancementProfile.WARM)
        val crisp = VoiceDspCurves.eqBandsFor(VoiceEnhancementProfile.CRISP)
        val nearEar = VoiceDspCurves.eqBandsFor(VoiceEnhancementProfile.NEAR_EAR)

        // WARM lifts low-mid warmth and softens harsh highs.
        assertTrue(warm[0].gainDb > 0f && warm[1].gainDb > 0f && warm[4].gainDb < 0f)
        // CRISP cuts low-mid mud and lifts diction clarity.
        assertTrue(crisp[1].gainDb < 0f && crisp[3].gainDb > 0f)
        // NEAR_EAR lifts close body and presence while controlling 8kHz sibilance.
        assertTrue(nearEar[0].gainDb > 0f && nearEar[3].gainDb > 0f && nearEar[4].gainDb < 0f)
    }

    @Test
    fun originalProfileBypassesColorationWhileKeepingLevelingIndependent() {
        val originalWithLeveling = VoiceDspCurves.paramsFor(
            profile = VoiceEnhancementProfile.ORIGINAL,
            loudnessLeveling = true
        )
        assertFalse(originalWithLeveling.hasEqColoration)
        assertFalse(originalWithLeveling.isBypassed)
        assertEquals(0f, originalWithLeveling.preGainDb, 0.0001f)
        assertTrue(originalWithLeveling.targetGainDb > 0f)
        assertTrue(originalWithLeveling.targetGainMb > 0)

        val pureBypass = VoiceDspCurves.paramsFor(
            profile = VoiceEnhancementProfile.ORIGINAL,
            loudnessLeveling = false
        )
        assertFalse(pureBypass.hasEqColoration)
        assertTrue(pureBypass.isBypassed)
        assertEquals(0f, pureBypass.targetGainDb, 0.0001f)
        assertEquals(0, pureBypass.targetGainMb)

        val warm = VoiceDspCurves.paramsFor(
            profile = VoiceEnhancementProfile.WARM,
            loudnessLeveling = true
        )
        assertTrue(warm.hasEqColoration)
        assertFalse(warm.isBypassed)
        assertTrue("Boosting EQ should apply negative headroom pre-gain", warm.preGainDb < 0f)
        assertTrue(warm.limiter.thresholdDb <= 0f)
        assertTrue(warm.limiter.ratio >= 1f)
    }

    @Test
    fun fromStoredFallsBackToOriginalForUnknownValues() {
        assertEquals(VoiceEnhancementProfile.ORIGINAL, VoiceEnhancementProfile.fromStored(null))
        assertEquals(VoiceEnhancementProfile.ORIGINAL, VoiceEnhancementProfile.fromStored(""))
        assertEquals(VoiceEnhancementProfile.ORIGINAL, VoiceEnhancementProfile.fromStored("BASS_BOOST"))
        assertEquals(VoiceEnhancementProfile.WARM, VoiceEnhancementProfile.fromStored("WARM"))
        assertEquals(VoiceEnhancementProfile.CRISP, VoiceEnhancementProfile.fromStored("CRISP"))
        assertEquals(VoiceEnhancementProfile.NEAR_EAR, VoiceEnhancementProfile.fromStored("NEAR_EAR"))
    }

    @Test
    fun legacyBandInterpolationClampsToHardwareLimits() {
        assertEquals(
            0.toShort(),
            VoiceDspCurves.mapGainToLegacyBandLevelMb(1000, VoiceEnhancementProfile.ORIGINAL, -1500, 1500)
        )
        val warmLow = VoiceDspCurves.mapGainToLegacyBandLevelMb(120, VoiceEnhancementProfile.WARM, -1500, 1500)
        val warmHigh = VoiceDspCurves.mapGainToLegacyBandLevelMb(8000, VoiceEnhancementProfile.WARM, -1500, 1500)
        assertEquals(250.toShort(), warmLow)
        assertEquals((-200).toShort(), warmHigh)

        // Tight device bounds clamp without overflow.
        val clamped = VoiceDspCurves.mapGainToLegacyBandLevelMb(3500, VoiceEnhancementProfile.CRISP, -100, 100)
        assertEquals(100.toShort(), clamped)
    }

    @Test
    fun parseTagBlocklistHandlesMixedSeparatorsAndDeduplicates() {
        val parsed = VoiceDspCurves.parseTagBlocklist("大笑, 嘶吼，抽泣、大笑;\n叹气；\r\n  whisper  , ")
        assertEquals(listOf("大笑", "嘶吼", "抽泣", "叹气", "whisper"), parsed)
        assertEquals(emptyList<String>(), VoiceDspCurves.parseTagBlocklist("  , ， \n "))
        assertEquals(listOf("大笑", "Whisper"), VoiceDspCurves.parseTagBlocklist("[大笑], 大笑, Whisper, whisper, []"))
    }

    @Test
    fun audioEffectBinderRejectsInvalidSessionIdsSafely() {
        val binder = VoiceAudioEffectBinder()
        assertFalse(VoiceAudioEffectBinder.isValidAudioSessionId(0))
        assertFalse(VoiceAudioEffectBinder.isValidAudioSessionId(-1))
        assertFalse(VoiceAudioEffectBinder.isValidAudioSessionId(Int.MIN_VALUE))
        assertTrue(VoiceAudioEffectBinder.isValidAudioSessionId(42))

        assertFalse(binder.attach(0, VoiceEnhancementProfile.WARM, true))
        assertFalse(binder.attach(-1, VoiceEnhancementProfile.CRISP, true))
        assertFalse(binder.apply(VoiceEnhancementProfile.NEAR_EAR, true))
        assertFalse(binder.isAttached)
        assertFalse(binder.usingDynamicsProcessing)

        // Release calls are safe and idempotent.
        binder.release(0)
        binder.release(99)
        binder.release()
        binder.release()
        assertFalse(binder.isAttached)
    }

    @Test
    fun theaterSettingsStoreDefaultsAndRoundTripsVoicePrefsAcrossReopen() = runBlocking {
        val file = File(temporary.root, "theater_dsp.preferences_pb")
        val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = TheaterSettingsStore(createDataStore(firstScope, file))
            val defaults = store.current()
            assertEquals(VoiceEnhancementProfile.ORIGINAL, defaults.voiceProfile)
            assertTrue(defaults.voiceLoudnessLeveling)
            assertEquals("", defaults.ttsTagBlocklist)
            assertTrue(defaults.fishHalfwidthPunctuation)

            store.setVoiceProfile(VoiceEnhancementProfile.NEAR_EAR)
            store.setVoiceLoudnessLeveling(false)
            store.setTtsTagBlocklist("  大笑, 嘶吼  ")
            store.setFishHalfwidthPunctuation(false)

            assertEquals(VoiceEnhancementProfile.NEAR_EAR, ActiveTheaterVoicePrefs.profile)
            assertFalse(ActiveTheaterVoicePrefs.loudnessLeveling)
            assertEquals("大笑, 嘶吼", ActiveTheaterVoicePrefs.ttsTagBlocklist)
            assertFalse(ActiveTheaterVoicePrefs.fishHalfwidthPunctuation)
        } finally {
            firstScope.coroutineContext.job.cancelAndJoin()
        }

        // Reset snapshot to prove cold reopen reads persisted DataStore values.
        ActiveTheaterVoicePrefs.reset()
        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val reopened = TheaterSettingsStore(createDataStore(secondScope, file))
            val loaded = reopened.current()
            assertEquals(VoiceEnhancementProfile.NEAR_EAR, loaded.voiceProfile)
            assertFalse(loaded.voiceLoudnessLeveling)
            assertEquals("大笑, 嘶吼", loaded.ttsTagBlocklist)
            assertFalse(loaded.fishHalfwidthPunctuation)

            assertEquals(VoiceEnhancementProfile.NEAR_EAR, ActiveTheaterVoicePrefs.profile)
            assertFalse(ActiveTheaterVoicePrefs.loudnessLeveling)
            assertEquals("大笑, 嘶吼", ActiveTheaterVoicePrefs.ttsTagBlocklist)
            assertFalse(ActiveTheaterVoicePrefs.fishHalfwidthPunctuation)
        } finally {
            secondScope.coroutineContext.job.cancelAndJoin()
        }
    }

    private fun createDataStore(scope: CoroutineScope, file: File) =
        PreferenceDataStoreFactory.create(
            storage = OkioStorage(
                FileSystem.SYSTEM,
                PreferencesSerializer,
                producePath = { file.absolutePath.toPath() }
            ),
            scope = scope
        )
}
