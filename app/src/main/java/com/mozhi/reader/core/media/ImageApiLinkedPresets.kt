package com.mozhi.reader.core.media

import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.director.StDirectorPresetStore
import com.mozhi.reader.core.illustration.vision.StylePresetStore

/** Constants for [ImageProviderProfile.linkedDirectorMode] / [ImageApiSettings.linkedDirectorMode]. */
object LinkedDirectorModes {
    const val BUILTIN = "builtin"
    const val ST = "st"
}

data class LinkedPresetApplyResult(
    val appliedStyleName: String? = null,
    val appliedDirectorName: String? = null
) {
    val appliedAny: Boolean get() = appliedStyleName != null || appliedDirectorName != null
}

/**
 * Applies optional linked style and director/ST presets declared on [preset].
 * Missing or deleted target presets are silently skipped so switching schemes never fails.
 */
fun applyLinkedPresetsForScheme(
    preset: ImageApiPreset,
    styleStore: StylePresetStore?,
    stDirectorStore: StDirectorPresetStore?,
    directorStore: DirectorPresetStore?,
    bookId: Long? = null
): LinkedPresetApplyResult {
    val profile = preset.profile
    var appliedStyle: String? = null
    var appliedDirector: String? = null

    val styleId = profile.linkedStylePresetId?.takeIf(String::isNotBlank)
    if (styleId != null && styleStore != null) {
        runCatching {
            val state = styleStore.load()
            val target = state.presets.firstOrNull { it.id == styleId }
            if (target != null) {
                if (bookId != null && bookId > 0L) {
                    styleStore.setBookStyle(bookId, target.id)
                } else {
                    styleStore.setGlobalStyle(target.id)
                }
                appliedStyle = target.name
            }
        }
    }

    val directorMode = profile.linkedDirectorMode?.takeIf(String::isNotBlank)
    val stId = profile.linkedStPresetId?.takeIf(String::isNotBlank)
    val singleDirectorId = profile.linkedDirectorPresetId?.takeIf(String::isNotBlank)

    when {
        directorMode == LinkedDirectorModes.BUILTIN && stDirectorStore != null -> {
            runCatching {
                stDirectorStore.setActivePreset(null)
                appliedDirector = LinkedDirectorModes.BUILTIN
            }
        }
        (directorMode == LinkedDirectorModes.ST || stId != null) && stId != null && stDirectorStore != null -> {
            runCatching {
                val target = stDirectorStore.load().presets.firstOrNull { it.id == stId }
                if (target != null) {
                    stDirectorStore.setActivePreset(target.id)
                    appliedDirector = target.name
                }
            }
        }
    }

    if (singleDirectorId != null && directorStore != null) {
        runCatching {
            val target = directorStore.load().presets.firstOrNull { it.id == singleDirectorId }
            if (target != null) {
                directorStore.setActivePreset(target.id)
                if (appliedDirector == null) appliedDirector = target.name
            }
        }
    }

    return LinkedPresetApplyResult(
        appliedStyleName = appliedStyle,
        appliedDirectorName = appliedDirector
    )
}
