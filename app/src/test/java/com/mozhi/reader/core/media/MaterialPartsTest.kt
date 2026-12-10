package com.mozhi.reader.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialPartsTest {
    @Test fun layeredPartTagsSplitCommonAndStates() {
        val parsed = MaterialParts.parseLayeredPartTags(
            "medium_breasts|[exposed]cleavage, nipples|[nude]nipples, areolae"
        )

        assertEquals(listOf("medium_breasts"), parsed.common)
        assertEquals(listOf("cleavage", "nipples"), parsed.states["exposed"])
        assertEquals(listOf("nipples", "areolae"), parsed.states["nude"])
        assertNull(parsed.states["covered"])
    }

    @Test fun unknownStatePrefixFallsBackToCommon() {
        val parsed = MaterialParts.parseLayeredPartTags("slender|[unknown]bare_arms")

        assertEquals(listOf("slender", "[unknown]bare_arms"), parsed.common)
        assertTrue(parsed.states.isEmpty())
    }

    @Test fun outfitStatesAreSeparateFromCharacterStates() {
        val outfit = MaterialParts.parseLayeredPartTags(
            "white_shirt|[disheveled]open_shirt, shirt_lift|[covered]ignored",
            MaterialParts.KIND_OUTFIT
        )

        assertEquals(listOf("white_shirt", "[covered]ignored"), outfit.common)
        assertEquals(listOf("open_shirt", "shirt_lift"), outfit.states["disheveled"])
        assertNull(outfit.states["covered"])
    }

    @Test fun resolveAddsCommonTagsOnlyForRequestedState() {
        val raw = "fair_skin|[exposed]bare_shoulders|[nude]bare_shoulders, collarbone"

        assertEquals(listOf("fair_skin"), MaterialParts.resolvePartTagsForState(raw, null))
        assertEquals(listOf("fair_skin", "bare_shoulders"),
            MaterialParts.resolvePartTagsForState(raw, "exposed"))
        assertEquals(listOf("fair_skin"), MaterialParts.resolvePartTagsForState(raw, "covered"))
    }

    @Test fun mergeDeduplicatesAndKeepsStateOrder() {
        val merged = MaterialParts.mergeLayeredPartTags(
            "fair_skin|[nude]bare_legs",
            "fair_skin|[covered]collarbone|[nude]bare_legs, toes"
        )

        assertEquals("fair_skin|[covered]collarbone|[nude]bare_legs, toes", merged)
    }

    @Test fun splitKeepsCommasInsideParenthesesAndThousandsSeparators() {
        val tags = MaterialParts.splitTopLevelTags(
            "hatsune_miku_(vocaloid), 1,000_yen, (smile:1.2), <lora:style:0.8>"
        )

        assertEquals(listOf("hatsune_miku_(vocaloid)", " 1,000_yen", " (smile:1.2)", " <lora:style:0.8>"), tags)
    }

    @Test fun cleanSegmentsDeduplicateLoraCaseInsensitively() {
        val cleaned = MaterialParts.cleanTagSegments(
            "Smile, smile\n<lora:Style:0.7>, <LORA:style:0.7>"
        )

        assertEquals(listOf("Smile", "smile", "<lora:Style:0.7>"), cleaned)
    }

    @Test fun normalizePartKeyAcceptsEnglishChineseAndAliases() {
        assertEquals("breasts", MaterialParts.normalizePartKey(MaterialParts.KIND_CHARACTER, "BUST"))
        assertEquals("breasts", MaterialParts.normalizePartKey(MaterialParts.KIND_CHARACTER, "胸部"))
        assertEquals("top", MaterialParts.normalizePartKey(MaterialParts.KIND_OUTFIT, "上衣"))
        assertNull(MaterialParts.normalizePartKey(MaterialParts.KIND_CHARACTER, "not_a_part"))
    }

    @Test fun tokenEstimateCountsCjkPunctuationAndAsciiSeparately() {
        assertEquals(0, MaterialParts.estimateTagTokens("   "))
        // 10 个英文 → 2；4 个标点 → 2；合计 4。
        assertEquals(4, MaterialParts.estimateTagTokens("abcdefghij,()"))
        assertTrue(MaterialParts.estimateTagTokens("长发") > MaterialParts.estimateTagTokens("long_hair"))
    }

    @Test fun partsJsonRoundTripDropsBlankValues() {
        val encoded = MaterialParts.encodeParts(mapOf("hair" to "long_hair", "face" to " "))
        val decoded = MaterialParts.decodeParts(encoded)

        assertEquals(mapOf("hair" to "long_hair"), decoded)
        assertEquals(emptyMap<String, String>(), MaterialParts.decodeParts("not json"))
    }

    @Test fun joinPartsForStateRespectsSelectionAndOrder() {
        val parts = mapOf(
            "hair" to "long_hair",
            "face" to "blue_eyes|[exposed]blush",
            "breasts" to "medium_breasts"
        )

        assertEquals("long_hair, blue_eyes, medium_breasts",
            MaterialParts.joinPartsForState(MaterialParts.KIND_CHARACTER, parts, "covered"))
        assertEquals("blue_eyes, blush",
            MaterialParts.joinPartsForState(
                MaterialParts.KIND_CHARACTER, parts, "exposed", listOf("face")
            ))
    }
}
