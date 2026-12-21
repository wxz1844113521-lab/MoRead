package com.mozhi.reader.feature.illustrationautomation

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R

/**
 * Maps known English system error strings persisted in automation task rows
 * into localized user-facing copy. Unknown messages pass through unchanged.
 */
@Composable
internal fun localizedAutomationError(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    return when {
        clean.startsWith("Request outcome is unknown", ignoreCase = true) ->
            stringResource(R.string.v139_queue_error_unknown_result)
        clean.startsWith("Retrying as a new attempt", ignoreCase = true) ->
            stringResource(R.string.v139_queue_error_retrying)
        clean.startsWith("Automation disabled", ignoreCase = true) ->
            stringResource(R.string.v139_queue_error_disabled)
        else -> clean
    }
}

internal fun localizedAutomationErrorRes(raw: String): Int? {
    val clean = raw.trim()
    return when {
        clean.startsWith("Request outcome is unknown", ignoreCase = true) ->
            R.string.v139_queue_error_unknown_result
        clean.startsWith("Retrying as a new attempt", ignoreCase = true) ->
            R.string.v139_queue_error_retrying
        clean.startsWith("Automation disabled", ignoreCase = true) ->
            R.string.v139_queue_error_disabled
        else -> null
    }
}
