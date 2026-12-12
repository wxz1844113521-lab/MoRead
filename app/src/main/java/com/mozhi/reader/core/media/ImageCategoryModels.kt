package com.mozhi.reader.core.media

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey

/** Independent model defaults, never a rotation pool. Legacy inline/general images use CG's model. */
enum class ImageModelCategory {
    BACKGROUND, SPRITE, CG;

    val key get() = stringPreferencesKey("image_category_model_${name.lowercase()}")

    companion object {
        fun forPurpose(purpose: ImagePurpose): ImageModelCategory = when (purpose) {
            ImagePurpose.BACKGROUND -> BACKGROUND
            ImagePurpose.SPRITE -> SPRITE
            else -> CG
        }
    }
}

data class ImageCategoryModels(val presetIds: Map<ImageModelCategory, String> = emptyMap()) {
    fun presetId(purpose: ImagePurpose): String? = presetIds[ImageModelCategory.forPurpose(purpose)]

    companion object {
        fun read(preferences: Preferences, presets: List<ImageApiPreset>): ImageCategoryModels {
            val validIds = presets.map { it.id }.toSet()
            return ImageCategoryModels(ImageModelCategory.entries.mapNotNull { category ->
                preferences[category.key]?.takeIf { it in validIds }?.let { category to it }
            }.toMap())
        }

        fun write(preferences: MutablePreferences, category: ImageModelCategory, id: String?) {
            if (id == null) preferences.remove(category.key) else preferences[category.key] = id
        }
    }
}
