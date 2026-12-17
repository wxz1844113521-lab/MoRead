package com.mozhi.reader.feature.illustrationv2

import org.junit.Assert.*
import org.junit.Test

class IllustrationV2StateTest {
    private val ready = IllustrationShotUi("shot", "Shot", "Anchor", review = ReviewStatus.CURRENT,
        generationAllowed = true)

    @Test fun staleReviewUnknownResultAndWarningsBlockSending() {
        assertTrue(ready.canGenerate)
        assertFalse(ready.copy(review = ReviewStatus.STALE).canGenerate)
        assertFalse(ready.copy(status = ShotStatus.UNKNOWN).canGenerate)
        assertFalse(ready.copy(status = ShotStatus.GENERATING).canGenerate)
        assertFalse(ready.copy(notices = listOf(IllustrationNotice("Unresolved required rule"))).canGenerate)
    }

    @Test fun resumeOnlyIncludesExplicitlyUnstartedReviewedShots() {
        val state = IllustrationStoryboardState(settings = GenerationSettingsSummary(configured = true),
            shots = listOf(ready), resumeAllowed = true)
        assertTrue(state.canResume)
        assertFalse(state.copy(shots = listOf(ready.copy(status = ShotStatus.UNKNOWN))).canResume)
        assertFalse(state.copy(shots = listOf(ready.copy(status = ShotStatus.FAILED))).canResume)
        assertFalse(state.copy(shots = listOf(ready.copy(review = ReviewStatus.STALE))).canResume)
        assertFalse(state.copy(running = true).canResume)
    }

    @Test fun adoptionRequiresSelectedAvailableAssetAndExplicitPermission() {
        val version = IllustrationVersionUi("v1", "Version 1", "/test/image.png", assetAvailable = true)
        val shot = ready.copy(versions = listOf(version), selectedVersionId = "v1", adoptionAllowed = true)
        assertTrue(shot.canAdopt)
        assertFalse(shot.copy(selectedVersionId = "missing").canAdopt)
        assertFalse(shot.copy(versions = listOf(version.copy(assetAvailable = false))).canAdopt)
        assertFalse(shot.copy(versions = listOf(version.copy(adopted = true))).canAdopt)
        assertFalse(shot.copy(adoptionAllowed = false).canAdopt)
    }

    @Test fun discreteExcerptsStaySeparateAndBlockingRulesPreventAnalysis() {
        val state = IllustrationReaderState(sourceExcerpts = listOf("First authorized passage", "Second discrete passage"),
            settings = GenerationSettingsSummary(configured = true), analysisAllowed = true)
        assertEquals(2, state.sourceExcerpts.size)
        assertTrue(state.canAnalyze)
        assertFalse(state.copy(rules = IllustrationRulesSummary(warnings = listOf(IllustrationNotice("Unknown variable")))).canAnalyze)
        assertFalse(state.copy(busy = true).canAnalyze)
        assertFalse(state.copy(sourceExcerpts = emptyList()).canAnalyze)
    }
}
