package com.mozhi.reader.core.speech

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Adaptive paper-ink dialogue companion modes for the main reader:
 * - [OFF]: disabled (default, zero overhead).
 * - [TAP_DOTTED]: quiet reading in both paged and scroll modes; dotted ink underlines mark
 *   playable dialogue, tap to play and tap again to stop.
 * - [AUTO_FOLLOW]: adapts automatically to layout mode — page-turn auto-reads the current page's
 *   dialogue with debounce (no reading line), while scroll mode shows a draggable paper-ink
 *   reading line and reads dialogue as it crosses into the upper reading zone.
 */
enum class DialogueCompanionMode {
    OFF,
    TAP_DOTTED,
    AUTO_FOLLOW
}

/** Persisted DataStore state for adaptive dialogue companion (zero Room schema changes). */
data class DialogueCompanionSettings(
    val mode: DialogueCompanionMode = DialogueCompanionMode.OFF,
    val scrollLineFraction: Float = DEFAULT_SCROLL_LINE_FRACTION
) {
    val clampedScrollLineFraction: Float
        get() = normalizeScrollLineFraction(scrollLineFraction)

    companion object {
        const val DEFAULT_SCROLL_LINE_FRACTION = 0.45f
        const val MIN_SCROLL_LINE_FRACTION = 0.18f
        const val MAX_SCROLL_LINE_FRACTION = 0.82f
        /** Sentinel role label emitted by DialogueRuleSegmenter when a speaker name is unresolved. */
        const val UNRESOLVED_DIALOGUE_ROLE = "对白"

        fun normalizeScrollLineFraction(raw: Float): Float =
            if (!raw.isFinite()) DEFAULT_SCROLL_LINE_FRACTION
            else raw.coerceIn(MIN_SCROLL_LINE_FRACTION, MAX_SCROLL_LINE_FRACTION)
    }
}

/**
 * Independent Preferences DataStore repository for dialogue companion settings.
 * Intentionally separated from [TheaterSettingsStore] and [TtsSettingsStore].
 */
@Singleton
class DialogueCompanionSettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val settings: Flow<DialogueCompanionSettings> = dataStore.data.map(::readFrom)

    suspend fun current(): DialogueCompanionSettings = settings.first()

    suspend fun setMode(mode: DialogueCompanionMode) {
        dataStore.edit { prefs -> prefs[KEY_MODE] = mode.name }
    }

    suspend fun setScrollLineFraction(fraction: Float) {
        val clamped = DialogueCompanionSettings.normalizeScrollLineFraction(fraction)
        dataStore.edit { prefs -> prefs[KEY_SCROLL_LINE_FRACTION] = clamped }
    }

    private fun readFrom(prefs: Preferences): DialogueCompanionSettings =
        DialogueCompanionSettings(
            mode = prefs[KEY_MODE]
                ?.let { raw -> DialogueCompanionMode.entries.firstOrNull { it.name == raw } }
                ?: DialogueCompanionMode.OFF,
            scrollLineFraction = DialogueCompanionSettings.normalizeScrollLineFraction(
                prefs[KEY_SCROLL_LINE_FRACTION]
                    ?: DialogueCompanionSettings.DEFAULT_SCROLL_LINE_FRACTION
            )
        )

    companion object {
        private val KEY_MODE = stringPreferencesKey("dt_companion_mode")
        private val KEY_SCROLL_LINE_FRACTION = floatPreferencesKey("dt_companion_scroll_line_fraction")
    }
}
