package com.mozhi.reader.core.media

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

@Serializable
enum class ChapterNsfwMode {
    OFF,
    AUTO_DETECT,
    ALWAYS_ON
}

/**
 * Uncensored prompt model and NSFW routing/director preferences.
 * Reuses an existing AI provider + model configured in "AI Services" without storing extra API keys.
 */
@Serializable
data class UncensoredPromptSettings(
    val uncensoredProviderId: Long? = null,
    val uncensoredModelName: String = "",
    val autoFallbackOnContentFilter: Boolean = true,
    val nsfwDirectorPresetId: String? = null,
    val chapterNsfwMode: ChapterNsfwMode = ChapterNsfwMode.AUTO_DETECT
) {
    val isConfigured: Boolean
        get() = uncensoredProviderId != null && uncensoredModelName.isNotBlank()
}

@Singleton
class UncensoredPromptSettingsStore private constructor(
    private val dataStore: DataStore<Preferences>?,
    initial: UncensoredPromptSettings
) {
    @Inject
    constructor(dataStore: DataStore<Preferences>) : this(
        dataStore = dataStore,
        initial = UncensoredPromptSettings()
    )

    private val memory = if (dataStore == null) MutableStateFlow(initial) else null

    val settings: Flow<UncensoredPromptSettings> =
        dataStore?.data?.map(::readFrom) ?: memory!!

    suspend fun current(): UncensoredPromptSettings = settings.first()

    suspend fun update(transform: (UncensoredPromptSettings) -> UncensoredPromptSettings) {
        val ds = dataStore
        if (ds != null) {
            ds.edit { prefs ->
                val next = transform(readFrom(prefs))
                writeTo(prefs, next)
            }
        } else {
            memory?.update { transform(it) }
        }
    }

    suspend fun setUncensoredModel(providerId: Long?, modelName: String) {
        val cleanModel = modelName.trim()
        update {
            it.copy(
                uncensoredProviderId = providerId?.takeIf { cleanModel.isNotEmpty() },
                uncensoredModelName = if (providerId == null) "" else cleanModel
            )
        }
    }

    suspend fun setAutoFallbackOnContentFilter(enabled: Boolean) {
        update { it.copy(autoFallbackOnContentFilter = enabled) }
    }

    suspend fun setNsfwDirectorPresetId(presetId: String?) {
        val clean = presetId?.trim()?.takeIf(String::isNotEmpty)
        update { it.copy(nsfwDirectorPresetId = clean) }
    }

    suspend fun setChapterNsfwMode(mode: ChapterNsfwMode) {
        update { it.copy(chapterNsfwMode = mode) }
    }

    private fun readFrom(prefs: Preferences): UncensoredPromptSettings = UncensoredPromptSettings(
        uncensoredProviderId = prefs[KEY_PROVIDER_ID]?.takeIf { it > 0L },
        uncensoredModelName = prefs[KEY_MODEL_NAME].orEmpty(),
        autoFallbackOnContentFilter = prefs[KEY_AUTO_FALLBACK] ?: true,
        nsfwDirectorPresetId = prefs[KEY_NSFW_DIRECTOR_PRESET_ID]?.takeIf(String::isNotBlank),
        chapterNsfwMode = prefs[KEY_CHAPTER_NSFW_MODE]?.let { raw ->
            runCatching { ChapterNsfwMode.valueOf(raw) }.getOrNull()
        } ?: ChapterNsfwMode.AUTO_DETECT
    )

    private fun writeTo(prefs: androidx.datastore.preferences.core.MutablePreferences, next: UncensoredPromptSettings) {
        val providerId = next.uncensoredProviderId?.takeIf { it > 0L && next.uncensoredModelName.isNotBlank() }
        if (providerId == null) {
            prefs.remove(KEY_PROVIDER_ID)
            prefs.remove(KEY_MODEL_NAME)
        } else {
            prefs[KEY_PROVIDER_ID] = providerId
            prefs[KEY_MODEL_NAME] = next.uncensoredModelName.trim()
        }
        prefs[KEY_AUTO_FALLBACK] = next.autoFallbackOnContentFilter
        val presetId = next.nsfwDirectorPresetId?.trim()?.takeIf(String::isNotEmpty)
        if (presetId == null) {
            prefs.remove(KEY_NSFW_DIRECTOR_PRESET_ID)
        } else {
            prefs[KEY_NSFW_DIRECTOR_PRESET_ID] = presetId
        }
        prefs[KEY_CHAPTER_NSFW_MODE] = next.chapterNsfwMode.name
    }

    companion object {
        private val KEY_PROVIDER_ID = longPreferencesKey("uncensored_prompt_provider_id")
        private val KEY_MODEL_NAME = stringPreferencesKey("uncensored_prompt_model_name")
        private val KEY_AUTO_FALLBACK = booleanPreferencesKey("uncensored_prompt_auto_fallback")
        private val KEY_NSFW_DIRECTOR_PRESET_ID = stringPreferencesKey("uncensored_prompt_nsfw_director_preset_id")
        private val KEY_CHAPTER_NSFW_MODE = stringPreferencesKey("uncensored_prompt_chapter_nsfw_mode")

        fun inMemory(initial: UncensoredPromptSettings = UncensoredPromptSettings()): UncensoredPromptSettingsStore =
            UncensoredPromptSettingsStore(dataStore = null, initial = initial)
    }
}
