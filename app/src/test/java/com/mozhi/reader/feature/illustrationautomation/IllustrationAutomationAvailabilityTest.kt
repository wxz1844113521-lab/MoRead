package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.host.NoActiveImageSchemeException
import com.mozhi.reader.core.illustrationv2.host.UnsupportedImageSchemeException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IllustrationAutomationAvailabilityTest {
    @Test fun missingActivePresetIsReportedBeforeTaskScheduling() = runBlocking {
        val issue = automationConfigurationIssue {
            throw NoActiveImageSchemeException("请先将已保存的生图方案设为当前生图方案。")
        }

        assertEquals(AutomationConfigurationIssue.NO_ACTIVE_SCHEME, issue)
    }

    @Test fun unsupportedSchemeIsReportedAsInvalidConfiguration() = runBlocking {
        val issue = automationConfigurationIssue {
            throw UnsupportedImageSchemeException("ST 多图导演仅支持 NovelAI tags 方案。")
        }

        assertEquals(AutomationConfigurationIssue.INVALID_CONFIGURATION, issue)
    }

    @Test fun genericValidationFailureIsReportedAsInvalidConfiguration() = runBlocking {
        val issue = automationConfigurationIssue {
            throw IllegalArgumentException("invalid local configuration")
        }

        assertEquals(AutomationConfigurationIssue.INVALID_CONFIGURATION, issue)
    }

    @Test fun missingCredentialIsReportedSpecifically() = runBlocking {
        val issue = automationConfigurationIssue { throw AiClientException.MissingKey("NovelAI") }

        assertEquals(AutomationConfigurationIssue.MISSING_CREDENTIAL, issue)
    }

    @Test fun noSavedNovelAiConfigurationIsReportedSpecifically() = runBlocking {
        val issue = automationConfigurationIssue { throw AiClientException.NotConfigured("NovelAI 原生生图方案") }

        assertEquals(AutomationConfigurationIssue.NO_NOVELAI_CONFIGURATION, issue)
    }

    @Test fun locallyValidNovelAiConfigurationAllowsScheduling() = runBlocking {
        var validated = false
        val issue = automationConfigurationIssue { validated = true }

        assertNull(issue)
        assertEquals(true, validated)
    }

    @Test fun cancellationIsNotConvertedIntoConfigurationFailure() = runBlocking {
        val cancellation = kotlinx.coroutines.CancellationException("cancelled")
        val observed = runCatching {
            automationConfigurationIssue { throw cancellation }
        }.exceptionOrNull()

        assertEquals(cancellation, observed)
    }

    @Test fun queuePlanPutsCurrentFirstDuringNormalReading() {
        val plan = automationQueuePlan(
            chapterIndex = 2,
            chapterCount = 10,
            preGenerateChapters = 2,
            chapterProgress = 0.1f,
            preferNextChapter = false
        )

        assertEquals(listOf(
            AutomationQueueTarget(2, IllustrationAutomationTask.Origin.CURRENT),
            AutomationQueueTarget(3, IllustrationAutomationTask.Origin.PREGENERATE),
            AutomationQueueTarget(4, IllustrationAutomationTask.Origin.PREGENERATE)
        ), plan)
    }

    @Test fun queuePlanPrioritizesNextChaptersPastMidpointAndSkipsCurrent() {
        val plan = automationQueuePlan(
            chapterIndex = 2,
            chapterCount = 10,
            preGenerateChapters = 2,
            chapterProgress = 0.6f,
            preferNextChapter = false
        )

        assertEquals(listOf(
            AutomationQueueTarget(3, IllustrationAutomationTask.Origin.PREGENERATE),
            AutomationQueueTarget(4, IllustrationAutomationTask.Origin.PREGENERATE)
        ), plan)
    }

    @Test fun queuePlanHonorsExplicitNextChapterPriorityThenQueuesCurrent() {
        val plan = automationQueuePlan(
            chapterIndex = 2,
            chapterCount = 10,
            preGenerateChapters = 1,
            chapterProgress = 0f,
            preferNextChapter = true
        )

        assertEquals(listOf(
            AutomationQueueTarget(3, IllustrationAutomationTask.Origin.PREGENERATE),
            AutomationQueueTarget(2, IllustrationAutomationTask.Origin.CURRENT)
        ), plan)
    }

    @Test fun queuePlanStillHandlesLastChapterAndDisabledPreGeneration() {
        assertEquals(
            listOf(AutomationQueueTarget(9, IllustrationAutomationTask.Origin.CURRENT)),
            automationQueuePlan(
                chapterIndex = 9,
                chapterCount = 10,
                preGenerateChapters = 2,
                chapterProgress = 0.2f,
                preferNextChapter = true
            )
        )
        assertEquals(
            listOf(AutomationQueueTarget(2, IllustrationAutomationTask.Origin.CURRENT)),
            automationQueuePlan(
                chapterIndex = 2,
                chapterCount = 10,
                preGenerateChapters = 0,
                chapterProgress = 0.9f,
                preferNextChapter = false
            )
        )
    }
}