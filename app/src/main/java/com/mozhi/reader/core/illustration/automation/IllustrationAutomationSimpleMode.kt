package com.mozhi.reader.core.illustration.automation

/**
 * Simplified 2-toggle UI projection of the 4 underlying [IllustrationAutomationMode] values.
 * Keeps Room entities, DAO queries and stored enum names 100% backward-compatible.
 */
data class IllustrationAutomationSimpleState(
    val autoIllustrateWhileReading: Boolean = false,
    val reviewBeforeGenerating: Boolean = false
) {
    fun toPolicy(existing: IllustrationAutomationPolicy = IllustrationAutomationPolicy()): IllustrationAutomationPolicy {
        val (mode, authorized) = when {
            !autoIllustrateWhileReading -> IllustrationAutomationMode.MANUAL to existing.immersiveAuthorized
            reviewBeforeGenerating -> IllustrationAutomationMode.SMART_ASSISTED to existing.immersiveAuthorized
            else -> IllustrationAutomationMode.IMMERSIVE to true
        }
        return existing.copy(
            mode = mode,
            immersiveAuthorized = authorized
        )
    }
}

fun IllustrationAutomationPolicy.toSimpleState(): IllustrationAutomationSimpleState = when (mode) {
    IllustrationAutomationMode.MANUAL -> IllustrationAutomationSimpleState(
        autoIllustrateWhileReading = false,
        reviewBeforeGenerating = false
    )
    IllustrationAutomationMode.SMART_ASSISTED -> IllustrationAutomationSimpleState(
        autoIllustrateWhileReading = true,
        reviewBeforeGenerating = true
    )
    IllustrationAutomationMode.AUTO_ILLUSTRATION,
    IllustrationAutomationMode.IMMERSIVE -> IllustrationAutomationSimpleState(
        autoIllustrateWhileReading = true,
        reviewBeforeGenerating = false
    )
}
