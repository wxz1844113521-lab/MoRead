package com.mozhi.reader.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioPresetCodecTest {

    @Test
    fun `bundle round trips through json`() {
        val bundle = StudioPresetBundle(
            exportedAt = 1_700_000_000_000,
            materials = listOf(
                PresetMaterial(
                    name = "白衬衫", category = "CLOTHES", kind = "OUTFIT",
                    boundOutfitNames = listOf("外套"), trigger = "白衬衫",
                    referenceIds = listOf("img-1"), favorite = true
                )
            ),
            macroRules = listOf(PresetMacroRule("POSITIVE", "镜头", "近景")),
            promptChannels = listOf(PresetPromptChannel("世界观", keywords = "宗门,灵气")),
            lexiconPacks = listOf(
                PresetLexiconPack(
                    name = "国风词库", sourceName = "国风.txt",
                    entries = listOf(PresetLexiconEntry("hanfu", "汉服", category = "CLOTHES", weight = 3))
                )
            ),
            styleTemplates = listOf(PresetStyleTemplate("水墨", """{"media":"ink"}""")),
            prompts = listOf(
                PresetPrompt(
                    title = "雨夜", positive = "rain, night", negative = "blurry",
                    styleTemplateName = "水墨", useCount = 2
                )
            )
        )

        val decoded = StudioPresetCodec.decode(StudioPresetCodec.encode(bundle))

        assertEquals(bundle, decoded)
        assertEquals(StudioPresetCodec.FORMAT, decoded.format)
        assertEquals(StudioPresetCodec.VERSION, decoded.version)
    }

    @Test
    fun `empty text is rejected`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            StudioPresetCodec.decode("   ")
        }
        assertTrue(error.message.orEmpty().isNotBlank())
    }

    @Test
    fun `foreign json is rejected by format check`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            StudioPresetCodec.decode("""{"format":"other-app","version":1}""")
        }
        assertTrue(error.message.orEmpty().contains("MoRead"))
    }

    @Test
    fun `newer bundle version is rejected`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            StudioPresetCodec.decode("""{"format":"moread-presets","version":99}""")
        }
        assertTrue(error.message.orEmpty().isNotBlank())
    }

    @Test
    fun `broken json is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            StudioPresetCodec.decode("""{"format":""")
        }
    }

    @Test
    fun `duplicate names gain a numeric suffix`() {
        assertEquals("人物", uniquePresetName("人物", emptySet()))
        assertEquals("人物 (2)", uniquePresetName("人物", setOf("人物")))
        assertEquals("人物 (3)", uniquePresetName("人物", setOf("人物", "人物 (2)")))
        assertEquals("人物 (2)", uniquePresetName("人物", setOf("人物".uppercase())))
    }

    @Test
    fun `blank bundle is reported as empty`() {
        assertTrue(StudioPresetBundle().isEmpty)
    }
}
