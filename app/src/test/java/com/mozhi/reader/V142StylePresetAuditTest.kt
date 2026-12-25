package com.mozhi.reader

import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.feature.settings.NOVELAI_SAFE_PREFIX_BUDGET_CHARS
import com.mozhi.reader.feature.settings.StyleAuditCode
import com.mozhi.reader.feature.settings.StyleAuditSeverity
import com.mozhi.reader.feature.settings.auditStylePrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V142StylePresetAuditTest {

    @Test
    fun healthyShortPrefixReportsNoWarningsOrDuplicates() {
        val prefix = "0.8::artist:mist_painter::, 1.1::artist:paper_ink::, masterpiece, best quality"
        val report = auditStylePrompt(
            fixedPositive = prefix,
            negative = "lowres, watermark",
            capabilities = null,
            hasStyleRefs = false
        )

        assertEquals(prefix.length, report.prefixCharCount)
        assertEquals(NOVELAI_SAFE_PREFIX_BUDGET_CHARS, report.budgetChars)
        assertEquals(prefix.length.toFloat() / 1000f, report.budgetRatio, 0.0001f)
        assertFalse(report.hasWarnings)
        assertTrue(report.issues.isEmpty())
    }

    @Test
    fun prefixBudgetThresholdTriggersOnlyStrictlyAbove35Percent() {
        val exact350 = "a".repeat(350)
        val okReport = auditStylePrompt(fixedPositive = "  $exact350  ", negative = "", capabilities = null, hasStyleRefs = false)
        assertEquals(350, okReport.prefixCharCount)
        assertEquals(0.35f, okReport.budgetRatio, 0.0001f)
        assertTrue(okReport.issues.none { it.code == StyleAuditCode.PREFIX_TOO_LONG })

        val over351 = "a".repeat(351)
        val warnReport = auditStylePrompt(fixedPositive = over351, negative = "", capabilities = null, hasStyleRefs = false)
        val issue = warnReport.issues.first { it.code == StyleAuditCode.PREFIX_TOO_LONG }
        assertEquals(StyleAuditSeverity.WARNING, issue.severity)
        assertTrue(warnReport.hasWarnings)

        val over1200 = "b".repeat(1200)
        val extremeReport = auditStylePrompt(fixedPositive = over1200, negative = "", capabilities = null, hasStyleRefs = false)
        assertEquals(1.2f, extremeReport.budgetRatio, 0.0001f)
        assertEquals(120, extremeReport.budgetPercent)
    }

    @Test
    fun detectsOddWeightMarkersAndUnbalancedBrackets() {
        val oddPositive = auditStylePrompt(
            fixedPositive = "0.8::artist:foo, masterpiece",
            negative = "",
            capabilities = null,
            hasStyleRefs = false
        )
        val oddIssue = oddPositive.issues.first { it.code == StyleAuditCode.UNBALANCED_SYNTAX }
        assertEquals(StyleAuditSeverity.WARNING, oddIssue.severity)
        assertTrue(oddIssue.detail.contains("::"))

        val oddNegative = auditStylePrompt(
            fixedPositive = "masterpiece",
            negative = "-1.2::text, watermark",
            capabilities = null,
            hasStyleRefs = false
        )
        assertTrue(oddNegative.issues.any { it.code == StyleAuditCode.UNBALANCED_SYNTAX && it.detail.contains("::") })

        val mismatchedBrackets = auditStylePrompt(
            fixedPositive = "((artist:foo), [ink_wash, {lighting}",
            negative = "",
            capabilities = null,
            hasStyleRefs = false
        )
        val bracketIssue = mismatchedBrackets.issues.first { it.code == StyleAuditCode.UNBALANCED_SYNTAX }
        assertTrue(bracketIssue.detail.contains("()"))
        assertTrue(bracketIssue.detail.contains("[]"))
        assertFalse(bracketIssue.detail.contains("{}"))

        val crossFieldMismatch = auditStylePrompt(
            fixedPositive = "(artist:foo",
            negative = "bad)",
            capabilities = null,
            hasStyleRefs = false
        )
        assertTrue(crossFieldMismatch.issues.any { it.code == StyleAuditCode.UNBALANCED_SYNTAX && it.detail.contains("()") })

        val reversedOrder = auditStylePrompt(
            fixedPositive = ")artist:foo(",
            negative = "",
            capabilities = null,
            hasStyleRefs = false
        )
        assertTrue(reversedOrder.issues.any { it.code == StyleAuditCode.UNBALANCED_SYNTAX && it.detail.contains("()") })
    }

    @Test
    fun detectsDuplicateTagsIgnoringWeightsCaseAndUnderscores() {
        val report = auditStylePrompt(
            fixedPositive = "0.8::artist:foo::, best_quality, 1.2::Artist:foo::, best quality, masterpiece",
            negative = "",
            capabilities = null,
            hasStyleRefs = false
        )

        val dup = report.issues.first { it.code == StyleAuditCode.DUPLICATE_TAGS }
        assertEquals(StyleAuditSeverity.INFO, dup.severity)
        assertEquals(2, dup.count)
        assertTrue(dup.detail.lowercase().contains("artist:foo"))
        assertTrue(dup.detail.lowercase().contains("best quality"))
        assertFalse(report.hasWarnings)
    }

    @Test
    fun evaluatesNativeExclusiveVibeOnlyAndRelayCapabilities() {
        val nativeCaps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 1,
            vibe = true,
            exclusiveCharacterAndStyle = true
        )
        val nativeNoRefs = auditStylePrompt(
            fixedPositive = "masterpiece",
            negative = "",
            capabilities = nativeCaps,
            hasStyleRefs = false
        )
        assertTrue(nativeNoRefs.issues.any { it.code == StyleAuditCode.CHARACTER_LOCK_SUPPORTED })
        assertTrue(nativeNoRefs.issues.none { it.code == StyleAuditCode.EXCLUSIVE_STYLE_YIELD })
        assertFalse(nativeNoRefs.hasWarnings)

        val nativeWithStyleRefs = auditStylePrompt(
            fixedPositive = "masterpiece",
            negative = "",
            capabilities = nativeCaps,
            hasStyleRefs = true
        )
        assertTrue(nativeWithStyleRefs.issues.any { it.code == StyleAuditCode.CHARACTER_LOCK_SUPPORTED })
        val exclusive = nativeWithStyleRefs.issues.first { it.code == StyleAuditCode.EXCLUSIVE_STYLE_YIELD }
        assertEquals(StyleAuditSeverity.WARNING, exclusive.severity)

        val vibeOnlyCaps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 0,
            vibe = true,
            exclusiveCharacterAndStyle = true
        )
        val vibeOnly = auditStylePrompt(
            fixedPositive = "masterpiece",
            negative = "",
            capabilities = vibeOnlyCaps,
            hasStyleRefs = true
        )
        assertTrue(vibeOnly.issues.any { it.code == StyleAuditCode.CHANNEL_VIBE_ONLY })
        assertTrue(vibeOnly.issues.none { it.code == StyleAuditCode.CHARACTER_LOCK_SUPPORTED })
        assertTrue(vibeOnly.issues.none { it.code == StyleAuditCode.EXCLUSIVE_STYLE_YIELD })

        val relayCaps = ImageCapabilities(
            maxReferences = 0,
            maxCharacterReferences = 0,
            vibe = false,
            exclusiveCharacterAndStyle = true
        )
        val relay = auditStylePrompt(
            fixedPositive = "masterpiece",
            negative = "",
            capabilities = relayCaps,
            hasStyleRefs = true
        )
        assertTrue(relay.issues.any { it.code == StyleAuditCode.CHANNEL_NO_REFERENCES })
        assertTrue(relay.issues.none { it.code == StyleAuditCode.CHARACTER_LOCK_SUPPORTED })
        assertTrue(relay.issues.none { it.code == StyleAuditCode.EXCLUSIVE_STYLE_YIELD })
    }

    @Test
    fun ordersWarningsAheadOfInfoByPriority() {
        val nativeCaps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 1,
            vibe = true,
            exclusiveCharacterAndStyle = true
        )
        val longBroken = "0.9::artist:dup, artist:dup, " + "x".repeat(380)
        val report = auditStylePrompt(
            fixedPositive = longBroken,
            negative = "",
            capabilities = nativeCaps,
            hasStyleRefs = true
        )

        val codes = report.issues.map { it.code }
        assertEquals(StyleAuditCode.UNBALANCED_SYNTAX, codes[0])
        assertEquals(StyleAuditCode.PREFIX_TOO_LONG, codes[1])
        assertEquals(StyleAuditCode.EXCLUSIVE_STYLE_YIELD, codes[2])
        assertEquals(StyleAuditCode.DUPLICATE_TAGS, codes[3])
        assertEquals(StyleAuditCode.CHARACTER_LOCK_SUPPORTED, codes[4])
    }
}
