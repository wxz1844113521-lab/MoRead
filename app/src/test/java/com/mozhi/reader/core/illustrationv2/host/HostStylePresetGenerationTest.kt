package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HostStylePresetGenerationTest {
    private fun preset(size: String? = null, aspect: String? = null) = StylePreset(
        id = "p",
        name = "Preset",
        artistTags = "ink",
        boundSize = size,
        recommendedAspect = aspect
    )

    @Test fun pixelProviderGetsPresetSizeThroughSettingsGuardRails() {
        val novelAi = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        assertEquals("832x1216", stylePresetTargetSize(preset(size = "832x1216"), novelAi))
        assertEquals("1216x832", stylePresetTargetSize(preset(size = "1536x1024"), novelAi))
        assertEquals(
            "1536x1024",
            stylePresetTargetSize(preset(size = "1536x1024"), novelAi.copy(freeTierOnly = false))
        )
        assertEquals("1216x832", stylePresetTargetSize(preset(aspect = "16:9"), novelAi))

        val sd = ImageApiSettings(provider = ImageApiProvider.SD_WEBUI, model = "sd_xl_base_1.0")
        assertEquals("1024x1536", stylePresetTargetSize(preset(size = "1024x1536"), sd))
        val openAi = ImageApiSettings(provider = ImageApiProvider.OPENAI_IMAGES, model = "gpt-image-1")
        assertEquals("1024x1024", stylePresetTargetSize(preset(size = "1024x1024"), openAi))
        val comfy = ImageApiSettings(provider = ImageApiProvider.COMFYUI)
        assertEquals("832x1216", stylePresetTargetSize(preset(size = "832x1216"), comfy))
        assertNull(stylePresetTargetSize(null, novelAi))
        assertNull(stylePresetTargetSize(preset(), novelAi))
    }

    @Test fun aspectProviderMapsPixelsToAspectRatioInsteadOfTargetSize() {
        val gemini = ImageApiSettings(provider = ImageApiProvider.GEMINI, model = "gemini-2.5-flash-image",
            aspectRatio = "16:9", resolution = "2K")
        val grok = ImageApiSettings(provider = ImageApiProvider.GROK, model = "grok-imagine-image")

        assertEquals("2:3", stylePresetAspectRatio(preset(size = "832x1216")))
        assertEquals("3:2", stylePresetAspectRatio(preset(size = "1216x832")))
        assertEquals("1:1", stylePresetAspectRatio(preset(size = "1024x1024")))
        assertEquals("2:3", stylePresetAspectRatio(preset(size = "1024x1536")))
        assertEquals("3:2", stylePresetAspectRatio(preset(aspect = "3:2")))
        assertNull(stylePresetAspectRatio(preset()))
        assertNull(stylePresetAspectRatio(null))

        assertNull(stylePresetTargetSize(preset(size = "832x1216"), gemini))
        assertNull(stylePresetTargetSize(preset(size = "832x1216"), grok))

        val generation = stylePresetGenerationParameters(preset(size = "832x1216"), gemini)
        assertNotNull(generation)
        assertEquals("2:3", generation!!.aspectRatio)
        assertEquals("2K", generation.resolution)
        assertNull(generation.steps)
        assertNull(generation.sampler)
        assertNull(generation.scale)

        assertEquals("3:2", stylePresetGenerationParameters(preset(size = "1216x832"), grok)!!.aspectRatio)
        assertNull(stylePresetGenerationParameters(preset(), gemini))
        assertNull(stylePresetGenerationParameters(null, gemini))
    }

    @Test fun samplingBindingStillOverridesRecipeGenerationAndRespectsFreeTier() {
        val settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        val bound = StylePreset(
            id = "bound",
            name = "Bound",
            boundSteps = 40,
            boundScale = 6.5f,
            boundSampler = "k_euler_ancestral"
        )
        val generation = stylePresetGenerationParameters(bound, settings)
        assertNotNull(generation)
        assertEquals(ImageApiSettingsStore.FREE_TIER_MAX_STEPS, generation!!.steps)
        assertEquals(6.5f, generation.scale!!, 0.001f)
        assertEquals("k_euler_ancestral", generation.sampler)

        val paid = stylePresetGenerationParameters(bound, settings.copy(freeTierOnly = false))!!
        assertEquals(40, paid.steps)

        // Pixel-size preset without bound sampling stays out of recipe generation for pixel providers.
        assertNull(stylePresetGenerationParameters(preset(size = "832x1216"), settings))
    }
}