package com.mozhi.reader.core.speech

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import androidx.annotation.RequiresApi
import java.util.Collections
import java.util.WeakHashMap

/**
 * Lightweight, non-invasive local audio effect binder attached to a [android.media.MediaPlayer]'s
 * `audioSessionId`.
 *
 * - On Android 9+ (API 28+), uses [DynamicsProcessing] (5-band PreEQ + input gain + soft Limiter).
 * - Falls back gracefully to [Equalizer] + [LoudnessEnhancer] on API 26–27 or unsupported ROMs.
 * - Every native audiofx operation is wrapped in `runCatching` so playback always proceeds cleanly.
 * - Supports live preset switching without rebuilding the underlying player.
 */
class VoiceAudioEffectBinder {
    private val lock = Any()
    private var attachedSessionId: Int = 0
    private var dynamicsHandle: Any? = null
    private var legacyEqualizer: Equalizer? = null
    private var legacyEnhancer: LoudnessEnhancer? = null

    val isAttached: Boolean
        get() = synchronized(lock) { attachedSessionId > 0 && hasActiveBackendLocked() }

    val usingDynamicsProcessing: Boolean
        get() = synchronized(lock) { dynamicsHandle != null }

    /**
     * Attaches (or re-applies) voice enhancement to [audioSessionId].
     * Returns `false` safely when the session ID is invalid, DSP is bypassed, or the device
     * rejects effect creation.
     */
    fun attach(
        audioSessionId: Int,
        profile: VoiceEnhancementProfile = ActiveTheaterVoicePrefs.profile,
        loudnessLeveling: Boolean = ActiveTheaterVoicePrefs.loudnessLeveling
    ): Boolean {
        if (!isValidAudioSessionId(audioSessionId)) return false
        val params = VoiceDspCurves.paramsFor(profile, loudnessLeveling)
        synchronized(lock) {
            if (attachedSessionId == audioSessionId && hasActiveBackendLocked()) {
                return applyParamsLocked(params)
            }
            releaseLocked()
            attachedSessionId = audioSessionId
            if (params.isBypassed) {
                register(this)
                return false
            }
            val created = createAndApplyLocked(audioSessionId, params)
            if (created) {
                register(this)
            } else {
                releaseLocked()
                unregister(this)
            }
            return created
        }
    }

    /** Updates active audio effects in place without recreating the MediaPlayer. */
    fun apply(
        profile: VoiceEnhancementProfile = ActiveTheaterVoicePrefs.profile,
        loudnessLeveling: Boolean = ActiveTheaterVoicePrefs.loudnessLeveling
    ): Boolean {
        val params = VoiceDspCurves.paramsFor(profile, loudnessLeveling)
        synchronized(lock) {
            val session = attachedSessionId
            if (!isValidAudioSessionId(session)) return false
            if (hasActiveBackendLocked()) {
                return applyParamsLocked(params)
            }
            if (params.isBypassed) return false
            return createAndApplyLocked(session, params)
        }
    }

    /** Deterministically releases native audiofx resources. Safe to call multiple times. */
    fun release() {
        synchronized(lock) {
            releaseLocked()
        }
        unregister(this)
    }

    /**
     * Releases native resources only when this binder is still attached to [expectedSessionId].
     * Prevents a late completion/error callback from tearing down a newer player's effect.
     */
    fun release(expectedSessionId: Int) {
        if (!isValidAudioSessionId(expectedSessionId)) return
        var released = false
        synchronized(lock) {
            if (attachedSessionId == expectedSessionId) {
                releaseLocked()
                released = true
            }
        }
        if (released) unregister(this)
    }

    private fun hasActiveBackendLocked(): Boolean =
        dynamicsHandle != null || legacyEqualizer != null || legacyEnhancer != null

    private fun createAndApplyLocked(sessionId: Int, params: VoiceDspParams): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val dp = DynamicsProcessingAdapter.create(sessionId, params)
            if (dp != null) {
                dynamicsHandle = dp
                return true
            }
        }
        return createLegacyLocked(sessionId, params)
    }

    private fun applyParamsLocked(params: VoiceDspParams): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val dp = dynamicsHandle
            if (dp != null) {
                return DynamicsProcessingAdapter.apply(dp, params)
            }
        }
        return applyLegacyLocked(params)
    }

    private fun createLegacyLocked(sessionId: Int, params: VoiceDspParams): Boolean {
        val eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
        val enhancer = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
        if (eq == null && enhancer == null) return false
        legacyEqualizer = eq
        legacyEnhancer = enhancer
        val ok = applyLegacyLocked(params)
        if (!ok) {
            eq?.runCatching { release() }
            enhancer?.runCatching { release() }
            legacyEqualizer = null
            legacyEnhancer = null
        }
        return ok
    }

    private fun applyLegacyLocked(params: VoiceDspParams): Boolean {
        var appliedAny = false
        legacyEqualizer?.let { eq ->
            runCatching {
                if (params.hasEqColoration) {
                    val range = eq.bandLevelRange
                    val minMb = range?.getOrNull(0)?.toInt() ?: -1500
                    val maxMb = range?.getOrNull(1)?.toInt() ?: 1500
                    val count = eq.numberOfBands.toInt()
                    for (idx in 0 until count) {
                        val band = idx.toShort()
                        val freqHz = eq.getCenterFreq(band) / 1000
                        val level = VoiceDspCurves.mapGainToLegacyBandLevelMb(
                            freqHz = freqHz,
                            profile = params.profile,
                            minLevelMb = minMb,
                            maxLevelMb = maxMb
                        )
                        eq.setBandLevel(band, level)
                    }
                    if (eq.setEnabled(true) == AudioEffect.SUCCESS) appliedAny = true
                } else {
                    val count = eq.numberOfBands.toInt()
                    for (idx in 0 until count) {
                        eq.setBandLevel(idx.toShort(), 0.toShort())
                    }
                    eq.setEnabled(false)
                    appliedAny = true
                }
            }
        }
        legacyEnhancer?.let { enhancer ->
            runCatching {
                enhancer.setTargetGain(params.targetGainMb)
                val enable = params.loudnessLeveling && params.targetGainMb > 0
                val status = enhancer.setEnabled(enable)
                if (!enable || status == AudioEffect.SUCCESS) appliedAny = true
            }
        }
        return appliedAny
    }

    private fun releaseLocked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            dynamicsHandle?.let(DynamicsProcessingAdapter::release)
        }
        dynamicsHandle = null
        legacyEqualizer?.runCatching { release() }
        legacyEqualizer = null
        legacyEnhancer?.runCatching { release() }
        legacyEnhancer = null
        attachedSessionId = 0
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private object DynamicsProcessingAdapter {
        private const val CHANNEL_COUNT = 2
        private const val BAND_COUNT = 5

        fun create(sessionId: Int, params: VoiceDspParams): Any? {
            var created: DynamicsProcessing? = null
            return try {
                val preEq = buildPreEq(params)
                val limiter = buildLimiter(params)
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    CHANNEL_COUNT,
                    true,
                    BAND_COUNT,
                    false,
                    0,
                    false,
                    0,
                    true
                )
                    .setInputGainAllChannelsTo(params.totalInputGainDb)
                    .setPreEqAllChannelsTo(preEq)
                    .setLimiterAllChannelsTo(limiter)
                    .build()
                val dp = DynamicsProcessing(0, sessionId, cfg)
                created = dp
                val enable = !params.isBypassed
                val status = dp.setEnabled(enable)
                if (enable && status != AudioEffect.SUCCESS) {
                    dp.runCatching { release() }
                    null
                } else {
                    dp
                }
            } catch (_: Throwable) {
                created?.runCatching { release() }
                null
            }
        }

        fun apply(handle: Any, params: VoiceDspParams): Boolean = runCatching {
            val dp = handle as? DynamicsProcessing ?: return false
            dp.setInputGainAllChannelsTo(params.totalInputGainDb)
            dp.setPreEqAllChannelsTo(buildPreEq(params))
            dp.setLimiterAllChannelsTo(buildLimiter(params))
            val enable = !params.isBypassed
            val status = dp.setEnabled(enable)
            !enable || status == AudioEffect.SUCCESS
        }.getOrDefault(false)

        fun release(handle: Any) {
            runCatching { (handle as? DynamicsProcessing)?.release() }
        }

        private fun buildPreEq(params: VoiceDspParams): DynamicsProcessing.Eq {
            val eq = DynamicsProcessing.Eq(true, params.hasEqColoration, params.eqBands.size)
            params.eqBands.forEachIndexed { index, spec ->
                eq.getBand(index).apply {
                    isEnabled = true
                    cutoffFrequency = spec.cutoffFreqHz
                    gain = spec.gainDb
                }
            }
            return eq
        }

        private fun buildLimiter(params: VoiceDspParams): DynamicsProcessing.Limiter =
            DynamicsProcessing.Limiter(
                true,
                !params.isBypassed,
                0,
                params.limiter.attackTimeMs,
                params.limiter.releaseTimeMs,
                params.limiter.ratio,
                params.limiter.thresholdDb,
                params.limiter.postGainDb
            )
    }

    companion object {
        private val registryLock = Any()
        private val activeBinders: MutableMap<VoiceAudioEffectBinder, Boolean> =
            Collections.synchronizedMap(WeakHashMap())

        fun isValidAudioSessionId(sessionId: Int): Boolean = sessionId > 0

        /** Broadcasts updated [ActiveTheaterVoicePrefs] to any live playing audio effect binder. */
        fun notifyActivePrefsChanged(
            profile: VoiceEnhancementProfile = ActiveTheaterVoicePrefs.profile,
            loudnessLeveling: Boolean = ActiveTheaterVoicePrefs.loudnessLeveling
        ) {
            val snapshot = synchronized(registryLock) { activeBinders.keys.toList() }
            snapshot.forEach { binder ->
                runCatching { binder.apply(profile, loudnessLeveling) }
            }
        }

        private fun register(binder: VoiceAudioEffectBinder) {
            synchronized(registryLock) {
                activeBinders[binder] = true
            }
        }

        private fun unregister(binder: VoiceAudioEffectBinder) {
            synchronized(registryLock) {
                activeBinders.remove(binder)
            }
        }
    }
}
