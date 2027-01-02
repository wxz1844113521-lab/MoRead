package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask

enum class IllustrationAutomationRequestStage {
    TEXT_ANALYSIS,
    IMAGE_GENERATION
}

enum class IllustrationAutomationOutcome {
    NEEDS_APPROVAL,
    NEEDS_ADOPTION,
    WAITING_FOR_READER,
    COMPLETED,
    PAUSED,
    UNKNOWN_RESULT,
    FAILED
}

interface IllustrationAutomationProgress {
    suspend fun beforeTextAnalysis(sessionId: String = "")

    suspend fun analysisPrepared(sessionId: String, expectedImages: Int)

    /** Updates expected image count while already generating without overwriting status or activeRequests. */
    suspend fun updateExpectedImages(sessionId: String, expectedImages: Int) = Unit

    /** Releases a text-analysis slot and restores QUEUED before falling back to a secondary planner. */
    suspend fun resetTextAnalysisForFallback() = Unit

    suspend fun beforeImageRequest(requestKey: String, count: Int)

    suspend fun imageRequestFinished(requestKey: String) = Unit

    suspend fun imageGenerated(sessionId: String, expectedImages: Int, generatedImages: Int)

    suspend fun imagesAdopted(sessionId: String, adoptedImages: Int)

    suspend fun beforeAutomaticAdoption()
}

interface IllustrationAutomationProcessor {
    /**
     * Host implementation performs the selected mode's analysis/generation workflow.
     * It must call progress immediately before every paid request, report successful images,
     * call beforeAutomaticAdoption immediately before adopting images, report adoption
     * progress with imagesAdopted, and only return
     * COMPLETED after that explicit immersive authorization check succeeds.
     */
    suspend fun process(
        task: IllustrationAutomationTask,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress
    ): IllustrationAutomationOutcome

    /**
     * Pipeline-aware overload that fires [onPlanningCompleted] once the chapter's LLM planning
     * phase finishes (or on exit), allowing the next chapter to start planning while this chapter
     * finishes drawing.
     */
    suspend fun process(
        task: IllustrationAutomationTask,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress,
        onPlanningCompleted: () -> Unit
    ): IllustrationAutomationOutcome = try {
        process(task, policy, progress)
    } finally {
        onPlanningCompleted()
    }
}
