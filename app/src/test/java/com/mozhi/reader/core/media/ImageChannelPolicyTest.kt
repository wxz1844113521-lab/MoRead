package com.mozhi.reader.core.media

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ImageChannelPolicyTest {
    @Test fun providerRestrictionUsesExactHostAndCannotBeOverriddenByFalseFlag() {
        for (url in listOf("https://AI01.TELEAPI.TOP/draw-api/v1", "https://imageic-online-free.rros.de5.net/draw/", "https://mengmaai.pro:443/v1")) {
            assertTrue(ImageApiSettings(baseUrl = url, sfwOnly = false).isSfwOnly)
            assertTrue(ImageProviderProfile(baseUrl = url).isSfwOnly)
        }
        assertFalse(ImageApiSettings(baseUrl = "https://mengmaai.pro.example.test").isSfwOnly)
        assertFalse(ImageApiSettings(baseUrl = "https://other.test/mengmaai.pro").isSfwOnly)
        assertTrue(ImageApiSettings(baseUrl = "https://other.test", sfwOnly = true).isSfwOnly)
    }

    @Test fun oldProfilesAndRecipesRemainReadableWithoutNewCapabilityFields() {
        val old = Json.decodeFromString<ImageProviderProfile>("""{"baseUrl":"https://mengmaai.pro","model":"fixture"}""")
        assertFalse(old.sfwOnly)
        assertTrue(old.isSfwOnly)
        val recipe = com.mozhi.reader.ai.media.ImageRecipeCodec.decode("""{"automaticRouting":true,"generationChannelPresetId":"a"}""")!!
        assertFalse(recipe.generationChannelBound)
    }

    @Test fun dnsAbsoluteAndHttpCanonicalHostsKeepTheSameProviderRestriction() {
        for (url in listOf("https://ai01.teleapi.top./draw-api/v1",
            "https://imageic-online-free.rros.de5.net./draw/", "https://MENGMAAI.PRO.:443/v1",
            "https://%6dengmaai.pro/v1")) {
            assertTrue(url, ImageApiSettings(baseUrl = url).isSfwOnly)
            assertTrue(url, ImageProviderProfile(baseUrl = url).isSfwOnly)
        }
        assertFalse(ImageApiSettings(baseUrl = "https://mengmaai.pro.example.test./v1").isSfwOnly)
    }
}
