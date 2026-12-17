package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import org.junit.Assert.assertEquals
import org.junit.Test

class IllustrationDensityLimitTest {
    @Test
    fun customDensityUsesConfiguredTargetForAllSupportedValues() {
        for (target in 1..20) {
            val policy = IllustrationAutomationPolicy(
                density = IllustrationDensity.CUSTOM,
                customImageCount = target
            )

            assertEquals(target, illustrationDensityLimit(policy, chapterLength = 5000))
        }
    }

    @Test
    fun standardDensityModesRetainTheirExistingTargets() {
        assertEquals(2, illustrationDensityLimit(IllustrationAutomationPolicy(density = IllustrationDensity.MINIMAL), 5000))
        assertEquals(4, illustrationDensityLimit(IllustrationAutomationPolicy(density = IllustrationDensity.STANDARD), 5000))
        assertEquals(8, illustrationDensityLimit(IllustrationAutomationPolicy(density = IllustrationDensity.RICH), 5000))
        assertEquals(10, illustrationDensityLimit(IllustrationAutomationPolicy(density = IllustrationDensity.COMIC), 5000))
    }
}
