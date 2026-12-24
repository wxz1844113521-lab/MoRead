package com.mozhi.reader.core.media

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

data class IllustrationExecutionSettings(
    val imageConcurrency: Int = 1,
    val maxShotsPerChapter: Int = 0,
    val planningConcurrency: Int = 1,
    val autoComicStrategy: Int = 0
) {
    fun normalized(): IllustrationExecutionSettings = copy(
        imageConcurrency = imageConcurrency.coerceIn(1, 4),
        maxShotsPerChapter = normalizeShotLimit(maxShotsPerChapter),
        planningConcurrency = planningConcurrency.coerceIn(1, 2),
        autoComicStrategy = autoComicStrategy.coerceIn(0, 2)
    )

    private fun normalizeShotLimit(value: Int): Int = when {
        value == -1 || value == 0 -> value
        value > 0 -> value.coerceIn(1, 20)
        else -> 0
    }
}

@Singleton
class IllustrationExecutionSettingsStore private constructor(
    private val dataStore: DataStore<Preferences>?,
    initial: IllustrationExecutionSettings
) {
    @Inject
    constructor(dataStore: DataStore<Preferences>) : this(dataStore, IllustrationExecutionSettings())

    private val memory = MutableStateFlow(initial.normalized())

    val settingsFlow: Flow<IllustrationExecutionSettings> =
        dataStore?.data?.map(::read) ?: flowOf(memory.value)

    suspend fun current(): IllustrationExecutionSettings =
        dataStore?.data?.first()?.let(::read) ?: memory.value

    suspend fun setImageConcurrency(value: Int) {
        val next = current().copy(imageConcurrency = value).normalized()
        write(next)
    }

    suspend fun setMaxShotsPerChapter(value: Int) {
        val next = current().copy(maxShotsPerChapter = value).normalized()
        write(next)
    }

    suspend fun setPlanningConcurrency(value: Int) {
        val next = current().copy(planningConcurrency = value).normalized()
        write(next)
    }

    suspend fun setAutoComicStrategy(value: Int) {
        val next = current().copy(autoComicStrategy = value).normalized()
        write(next)
    }

    private suspend fun write(value: IllustrationExecutionSettings) {
        val normalized = value.normalized()
        val store = dataStore
        if (store == null) {
            memory.value = normalized
            return
        }
        store.edit { preferences ->
            preferences[KEY_IMAGE_CONCURRENCY] = normalized.imageConcurrency
            preferences[KEY_MAX_SHOTS] = normalized.maxShotsPerChapter
            preferences[KEY_PLANNING_CONCURRENCY] = normalized.planningConcurrency
            preferences[KEY_AUTO_COMIC_STRATEGY] = normalized.autoComicStrategy
        }
    }

    private fun read(preferences: Preferences): IllustrationExecutionSettings =
        IllustrationExecutionSettings(
            imageConcurrency = preferences[KEY_IMAGE_CONCURRENCY] ?: 1,
            maxShotsPerChapter = preferences[KEY_MAX_SHOTS] ?: 0,
            planningConcurrency = preferences[KEY_PLANNING_CONCURRENCY] ?: 1,
            autoComicStrategy = preferences[KEY_AUTO_COMIC_STRATEGY] ?: 0
        ).normalized()

    companion object {
        private val KEY_IMAGE_CONCURRENCY = intPreferencesKey("illustration_execution_image_concurrency")
        private val KEY_MAX_SHOTS = intPreferencesKey("illustration_execution_max_shots_per_chapter")
        private val KEY_PLANNING_CONCURRENCY = intPreferencesKey("illustration_execution_planning_concurrency")
        private val KEY_AUTO_COMIC_STRATEGY = intPreferencesKey("illustration_execution_auto_comic_strategy")

        internal fun inMemory(
            initial: IllustrationExecutionSettings = IllustrationExecutionSettings()
        ): IllustrationExecutionSettingsStore = IllustrationExecutionSettingsStore(null, initial)
    }
}
