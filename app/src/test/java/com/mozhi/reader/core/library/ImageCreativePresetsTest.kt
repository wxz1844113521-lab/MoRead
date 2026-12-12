package com.mozhi.reader.core.library

import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.ImageConsistencyDao
import com.mozhi.reader.core.database.entity.BookImageStyleEntity
import com.mozhi.reader.core.database.entity.ImageStyleTemplateEntity
import com.mozhi.reader.core.media.*
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ImageCreativePresetsTest {
    private val dao = mockk<ImageConsistencyDao>(relaxed = true)
    private val settings = mockk<ImageApiSettingsStore>(relaxed = true)
    private val database = mockk<MoReadDatabase> { every { imageConsistencyDao() } returns dao }
    private val templates = mutableMapOf<String, StyleSpec>()
    private var bookDefault: String? = null
    private var globalDefault: String? = null
    private var oldStyle: StyleSpec? = null
    private fun presets(): ImageCreativePresets {
        coEvery { settings.legacyCreativeConfigurations() } returns emptyList()
        coEvery { settings.bookStyleTemplateId(7, any()) } answers { bookDefault }
        coEvery { settings.globalStyleTemplateId(any()) } answers { globalDefault }
        coEvery { dao.style(7) } answers { oldStyle?.let { BookImageStyleEntity(7, encode(it)) } }
        coEvery { dao.template(any()) } answers {
            val id = firstArg<String>()
            templates[id]?.let { ImageStyleTemplateEntity(id, id, encode(it), 0) }
        }
        return ImageCreativePresets(database, settings)
    }
    private fun encode(style: StyleSpec) = ImageRecipe(style = style).encode().let {
        ImageRecipeCodec.json.parseToJsonElement(it).let { element ->
            (element as kotlinx.serialization.json.JsonObject).getValue("style").toString()
        }
    }

    @Test fun explicitBookGlobalLegacyAndBuiltinHaveDefinedPrecedence() = runTest {
        val resolver = presets()
        val explicit = StyleSpec(natural = "explicit")
        templates["book"] = StyleSpec(natural = "book")
        templates["global"] = StyleSpec(natural = "global")
        templates["legacy-original-active"] = StyleSpec(natural = "legacy")
        oldStyle = StyleSpec(natural = "old book")
        bookDefault = "book"; globalDefault = "global"
        assertEquals(explicit, resolver.resolve(7, ImagePurpose.CG, explicit))
        assertEquals("book", resolver.resolve(7, ImagePurpose.CG).natural)
        bookDefault = null
        assertEquals("global", resolver.resolve(7, ImagePurpose.CG).natural)
        globalDefault = null
        assertEquals("old book", resolver.resolve(7, ImagePurpose.CG).natural)
        oldStyle = null
        assertEquals("legacy", resolver.resolve(7, ImagePurpose.CG).natural)
        templates.clear()
        assertEquals("novel-scene", resolver.resolve(7, ImagePurpose.CG).presetId)
    }

    @Test fun explicitEmptyStopsInheritanceWhileMissingReferencesFallBack() = runTest {
        val resolver = presets()
        templates["global"] = StyleSpec(natural = "global")
        globalDefault = "global"; bookDefault = ""
        assertEquals("", resolver.resolve(7, ImagePurpose.BACKGROUND).natural)
        bookDefault = "deleted"
        assertEquals("global", resolver.resolve(7, ImagePurpose.BACKGROUND).natural)
        globalDefault = ""
        assertEquals("", resolver.resolve(7, ImagePurpose.BACKGROUND).natural)
        assertEquals("", resolver.resolve(7, ImagePurpose.BACKGROUND, emptyCreativePreset()).fixedPositive)
    }

    @Test fun savingExistingPresetChangesOnlyRequestedCategoryReference() = runTest {
        val resolver = presets()
        val style = StyleSpec(natural = "ink", schemaVersion = 2, sourceTemplateId = "ink")
        templates["ink"] = style
        resolver.saveDefault(7, ImagePurpose.BACKGROUND, style)
        coVerify(exactly = 1) { settings.setBookStyleTemplateId(7, ImagePurpose.BACKGROUND, "ink") }
        coVerify(exactly = 0) { settings.setGlobalStyleTemplateId(any(), any()) }
        coVerify(exactly = 0) { dao.saveTemplate(any()) }
    }

    @Test fun hiddenBuiltinStaysHiddenAndEditedBuiltinUsesStableOverride() = runTest {
        val resolver = presets()
        oldStyle = StyleSpec(presetId = "watercolor")
        assertEquals("custom", resolver.resolveVisible(7, ImagePurpose.CG, hiddenBuiltinStyleIds = setOf("watercolor")).presetId)
        templates["builtin:watercolor"] = StyleSpec(presetId = "custom", natural = "edited watercolor")
        val edited = resolver.resolveVisible(7, ImagePurpose.CG)
        assertEquals("edited watercolor", edited.natural)
        assertEquals("builtin:watercolor", edited.sourceTemplateId)
        assertEquals("", resolver.resolveVisible(7, ImagePurpose.CG, hiddenBuiltinStyleIds = setOf("watercolor")).natural)
        templates.clear()
        oldStyle = edited
        assertEquals("watercolor", resolver.resolveVisible(7, ImagePurpose.CG).presetId)
    }

    @Test fun migrationRetainsOrderWeightsAndOldRulesWithoutAddingPlanningRules() {
        val old = ImageApiSettings(positivePrompt = "1.2::artist:sample::, realistic, photo (medium)",
            userMessagePrefix = "first", systemPrompt = "faithful source; no style or weights", promptAssistant = "")
        val style = legacyStyle(old, "legacy-original-active")
        assertEquals("first, 1.2::artist:sample::, realistic, photo (medium)", style.fixedPositive)
        assertEquals(old.systemPrompt, style.legacySystemInstruction)
        assertEquals("", style.planningInstruction)
        assertEquals("", style.conversionInstruction)
        assertEquals(2, style.schemaVersion)
        assertFalse(encode(style).contains("apiKey"))
    }
}
