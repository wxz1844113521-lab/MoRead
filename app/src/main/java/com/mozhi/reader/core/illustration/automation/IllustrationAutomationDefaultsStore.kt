package com.mozhi.reader.core.illustration.automation

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Global default policy for books that do not have their own saved automation policy.
 * Stored in the existing reader_settings DataStore so Room schema stays unchanged.
 */
@Singleton
class IllustrationAutomationDefaultsStore private constructor(
    private val dataStore: DataStore<Preferences>?,
    private val enabled: Boolean
) {
    @Inject
    constructor(dataStore: DataStore<Preferences>) : this(dataStore = dataStore, enabled = true)

    val defaultPolicyFlow: Flow<IllustrationAutomationPolicy> =
        if (enabled && dataStore != null) {
            dataStore.data.map { preferences ->
                readPolicy(preferences) ?: IllustrationAutomationPolicy()
            }
        } else {
            flowOf(IllustrationAutomationPolicy())
        }

    /** Returns the conservative default when no global default has been saved. */
    suspend fun defaultPolicy(): IllustrationAutomationPolicy =
        configuredDefaultPolicy() ?: IllustrationAutomationPolicy()

    /** Returns null when the user has never saved a global default. */
    suspend fun configuredDefaultPolicy(): IllustrationAutomationPolicy? {
        val store = dataStore?.takeIf { enabled } ?: return null
        return readPolicy(store.data.first())
    }

    suspend fun saveDefaultPolicy(policy: IllustrationAutomationPolicy) {
        policy.validate()
        val store = dataStore?.takeIf { enabled } ?: return
        store.edit { preferences ->
            preferences[KEY_MODE] = policy.mode.name
            preferences[KEY_DENSITY] = policy.density.name
            preferences[KEY_CUSTOM_COUNT] = policy.customImageCount
            preferences[KEY_PRE_GENERATE_CHAPTERS] = policy.preGenerateChapters
            preferences[KEY_IMMERSIVE_AUTHORIZED] = policy.immersiveAuthorized
        }
    }

    private fun readPolicy(preferences: Preferences): IllustrationAutomationPolicy? {
        val mode = preferences[KEY_MODE]
            ?.let { stored -> runCatching { IllustrationAutomationMode.valueOf(stored) }.getOrNull() }
            ?: return null
        val density = preferences[KEY_DENSITY]
            ?.let { stored -> runCatching { IllustrationDensity.valueOf(stored) }.getOrNull() }
            ?: IllustrationDensity.ADAPTIVE
        val policy = IllustrationAutomationPolicy(
            mode = mode,
            density = density,
            customImageCount = (preferences[KEY_CUSTOM_COUNT] ?: 4).coerceIn(1, 20),
            preGenerateChapters = (preferences[KEY_PRE_GENERATE_CHAPTERS] ?: 1).coerceIn(0, 10),
            immersiveAuthorized = preferences[KEY_IMMERSIVE_AUTHORIZED] ?: false
        )
        return runCatching { policy.also { it.validate() } }.getOrNull()
    }

    companion object {
        private val KEY_MODE = stringPreferencesKey("illustration_automation_default_mode")
        private val KEY_DENSITY = stringPreferencesKey("illustration_automation_default_density")
        private val KEY_CUSTOM_COUNT = intPreferencesKey("illustration_automation_default_custom_count")
        private val KEY_PRE_GENERATE_CHAPTERS = intPreferencesKey("illustration_automation_default_pre_generate_chapters")
        private val KEY_IMMERSIVE_AUTHORIZED = booleanPreferencesKey("illustration_automation_default_immersive_authorized")

        /** Compatibility helper for tests and legacy call sites that only exercise per-book policy rows. */
        internal fun defaultsOnly(): IllustrationAutomationDefaultsStore =
            IllustrationAutomationDefaultsStore(dataStore = null, enabled = false)
    }
}