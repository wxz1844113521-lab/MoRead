package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.AiClientException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IllustrationAutomationAvailabilityTest {
    @Test fun missingActivePresetIsReportedBeforeTaskScheduling() = runBlocking {
        val issue = automationConfigurationIssue {
            throw IllegalArgumentException("请先将已保存的 NovelAI 原生方案设为当前生图方案。")
        }

        assertEquals(AutomationConfigurationIssue.NO_ACTIVE_SCHEME, issue)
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
}
