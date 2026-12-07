package com.mozhi.reader.core.media

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 出图落盘时的格式与画质档位，对齐上游 ST-DrawAssistant 的六档策略：
 * - ORIGINAL：原样保存服务端字节，不重编码；
 * - PNG：统一无损 PNG（原图已是 PNG 时直通）；
 * - WEBP_HIGH / WEBP_MEDIUM：质量 0.9 / 0.8；
 * - JPEG_HIGH / JPEG_MEDIUM：质量 0.92 / 0.85，并铺纯白底消除透明通道。
 */
enum class ImageStorageQuality {
    ORIGINAL, PNG, WEBP_HIGH, WEBP_MEDIUM, JPEG_HIGH, JPEG_MEDIUM;

    val mimeType: String
        get() = when (this) {
            ORIGINAL, PNG -> "image/png"
            WEBP_HIGH, WEBP_MEDIUM -> "image/webp"
            JPEG_HIGH, JPEG_MEDIUM -> "image/jpeg"
        }

    val extension: String
        get() = when (this) {
            ORIGINAL, PNG -> "png"
            WEBP_HIGH, WEBP_MEDIUM -> "webp"
            JPEG_HIGH, JPEG_MEDIUM -> "jpg"
        }

    /** PNG/JPEG 不接收质量参数；WebP 与 JPEG 档位按上游取值。 */
    val compressQuality: Int
        get() = when (this) {
            WEBP_HIGH -> 90
            WEBP_MEDIUM -> 80
            JPEG_HIGH -> 92
            JPEG_MEDIUM -> 85
            else -> 100
        }
}

data class ImageStorageSettings(
    val quality: ImageStorageQuality = ImageStorageQuality.ORIGINAL,
    /** 是否把提示词与生成参数写进图片元数据（PNG tEXt/iTXt、WebP/JPEG EXIF）。 */
    val writeParameters: Boolean = true
)

@Singleton
class ImageStorageSettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val settings: Flow<ImageStorageSettings> = dataStore.data.map(::readFrom)

    suspend fun current(): ImageStorageSettings = settings.first()

    suspend fun update(transform: (ImageStorageSettings) -> ImageStorageSettings) {
        dataStore.edit { prefs ->
            val next = transform(readFrom(prefs))
            prefs[KEY_QUALITY] = next.quality.name
            prefs[KEY_WRITE_PARAMETERS] = next.writeParameters
        }
    }

    private fun readFrom(prefs: Preferences): ImageStorageSettings = ImageStorageSettings(
        quality = prefs[KEY_QUALITY]
            ?.let { raw -> ImageStorageQuality.entries.firstOrNull { it.name == raw } }
            ?: ImageStorageQuality.ORIGINAL,
        writeParameters = prefs[KEY_WRITE_PARAMETERS] ?: true
    )

    private companion object {
        val KEY_QUALITY = stringPreferencesKey("image_storage_quality")
        val KEY_WRITE_PARAMETERS = booleanPreferencesKey("image_storage_write_parameters")
    }
}
