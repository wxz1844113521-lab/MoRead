package com.mozhi.reader.core.illustration.automation

enum class IllustrationAutomationMode {
    MANUAL,
    SMART_ASSISTED,
    AUTO_ILLUSTRATION,
    IMMERSIVE
}

enum class IllustrationDensity {
    ADAPTIVE,
    MINIMAL,
    STANDARD,
    RICH,
    COMIC,
    CUSTOM
}

data class IllustrationAutomationPolicy(
    val mode: IllustrationAutomationMode = IllustrationAutomationMode.MANUAL,
    val density: IllustrationDensity = IllustrationDensity.ADAPTIVE,
    val customImageCount: Int = 4,
    val dailyImageLimit: Int = 5,
    val preGenerateChapters: Int = 1,
    val immersiveAuthorized: Boolean = false
) {
    fun validate() {
        require(dailyImageLimit in 1..100) { "dailyImageLimit must be between 1 and 100" }
        require(customImageCount in 1..20) { "customImageCount must be between 1 and 20" }
        require(preGenerateChapters in 0..10) { "preGenerateChapters must be between 0 and 10" }
        require(mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized) {
            "Immersive mode requires explicit authorization"
        }
    }
}
