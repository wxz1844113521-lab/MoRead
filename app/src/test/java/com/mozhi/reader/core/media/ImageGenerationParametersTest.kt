package com.mozhi.reader.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenerationParametersTest {
    @Test fun formatsPositiveAndNegativePromptsWithSingleParameterLine() {
        val text = ImageGenerationParameters.format(
            prompt = "a cat, 1girl",
            negative = "lowres, bad hands",
            steps = 28,
            sampler = "Euler",
            scale = 5.5f,
            seed = 1234L,
            width = 832,
            height = 1216,
            model = "nai-diffusion-4-5-full"
        )
        assertEquals(
            "a cat, 1girl\n\nNegative prompt: lowres, bad hands\n" +
                "Steps: 28, Sampler: Euler, CFG scale: 5.5, Seed: 1234, " +
                "Size: 832x1216, Model: nai-diffusion-4-5-full",
            text
        )
    }

    @Test fun omitsMissingFieldsAndTrimsPrompt() {
        val text = ImageGenerationParameters.format(prompt = "  a dog  ")
        assertEquals("a dog", text)
        assertTrue(text.lines().size == 1)
    }

    @Test fun integralScaleHasNoTrailingZeros() {
        val text = ImageGenerationParameters.format(prompt = "x", scale = 7f)
        assertTrue(text.endsWith("CFG scale: 7"))
    }
}
