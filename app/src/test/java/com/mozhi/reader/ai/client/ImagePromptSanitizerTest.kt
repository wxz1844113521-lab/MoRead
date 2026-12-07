package com.mozhi.reader.ai.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePromptSanitizerTest {
    @Test
    fun removesChineseTagsAndKeepsEnglishTags() {
        assertEquals(
            "masterpiece, 1girl, rainy street",
            ImageClientSupport.sanitizeEnglishTags("masterpiece, 水墨画, 1girl, 雨中的街道, rainy street")
        )
    }

    @Test
    fun stripsHanFromMixedTagWithoutDiscardingEnglishWords() {
        assertEquals(
            "1girl reading book",
            ImageClientSupport.sanitizeEnglishTags("1girl 读书 reading book")
        )
    }

    @Test
    fun stripsJapaneseAndEmojiBeforeTheyReachNovelAi() {
        assertEquals(
            "masterpiece, 1girl, night",
            ImageClientSupport.sanitizeEnglishTags("masterpiece, 星空の少女, 1girl, 🌙, night")
        )
    }

    @Test
    fun allChinesePromptStillFailsBeforeNetwork() {
        val error = runCatching {
            ImageClientSupport.sanitizeEnglishTags("星空下的小镇")
        }.exceptionOrNull()

        assertTrue(error is AiClientException.Unsupported)
    }

    @Test
    fun sanitizedRelayJsonContainsNoHanCharacters() {
        val clean = ImageClientSupport.sanitizeEnglishTags(
            "masterpiece, 星空下的少女, 1girl, 雨中的街道, night",
            "正面提示词"
        )

        assertFalse(clean.containsHan())
        assertEquals("masterpiece, 1girl, night", clean)
    }

    @Test
    fun nonEnglishPromptStillFailsBeforeNetwork() {
        val error = runCatching {
            ImageClientSupport.sanitizeEnglishTags("星空の少女, 🌙")
        }.exceptionOrNull()

        assertTrue(error is AiClientException.Unsupported)
    }

    @Test
    fun simplifiedFallbackRemovesWeightsBracketsAndDuplicates() {
        assertEquals(
            "masterpiece, 1girl, night",
            ImageClientSupport.simplifyEnglishTags(
                "(masterpiece:1.2), [1girl], [[night]], (masterpiece:1.1)"
            )
        )
    }

    @Test
    fun sanitizePreservesNovelAiWeightDelimitersAndDropsEmptyWeightShells() {
        assertEquals(
            "0.7::artist:freng::, 1.3::artist:mx2j::, year 2024",
            ImageClientSupport.sanitizeEnglishTags(
                "0.7::artist:freng::, 1.2::水墨画::, 1.3::artist:mx2j::, year 2024"
            )
        )
        assertEquals(
            "-3::multiple views, upscaled, blurry::",
            ImageClientSupport.sanitizeEnglishTags("-3::multiple views, upscaled, blurry::")
        )
    }

    @Test
    fun clampNovelAiPromptClosesDanglingWeightBlock() {
        val clipped = ImageClientSupport.clampNovelAiPrompt(
            "0.7::artist:freng, artist:modare, artist:mx2j::, masterpiece",
            maxChars = 34
        )
        assertTrue(clipped.endsWith("::"))
        assertEquals(2, Regex("::").findAll(clipped).count())
    }

    @Test
    fun simplifyStripsNovelAiWeightPrefixesAndSuffixes() {
        assertEquals(
            "artist:freng, artist:mx2j, year 2024",
            ImageClientSupport.simplifyEnglishTags("0.7::artist:freng::, 1.3::artist:mx2j::, year 2024")
        )
    }
}
