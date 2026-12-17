package com.mozhi.reader.feature.illustrationexport

import com.mozhi.reader.ai.media.LookAttribute
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.boolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableBookConfigurationMapperTest {
    @Test
    fun `encodes creative configuration without private fields or credentials`() {
        val encoded = PortableBookConfigurationMapper.encode(
            title = "Novel",
            style = StyleSpec(
                tags = "watercolor, api_key=STYLE-SECRET",
                negative = "text, watermark",
                size = "832x1216",
                generation = RecipeGenerationParameters(steps = 28, sampler = "k_euler", scale = 5f)
            ),
            looks = listOf(
                LookSpec(
                    id = "private-look-id",
                    characterKey = "Lin Wan",
                    name = "Winter coat",
                    sinceChapter = 12,
                    natural = "black hair, token=LOOK-SECRET",
                    tags = "winter coat",
                    attributes = listOf(LookAttribute("coat", "blue")),
                    referenceIds = listOf("private-reference-id")
                )
            ),
            policy = IllustrationAutomationPolicy(
                mode = IllustrationAutomationMode.IMMERSIVE,
                immersiveAuthorized = true
            )
        )
        val root = Json.parseToJsonElement(encoded).jsonObject
        val book = root.getValue("book").jsonObject
        val character = root.getValue("characters").jsonArray.single().jsonObject
        val look = character.getValue("looks").jsonArray.single().jsonObject
        val automation = root.getValue("automation").jsonObject

        assertEquals(3, root.getValue("schemaVersion").jsonPrimitive.int)
        assertFalse(root.containsKey("worldbooks"))
        val visualStyleTags = book.getValue("visualStyleTags").jsonArray.map { it.jsonPrimitive.content }
        assertTrue(visualStyleTags.contains("watercolor"))
        assertTrue(visualStyleTags.contains("api_key=[REDACTED]"))
        assertEquals("character-1-look-1", look.getValue("portableId").jsonPrimitive.content)
        assertEquals("IMMERSIVE", automation.getValue("mode").jsonPrimitive.content)
        assertFalse(automation.containsKey("immersiveAuthorized"))
        assertFalse(root.toString().contains("SECRET"))
        assertFalse(listOf("private-look-id", "private-reference-id").any(root.toString()::contains))
        assertTrue(book.getValue("generationPreset").jsonObject.getValue("modelFamily").jsonPrimitive.content == "novelai")
        assertEquals(832, book.getValue("generationPreset").jsonObject.getValue("width").jsonPrimitive.int)
    }

    @Test
    fun `omits incomplete generation parameters without worldbook fields`() {
        val root = Json.parseToJsonElement(PortableBookConfigurationMapper.encode(
            title = "Novel",
            style = StyleSpec(generation = RecipeGenerationParameters(steps = 20)),
            looks = emptyList(),
            policy = IllustrationAutomationPolicy()
        )).jsonObject

        assertFalse(root.containsKey("worldbooks"))
        assertTrue(root.getValue("characters").jsonArray.isEmpty())
        assertFalse(root.getValue("book").jsonObject.containsKey("generationPreset"))
    }
}
