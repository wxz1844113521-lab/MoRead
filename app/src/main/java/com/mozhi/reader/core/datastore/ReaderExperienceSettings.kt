package com.mozhi.reader.core.datastore

import androidx.datastore.preferences.core.*

object ReaderBottomBarItems {
    val ALL = listOf("contents", "bookmarks", "layout", "tts", "companion", "image", "search")
    val DEFAULT = listOf("contents", "bookmarks", "layout", "tts", "image")
    fun normalize(ids: List<String>) = ids.filter { it in ALL }.distinct().take(5)
    fun decode(raw: String?): List<String> = raw?.let { normalize(it.split(',')) } ?: DEFAULT
}
internal object ReaderExperienceKeys {
    val BottomBar = stringPreferencesKey("reader_bottom_bar_ids_v1")
    val ImagePickParagraph = booleanPreferencesKey("reader_image_pick_paragraph")
    val HiddenStyles = stringSetPreferencesKey("hidden_builtin_style_ids_v1")
}
suspend fun ReaderSettingsRepository.setReaderBottomBar(ids: List<String>) {
    dataStore.edit { it[ReaderExperienceKeys.BottomBar] = ReaderBottomBarItems.normalize(ids).joinToString(",") }
}
suspend fun ReaderSettingsRepository.setImagePickParagraph(value: Boolean) {
    dataStore.edit { it[ReaderExperienceKeys.ImagePickParagraph] = value }
}
suspend fun ReaderSettingsRepository.hideBuiltinStyle(id: String, hidden: Boolean) {
    dataStore.edit { p ->
        val old = p[ReaderExperienceKeys.HiddenStyles].orEmpty()
        p[ReaderExperienceKeys.HiddenStyles] = if (hidden) old + id else old - id
    }
}
