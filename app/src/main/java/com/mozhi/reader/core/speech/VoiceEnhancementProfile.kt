package com.mozhi.reader.core.speech

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Curated local voice tonal presets inspired by SillyTavern-Dialogue-Track v1.24.4.
 * Applied strictly at playback time without mutating cached audio files or incurring extra TTS cost.
 */
enum class VoiceEnhancementProfile {
    /** Bypass tonal coloration while keeping optional loudness leveling independent. */
    ORIGINAL,

    /** Gentle low-mid warmth and softer upper highs for fatigue-free long listening (DT `warm`). */
    WARM,

    /** Reduced low-mid mud and clearer diction presence for crisp narration (DT `clear`). */
    CRISP,

    /** Subtle intimate presence with gentle sibilance control for late-night reading (DT `asmr`). */
    NEAR_EAR;

    companion object {
        fun fromStored(raw: String?): VoiceEnhancementProfile =
            entries.firstOrNull { it.name == raw } ?: ORIGINAL
    }
}

/** Single peaking/shelf-like band in the 5-band speech enhancement curve. */
data class VoiceEqBand(
    val centerFreqHz: Float,
    val cutoffFreqHz: Float,
    val gainDb: Float
)

/** Soft-limiter configuration protecting speech playback from clipping when EQ/leveling stack. */
data class VoiceLimiterParams(
    val thresholdDb: Float,
    val ratio: Float,
    val attackTimeMs: Float,
    val releaseTimeMs: Float,
    val postGainDb: Float
)

/** Complete pure-Kotlin DSP parameter bundle for both DynamicsProcessing and legacy fallback. */
data class VoiceDspParams(
    val profile: VoiceEnhancementProfile,
    val loudnessLeveling: Boolean,
    val eqBands: List<VoiceEqBand>,
    val preGainDb: Float,
    val targetGainDb: Float,
    val limiter: VoiceLimiterParams
) {
    /** True when neither tonal coloration nor loudness leveling alters playback. */
    val isBypassed: Boolean
        get() = profile == VoiceEnhancementProfile.ORIGINAL && !loudnessLeveling

    /** True when at least one EQ band applies non-zero coloration. */
    val hasEqColoration: Boolean
        get() = eqBands.any { it.gainDb != 0f }

    /** Effective input gain in dB (headroom compensation + optional loudness leveling). */
    val totalInputGainDb: Float
        get() = preGainDb + targetGainDb

    /** Target gain for legacy [android.media.audiofx.LoudnessEnhancer] in millibels (1 dB = 100 mB). */
    val targetGainMb: Int
        get() = (targetGainDb * 100f).roundToInt().coerceAtLeast(0)
}

/** Pure functions computing bounded 5-band speech EQ curves, soft-limiter settings, and blocklists. */
object VoiceDspCurves {
    val BAND_CENTER_HZ: List<Float> = listOf(120f, 350f, 1200f, 3500f, 8000f)
    val BAND_CUTOFF_HZ: List<Float> = listOf(220f, 600f, 2200f, 5500f, 20000f)

    const val MAX_ABS_EQ_GAIN_DB: Float = 4.0f
    const val LEVELING_GAIN_DB: Float = 2.5f

    private val ORIGINAL_GAINS = listOf(0.0f, 0.0f, 0.0f, 0.0f, 0.0f)
    private val WARM_GAINS = listOf(2.5f, 1.5f, 0.4f, -1.0f, -2.0f)
    private val CRISP_GAINS = listOf(-1.5f, -2.0f, 1.2f, 2.8f, 1.0f)
    private val NEAR_EAR_GAINS = listOf(1.8f, -0.8f, 0.8f, 1.8f, -1.5f)

    private val DEFAULT_LIMITER = VoiceLimiterParams(
        thresholdDb = -1.5f,
        ratio = 6.0f,
        attackTimeMs = 2.0f,
        releaseTimeMs = 60.0f,
        postGainDb = 0.0f
    )

    private val TAG_SPLIT_REGEX = Regex("[,，、;；\\r\\n]+")
    private val TAG_OUTER_BRACKETS = Regex("[\\[\\]()<>【】（）《》「」『』]+")

    fun eqBandsFor(profile: VoiceEnhancementProfile): List<VoiceEqBand> {
        val gains = when (profile) {
            VoiceEnhancementProfile.ORIGINAL -> ORIGINAL_GAINS
            VoiceEnhancementProfile.WARM -> WARM_GAINS
            VoiceEnhancementProfile.CRISP -> CRISP_GAINS
            VoiceEnhancementProfile.NEAR_EAR -> NEAR_EAR_GAINS
        }
        return List(BAND_CENTER_HZ.size) { index ->
            VoiceEqBand(
                centerFreqHz = BAND_CENTER_HZ[index],
                cutoffFreqHz = BAND_CUTOFF_HZ[index],
                gainDb = gains[index].coerceIn(-MAX_ABS_EQ_GAIN_DB, MAX_ABS_EQ_GAIN_DB)
            )
        }
    }

    /** Negative headroom compensation so positive EQ peaks do not cause digital clipping. */
    fun preGainDbFor(bands: List<VoiceEqBand>): Float {
        val maxBoost = bands.fold(0f) { acc, band -> max(acc, band.gainDb) }
        return if (maxBoost <= 0f) 0f else (-maxBoost * 0.5f).coerceIn(-2.0f, 0f)
    }

    fun paramsFor(
        profile: VoiceEnhancementProfile,
        loudnessLeveling: Boolean
    ): VoiceDspParams {
        val bands = eqBandsFor(profile)
        return VoiceDspParams(
            profile = profile,
            loudnessLeveling = loudnessLeveling,
            eqBands = bands,
            preGainDb = preGainDbFor(bands),
            targetGainDb = if (loudnessLeveling) LEVELING_GAIN_DB else 0f,
            limiter = DEFAULT_LIMITER
        )
    }

    /**
     * Interpolates the 5-band speech curve in log-frequency space for arbitrary hardware
     * [android.media.audiofx.Equalizer] band center frequencies, clamped to device limits (mB).
     */
    fun mapGainToLegacyBandLevelMb(
        freqHz: Int,
        profile: VoiceEnhancementProfile,
        minLevelMb: Int,
        maxLevelMb: Int
    ): Short {
        val bands = eqBandsFor(profile)
        val safeMin = minOf(minLevelMb, maxLevelMb)
        val safeMax = maxOf(minLevelMb, maxLevelMb)
        if (freqHz <= 0) {
            return (bands.first().gainDb * 100f).roundToInt().coerceIn(safeMin, safeMax).toShort()
        }
        val gainDb = interpolateGainDb(freqHz.toFloat(), bands)
        return (gainDb * 100f).roundToInt().coerceIn(safeMin, safeMax).toShort()
    }

    private fun interpolateGainDb(freqHz: Float, bands: List<VoiceEqBand>): Float {
        if (freqHz <= bands.first().centerFreqHz) return bands.first().gainDb
        if (freqHz >= bands.last().centerFreqHz) return bands.last().gainDb
        val targetLog = ln(freqHz.toDouble())
        for (i in 0 until bands.lastIndex) {
            val low = bands[i]
            val high = bands[i + 1]
            if (freqHz in low.centerFreqHz..high.centerFreqHz) {
                val lowLog = ln(low.centerFreqHz.toDouble())
                val highLog = ln(high.centerFreqHz.toDouble())
                val fraction = if (highLog > lowLog) ((targetLog - lowLog) / (highLog - lowLog)).toFloat() else 0f
                return low.gainDb + (high.gainDb - low.gainDb) * fraction
            }
        }
        return 0f
    }

    /** Splits comma / Chinese comma / dunhao / semicolon / newline separated blocklist entries. */
    fun parseTagBlocklist(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val seenKeys = mutableSetOf<String>()
        return buildList {
            for (part in raw.split(TAG_SPLIT_REGEX)) {
                val display = part.replace(TAG_OUTER_BRACKETS, " ").replace(Regex("\\s+"), " ").trim()
                if (display.isEmpty()) continue
                val key = display.lowercase(java.util.Locale.ROOT)
                if (seenKeys.add(key)) add(display)
            }
        }
    }
}
