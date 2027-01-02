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
    val mapped = localizedAutomationErrorRes(clean)
    return if (mapped != null) stringResource(mapped) else clean
}

internal fun localizedAutomationErrorRes(raw: String): Int? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    val lower = clean.lowercase()
    return when {
        clean.startsWith("Request outcome is unknown", ignoreCase = true) ->
            R.string.v139_queue_error_unknown_result
        clean.startsWith("Retrying as a new attempt", ignoreCase = true) ->
            R.string.v139_queue_error_retrying
        clean.startsWith("Automation disabled", ignoreCase = true) ->
            R.string.v139_queue_error_disabled
        clean.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } -> null
        Regex("""\b(401|403)\b""").containsMatchIn(lower) ||
            "unauthorized" in lower || "forbidden" in lower || "invalid api key" in lower || "invalid_api_key" in lower ->
            R.string.v146_auto_err_auth
        Regex("""\b402\b""").containsMatchIn(lower) ||
            "payment required" in lower || "insufficient" in lower || "quota" in lower || "credit" in lower ->
            R.string.v146_auto_err_budget
        Regex("""\b429\b""").containsMatchIn(lower) ||
            "rate limit" in lower || "too many requests" in lower ->
            R.string.v146_auto_err_rate_limit
        Regex("""\b504\b""").containsMatchIn(lower) ||
            "timeout" in lower || "timed out" in lower ->
            R.string.v146_auto_err_timeout
        Regex("""\b(500|502|503)\b""").containsMatchIn(lower) ||
            "bad gateway" in lower || "service unavailable" in lower || "internal server error" in lower ->
            R.string.v146_auto_err_server
        "content filter" in lower || "safety" in lower || "prohibited" in lower || "policy violation" in lower ->
            R.string.v146_auto_err_filter
        "unable to resolve host" in lower || "connectexception" in lower || "connection reset" in lower ||
            "socketexception" in lower || "eofexception" in lower || "network" in lower ->
            R.string.v146_auto_err_network
        else -> null
    }
}
