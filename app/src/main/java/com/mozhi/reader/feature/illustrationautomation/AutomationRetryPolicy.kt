package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.AiClientException
import java.io.IOException

internal const val AUTOMATION_MAX_RETRY_ATTEMPTS = 3

/**
 * Decides whether a failed automation worker run is worth retrying with WorkManager.
 * Transient upstream / network failures retry until [maxRetryAttempts]; deterministic failures
 * (bad key/request, changed chapter, no visual scenes, invalid state) stop immediately so the task
 * never loops forever in the retry queue.
 */
internal fun shouldRetryAutomationFailure(
    error: Throwable,
    runAttemptCount: Int,
    maxRetryAttempts: Int = AUTOMATION_MAX_RETRY_ATTEMPTS
): Boolean {
    if (runAttemptCount >= maxRetryAttempts) return false
    if (isTransientPlanningError(error)) return true
    val status = httpStatusCodeOf(error)
    if (status != null && status in 400..499) return false
    val chain = generateSequence(error) { it.cause }.take(8).toList()
    if (chain.any { it is AiClientException.InvalidKey }) return false
    if (chain.any { it is IllegalArgumentException || it is IllegalStateException }) return false
    return chain.any {
        it is AiClientException.Network || it is AiClientException.Timeout || it is IOException
    }
}