package com.mozhi.reader.core.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePromptDialectTest {
    @Test
    fun novelAiModelOnOpenAiImagesUsesDanbooruDialect() {
        val settings = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES,
            baseUrl = "https://api.example.test/v1",
            model = "nai-diffusion-4-5-full"
        )
        assertTrue(settings.usesNovelAiDialect())
    }

    @Test
    fun ordinaryOpenAiImageModelKeepsNaturalLanguage() {
        val settings = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES,
            baseUrl = "https://api.example.test/v1",
            model = "gpt-image-1"
        )
        assertFalse(settings.usesNovelAiDialect())
    }

    @Test
    fun novelAiProviderAlwaysUsesDanbooruDialect() {
        val settings = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "custom-model"
        )
        assertTrue(settings.usesNovelAiDialect())
    }

    @Test
    fun novelAiModelOnRelayOffersPortraitSizes() {
        val settings = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES,
            baseUrl = "https://api.example.test/v1",
            model = "nai-diffusion-4-5-full"
        )
        assertEquals("832x1216", settings.sizeOptions().first())
        assertTrue(settings.usesPassThroughRelay())
    }

    @Test
    fun ordinaryModelKeepsOpenAiSizesAndIsNotRelay() {
        val settings = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES,
            baseUrl = "https://api.example.test/v1",
            model = "gpt-image-1"
        )
        assertEquals("1024x1024", settings.sizeOptions().first())
        assertFalse(settings.usesPassThroughRelay())
    }

    @Test
    fun aspectRatioProvidersDoNotExposePixelSizeOptions() {
        val gemini = ImageApiSettings(provider = ImageApiProvider.GEMINI, model = "gemini-2.5-flash-image")
        val grok = ImageApiSettings(provider = ImageApiProvider.GROK, model = "grok-imagine-image")

        assertTrue(gemini.sizeOptions().isEmpty())
        assertTrue(grok.sizeOptions().isEmpty())
    }
}
