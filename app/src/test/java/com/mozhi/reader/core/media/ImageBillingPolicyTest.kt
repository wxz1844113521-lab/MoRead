package com.mozhi.reader.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageBillingPolicyTest {
    @Test
    fun defaultsUseSafeFreeTierAnd23Steps() {
        val defaults = ImageApiSettings()
        assertEquals(23, defaults.steps)
        assertTrue(defaults.freeTierOnly)
        assertEquals("", defaults.systemPrompt)
        assertEquals("", defaults.userMessagePrefix)

        val nai = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            model = "nai-diffusion-4-5-full",
            size = "1024x1536",
            steps = 23,
            freeTierOnly = true
        )
        assertEquals("832x1216", nai.effectiveSize)
        assertEquals(23, nai.effectiveSteps())
        assertEquals(ImageBillingTier.FREE, nai.estimatedBillingTier())

        val landscape = ImageApiSettingsStore.clampToNovelAiFreeTier("1536x1024")
        assertEquals("1216x832", landscape)

        val squareClamped = ImageApiSettingsStore.clampToNovelAiFreeTier("2048x2048")
        assertEquals("1024x1024", squareClamped)

        val paid = nai.copy(freeTierOnly = false, steps = 35)
        assertEquals("1024x1536", paid.effectiveSize)
        assertEquals(ImageBillingTier.PAID_ANLAS, paid.estimatedBillingTier())
    }

    @Test
    fun officialNovelAiManualGenerationDoesNotRepeatBillingConfirmation() {
        val official = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "nai-diffusion-4-5-full",
            size = "832x1216",
            steps = 23,
            freeTierOnly = true
        )
        assertEquals(ImageBillingRisk.FREE_SAFE, official.billingRisk())
        assertFalse(official.billingRisk().requiresManualConfirmation)

        val paid = official.copy(size = "1024x1536", freeTierOnly = false)
        assertEquals(ImageBillingRisk.OFFICIAL_PAID_OR_UNKNOWN, paid.billingRisk())
        assertFalse(paid.billingRisk().requiresManualConfirmation)
        assertTrue(paid.billingRisk().pausesAutomation)
    }

    @Test
    fun novelAiDialectRelaysStayClampedButNeverPromiseFreeBilling() {
        val relay = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://api.example-relay.test",
            model = "nai-diffusion-4-5-full",
            size = "1536x1024",
            steps = 50,
            freeTierOnly = true
        )
        assertEquals("1216x832", relay.effectiveSize)
        assertEquals(ImageApiSettingsStore.FREE_TIER_MAX_STEPS, relay.effectiveSteps())
        assertEquals(ImageBillingRisk.RELAY_UNKNOWN, relay.billingRisk())
        assertTrue(relay.billingSummary().contains("实际费用未知"))

        val passThrough = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_CHAT,
            baseUrl = "https://relay.example.test/v1",
            model = "nai-diffusion-4-5-full",
            size = "832x1216",
            steps = 23
        )
        assertEquals(ImageBillingRisk.RELAY_UNKNOWN, passThrough.billingRisk())
    }

    @Test
    fun nonNovelDialectProviderDoesNotRaiseNovelAiBillingConfirmation() {
        val openAi = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES,
            baseUrl = "https://api.openai.test/v1",
            model = "gpt-image-1",
            size = "1024x1024"
        )

        assertEquals(ImageBillingRisk.OTHER_PROVIDER, openAi.billingRisk())
        assertFalse(openAi.billingRisk().requiresManualConfirmation)
    }

    @Test
    fun billingDecisionCarriesEffectiveRequestAndAutomationPolicy() {
        val safe = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "nai-diffusion-4-5-full",
            size = "1536x1024",
            steps = 50,
            freeTierOnly = true
        ).billingDecision("2048x2048")
        assertEquals("1024x1024", safe.effectiveSize)
        assertEquals(ImageApiSettingsStore.FREE_TIER_MAX_STEPS, safe.effectiveSteps)
        assertFalse(safe.requiresManualConfirmation)
        assertFalse(safe.pausesAutomation)

        val paid = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "nai-diffusion-4-5-full",
            size = "1024x1536",
            steps = 35,
            freeTierOnly = false
        ).billingDecision()
        assertEquals("1024x1536", paid.effectiveSize)
        assertEquals(35, paid.effectiveSteps)
        assertFalse(paid.requiresManualConfirmation)
        assertTrue(paid.pausesAutomation)
        assertTrue(paid.summary.contains("可能触发"))

        val relay = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://relay.example.test",
            model = "nai-diffusion-4-5-full",
            size = "1536x1024",
            steps = 50,
            freeTierOnly = true
        ).billingDecision()
        assertEquals("1216x832", relay.effectiveSize)
        assertFalse(relay.requiresManualConfirmation)
        // User-configured NovelAI relays no longer pause background automation.
        assertFalse(relay.pausesAutomation)
        assertTrue(relay.summary.contains("实际费用未知"))
    }
}
