package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.AiClientException
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.TimeoutCancellationException

internal const val AUTOMATION_MAX_RETRY_ATTEMPTS = 3

/**
 * Decides whether a failed automation worker run is worth retrying with WorkManager.
 * Safe pre-billing transient upstream / network failures retry until [maxRetryAttempts];
 * timeouts, unknown outcomes (may already be billed), and deterministic failures stop immediately.
 */
internal fun shouldRetryAutomationFailure(
    error: Throwable,
    runAttemptCount: Int,
    maxRetryAttempts: Int = AUTOMATION_MAX_RETRY_ATTEMPTS
): Boolean {
    if (runAttemptCount >= maxRetryAttempts) return false
    val chain = generateSequence(error) { it.cause }.take(8).toList()
    if (chain.any {
            it is AiClientException.Timeout ||
                it is SocketTimeoutException ||
                it is TimeoutException ||
                it is TimeoutCancellationException ||
                it.message?.contains("UNKNOWN_RESULT", ignoreCase = true) == true
        }) return false
    val status = httpStatusCodeOf(error)
    if (status == 504) return false
    if (isTransientPlanningError(error)) return true
    if (status != null && status in 400..499) return false
    if (chain.any { it is AiClientException.InvalidKey }) return false
    if (chain.any { it is IllegalArgumentException || it is IllegalStateException }) return false
    return chain.any { it is AiClientException.Network || it is IOException }
}