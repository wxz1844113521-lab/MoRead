package com.mozhi.reader.feature.settings

import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.InlineArtTweakKind
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPreset
import com.mozhi.reader.core.illustration.vision.StoryLookKind
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookTag
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageProviderProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalConfigPackTest {

    private fun samplePack(): PersonalConfigPack = PersonalConfigPack(
        exportedAt = 1_766_600_000_000L,
        includesSecrets = true,
        stylePresets = StylePresetPackSection(
            globalStyleId = "style-ink",
            bookStyleOverrides = mapOf("7" to "style-ink"),
            presets = listOf(
                StylePreset(
                    id = "style-ink",
                    name = "Ink Wash",
                    artistTags = "chinese ink wash, xieyi",
                    styleTags = "misty mountains, rice paper",
                    negativeTags = "lowres, watermark",
                    boundSize = "832x1216"
                )
            )
        ),
        customTweakTags = listOf(
            InlineArtTweakPreset(
                id = "custom-1",
                kind = InlineArtTweakKind.COMPOSITION,
                name = "Rain Window",
                instruction = "Frame the character softly behind a rain-streaked lattice window."
            )
        ),
        characterCards = mapOf(
            "7" to mapOf(
                "lin_wan" to CharacterCardMeta(
                    characterKey = "lin_wan",
                    permanentAppearance = "silver hair, amber eyes",
                    defaultOutfit = "indigo hanfu cloak",
                    gender = CharacterCardMeta.GENDER_FEMALE
                )
            )
        ),
        storyLooks = mapOf(
            "7" to mapOf(
                "lin_wan" to StoryLookPatch(
                    characterKey = "lin_wan",
                    add = listOf(StoryLookTag(en = "wet cloak", zh = "Wet cloak", kind = StoryLookKind.OUTFIT)),
                    updatedChapter = 12
                )
            )
        ),
        voices = listOf(
            PersonalVoiceEntry(
                voiceId = "female-shaonv",
                displayName = "Soft Heroine",
                tags = "female,gentle",
                gender = "FEMALE",
                providerHint = "MINIMAX",
                extraJson = "{\"group\":\"lead\",\"apiKey\":\"sk-nested-leak\",\"token\":\"tok-leak\"}",
                pinned = true,
                sortOrder = 1
            )
        ),
        ttsPreferences = PersonalTtsPreferences(
            engineMode = "AI",
            aiProvider = "MINIMAX_CN",
            aiModel = "speech-2.8-hd",
            aiSpeed = 1.15f,
            aiVoiceId = "female-shaonv"
        ),
        imagePresets = listOf(
            PersonalImagePresetEntry(
                id = "img-preset-1",
                name = "NovelAI Safe",
                provider = ImageApiProvider.NOVELAI,
                profile = ImageProviderProfile(
                    baseUrl = "https://image.novelai.net",
                    model = "nai-diffusion-4-5-full",
                    size = "832x1216",
                    steps = 23,
                    freeTierOnly = true,
                    workflow = "{\"prompt\":\"ok\",\"authorization\":\"Bearer secret-wf\",\"characterKey\":\"keep-me\"}"
                )
            )
        ),
        activeImagePresetId = "img-preset-1",
        apiSecrets = mapOf(
            "standalone-image-api-novelai" to "pst-super-secret-value",
            "standalone-tts-api-MINIMAX_CN" to "mm-secret-token-value"
        )
    )

    @Test
    fun defaultExportStrictlyStripsAllSecretsAndNestedKeys() {
        val raw = PersonalConfigPackCodec.encode(samplePack())

        assertFalse(raw.contains("apiSecrets"))
        assertFalse(raw.contains("pst-super-secret-value"))
        assertFalse(raw.contains("mm-secret-token-value"))
        assertFalse(raw.contains("sk-nested-leak"))
        assertFalse(raw.contains("tok-leak"))
        assertFalse(raw.contains("secret-wf"))
        assertTrue(raw.contains("keep-me"))
        assertTrue(raw.contains("characterKey"))

        val decoded = PersonalConfigPackCodec.decode(raw)
        assertFalse(decoded.includesSecrets)
        assertNull(decoded.apiSecrets)
        assertEquals(0, PersonalConfigPackCodec.summarize(decoded).secretCount)
        assertEquals("{\"group\":\"lead\"}", decoded.voices.single().extraJson)
        assertEquals("{\"prompt\":\"ok\",\"characterKey\":\"keep-me\"}", decoded.imagePresets.single().profile.workflow)
    }

    @Test
    fun optInIncludeSecretsPreservesKeysAndRoundTripsCleanly() {
        val raw = PersonalConfigPackCodec.encode(samplePack(), includeSecrets = true)

        assertTrue(raw.contains("pst-super-secret-value"))
        assertTrue(raw.contains("mm-secret-token-value"))

        val decoded = PersonalConfigPackCodec.decode(raw)
        val summary = PersonalConfigPackCodec.summarize(decoded)
        assertTrue(decoded.includesSecrets)
        assertTrue(summary.includesSecrets)
        assertEquals(2, summary.secretCount)
        assertEquals("pst-super-secret-value", decoded.apiSecrets?.get("standalone-image-api-novelai"))
        assertEquals(1, summary.styleCount)
        assertEquals(1, summary.tweakTagCount)
        assertEquals(1, summary.characterCardCount)
        assertEquals(1, summary.storyLookCount)
        assertEquals(1, summary.voiceCount)
        assertEquals(1, summary.imagePresetCount)
        assertTrue(summary.hasTtsPrefs)
    }

    @Test
    fun safeMergePreservesExistingFieldsAbsentFromIncomingPack() {
        val existing = samplePack()
        val incoming = PersonalConfigPack(
            exportedAt = existing.exportedAt + 10_000L,
            includesSecrets = false,
            stylePresets = StylePresetPackSection(
                globalStyleId = null,
                presets = listOf(StylePreset(id = "style-cyber", name = "Cyber Neon"))
            ),
            voices = listOf(
                PersonalVoiceEntry(
                    voiceId = "male-narrator",
                    displayName = "Calm Narrator",
                    providerHint = "MINIMAX"
                )
            ),
            ttsPreferences = null,
            apiSecrets = null
        )

        val merged = PersonalConfigPackCodec.merge(existing, incoming)
        assertEquals("style-ink", merged.stylePresets?.globalStyleId)
        assertEquals(2, merged.stylePresets?.presets?.size)
        assertEquals(1, merged.customTweakTags.size)
        assertEquals(1, merged.characterCards["7"]?.size)
        assertEquals(2, merged.voices.size)
        assertEquals("speech-2.8-hd", merged.ttsPreferences?.aiModel)
        assertEquals("img-preset-1", merged.activeImagePresetId)
        assertNotNull(merged.apiSecrets)
        assertEquals("pst-super-secret-value", merged.apiSecrets?.get("standalone-image-api-novelai"))
    }

    @Test
    fun secretKeyDetectorDoesNotFlagBenignKeyWords() {
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("apiKey"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("openai_api_key"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("token"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("access_token"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("clientSecret"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("password"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("Authorization"))
        assertFalse(PersonalConfigPackCodec.isSecretFieldName("characterKey"))
        assertFalse(PersonalConfigPackCodec.isSecretFieldName("sortOrder"))
        assertFalse(PersonalConfigPackCodec.isSecretFieldName("hotkey"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun decodeRejectsForeignFormat() {
        PersonalConfigPackCodec.decode("""{"format":"other-app","schemaVersion":1}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun decodeRejectsNewerUnsupportedSchemaVersion() {
        PersonalConfigPackCodec.decode("""{"format":"moread-personal-config","schemaVersion":99}""")
    }

    @Test
    fun defaultFileNameDistinguishesSafeAndWithKeys() {
        val safe = PersonalConfigPackCodec.defaultFileName(includeSecrets = false, nowMillis = 0L)
        val keys = PersonalConfigPackCodec.defaultFileName(includeSecrets = true, nowMillis = 0L)
        assertTrue(safe.contains("safe") && safe.endsWith(".json"))
        assertTrue(keys.contains("with-keys") && keys.endsWith(".json"))
    }

    @Test
    fun pixivPhpSessIdAliasesAreStrippedEvenWhenIncludeSecretsIsTrue() {
        val pixivProviderAlias = com.mozhi.reader.core.media.ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.PIXIV)
        val pixivPresetAlias = com.mozhi.reader.core.media.ImageApiSettingsStore.presetApiKeyAlias("pixiv-1")
        val pack = samplePack().copy(
            imagePresets = samplePack().imagePresets + PersonalImagePresetEntry(
                id = "pixiv-1",
                name = "Pixiv Companion",
                provider = ImageApiProvider.PIXIV,
                profile = ImageProviderProfile(baseUrl = "", model = "")
            ),
            apiSecrets = samplePack().apiSecrets.orEmpty() + mapOf(
                pixivProviderAlias to "12345678_SensitivePixivCookie",
                pixivPresetAlias to "87654321_SensitivePresetCookie"
            )
        )

        val encoded = PersonalConfigPackCodec.encode(pack, includeSecrets = true)
        assertFalse(encoded.contains("SensitivePixivCookie"))
        assertFalse(encoded.contains("SensitivePresetCookie"))
        assertFalse(encoded.contains(pixivProviderAlias))
        assertFalse(encoded.contains(pixivPresetAlias))
        assertTrue(encoded.contains("pst-super-secret-value"))

        val decoded = PersonalConfigPackCodec.decode(encoded)
        assertEquals(2, decoded.apiSecrets?.size)
        assertNull(decoded.apiSecrets?.get(pixivProviderAlias))
        assertNull(decoded.apiSecrets?.get(pixivPresetAlias))
    }

    @Test
    fun legacyBackupWithoutPixivFieldsStillDecodesCleanly() {
        val legacyJson = """
            {
              "format": "moread-personal-config",
              "schemaVersion": 1,
              "includesSecrets": false,
              "imagePresets": [
                {
                  "id": "legacy-nai",
                  "name": "Legacy NAI",
                  "provider": "NOVELAI",
                  "profile": {
                    "baseUrl": "https://image.novelai.net",
                    "model": "nai-diffusion-4-5-full"
                  }
                }
              ]
            }
        """.trimIndent()
        val decoded = PersonalConfigPackCodec.decode(legacyJson)
        assertEquals(1, decoded.imagePresets.size)
        assertEquals(ImageApiProvider.NOVELAI, decoded.imagePresets.single().provider)
        assertFalse(decoded.includesSecrets)
    }
}
