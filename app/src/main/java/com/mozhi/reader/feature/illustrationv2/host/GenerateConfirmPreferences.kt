package com.mozhi.reader.feature.illustrationv2.host

import android.content.Context

/** Minimal preference store for the pre-generation confirmation dialog. */
class GenerateConfirmPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var skipGenerateConfirm: Boolean
        get() = prefs.getBoolean(KEY_SKIP, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SKIP, value).apply()
        }

    companion object {
        const val PREFS_NAME = "nai_generate_confirm"
        const val KEY_SKIP = "skip_generate_confirm"
    }
}