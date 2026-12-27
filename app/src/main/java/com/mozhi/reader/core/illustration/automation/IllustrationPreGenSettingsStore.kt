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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Pacing presets for manual per-book batch illustration pre-generation. */
enum class PreGenPacing(
    val planningConcurrency: Int,
    val maxImageConcurrency: Int,
    val cooldownMillis: Long
) {
    STEADY(planningConcurrency = 1, maxImageConcurrency = 1, cooldownMillis = 3_500L),
    BALANCED(planningConcurrency = 1, maxImageConcurrency = 2, cooldownMillis = 1_500L),
    FAST(planningConcurrency = 2, maxImageConcurrency = 4, cooldownMillis = 0L);

    fun effectivePlanningConcurrency(): Int = planningConcurrency.coerceIn(1, 2)

    fun effectiveImageConcurrency(userConcurrency: Int): Int =
        minOf(userConcurrency.coerceIn(1, 4), maxImageConcurrency)

    fun effectiveCooldownMillis(defaultCooldownMillis: Long): Long =
        if (this == FAST) defaultCooldownMillis.coerceAtLeast(0L) else cooldownMillis

    companion object {
        fun fromStored(value: String?): PreGenPacing =
            entries.firstOrNull { it.name == value } ?: STEADY
    }
}

/** Persistent user preferences for book-detail batch pre-generation (no Room schema change). */
data class IllustrationPreGenSettings(
    val chapterCount: Int = DEFAULT_CHAPTER_COUNT,
    val pacing: PreGenPacing = PreGenPacing.STEADY,
    val dailyImageLimit: Int = DEFAULT_DAILY_IMAGE_LIMIT,
    val circuitBreakerEnabled: Boolean = true,
    val retryUnfinishedEnabled: Boolean = true
) {
    fun normalized(): IllustrationPreGenSettings = copy(
        chapterCount = when {
            chapterCount == REMAINING_BOOK -> REMAINING_BOOK
            chapterCount in 1..200 -> chapterCount
            else -> DEFAULT_CHAPTER_COUNT
        },
        dailyImageLimit = if (dailyImageLimit <= 0) 0 else dailyImageLimit.coerceIn(1, 1000)
    )

    companion object {
        const val DEFAULT_CHAPTER_COUNT = 10
        const val DEFAULT_DAILY_IMAGE_LIMIT = 50
        const val REMAINING_BOOK = -1
        val CHAPTER_COUNT_OPTIONS = listOf(5, 10, 15, 20, 30, 50, REMAINING_BOOK)
        val DAILY_LIMIT_OPTIONS = listOf(20, 50, 100, 200, 0)
    }
}

@Singleton
class IllustrationPreGenSettingsStore private constructor(
    private val dataStore: DataStore<Preferences>?,
    initial: IllustrationPreGenSettings
) {
    @Inject
    constructor(dataStore: DataStore<Preferences>) : this(dataStore, IllustrationPreGenSettings())

    private val memory = MutableStateFlow(initial.normalized())

    val settingsFlow: Flow<IllustrationPreGenSettings> =
        dataStore?.data?.map(::read) ?: memory

    suspend fun current(): IllustrationPreGenSettings =
        dataStore?.data?.first()?.let(::read) ?: memory.value

    suspend fun setChapterCount(value: Int) = update { it.copy(chapterCount = value) }

    suspend fun setPacing(value: PreGenPacing) = update { it.copy(pacing = value) }

    suspend fun setDailyImageLimit(value: Int) = update { it.copy(dailyImageLimit = value) }

    suspend fun setCircuitBreakerEnabled(enabled: Boolean) = update { it.copy(circuitBreakerEnabled = enabled) }

    suspend fun setRetryUnfinishedEnabled(enabled: Boolean) = update { it.copy(retryUnfinishedEnabled = enabled) }

    suspend fun update(transform: (IllustrationPreGenSettings) -> IllustrationPreGenSettings) {
        val next = transform(current()).normalized()
        val store = dataStore
        if (store == null) {
            memory.value = next
            return
        }
        store.edit { preferences ->
            preferences[KEY_CHAPTER_COUNT] = next.chapterCount
            preferences[KEY_PACING] = next.pacing.name
            preferences[KEY_DAILY_LIMIT] = next.dailyImageLimit
            preferences[KEY_CIRCUIT_BREAKER] = next.circuitBreakerEnabled
            preferences[KEY_RETRY_UNFINISHED] = next.retryUnfinishedEnabled
        }
    }

    private fun read(preferences: Preferences): IllustrationPreGenSettings =
        IllustrationPreGenSettings(
            chapterCount = preferences[KEY_CHAPTER_COUNT] ?: IllustrationPreGenSettings.DEFAULT_CHAPTER_COUNT,
            pacing = PreGenPacing.fromStored(preferences[KEY_PACING]),
            dailyImageLimit = preferences[KEY_DAILY_LIMIT] ?: IllustrationPreGenSettings.DEFAULT_DAILY_IMAGE_LIMIT,
            circuitBreakerEnabled = preferences[KEY_CIRCUIT_BREAKER] ?: true,
            retryUnfinishedEnabled = preferences[KEY_RETRY_UNFINISHED] ?: true
        ).normalized()

    companion object {
        private val KEY_CHAPTER_COUNT = intPreferencesKey("illustration_pregen_chapter_count")
        private val KEY_PACING = stringPreferencesKey("illustration_pregen_pacing")
        private val KEY_DAILY_LIMIT = intPreferencesKey("illustration_pregen_daily_image_limit")
        private val KEY_CIRCUIT_BREAKER = booleanPreferencesKey("illustration_pregen_circuit_breaker")
        private val KEY_RETRY_UNFINISHED = booleanPreferencesKey("illustration_pregen_retry_unfinished")

        internal fun inMemory(
            initial: IllustrationPreGenSettings = IllustrationPreGenSettings()
        ): IllustrationPreGenSettingsStore = IllustrationPreGenSettingsStore(null, initial)
    }
}
