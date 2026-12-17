package com.mozhi.reader.ai.imports

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mozhi.reader.ai.lorebook.LoreScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StImportAndroidRuntimeTest {
    @Test
    fun worldbookAndPresetMacrosParseOnAndroidRuntime() {
        val worldbookSource = """{"entries":[{"content":"Visible {{char}} {@getvar::name@}"}]}"""
        val worldbook = StWorldbookImporter.parse(worldbookSource, scope = LoreScope.GLOBAL)
        val worldbookWithoutMacros = StWorldbookImporter.parse(
            worldbookSource,
            scope = LoreScope.GLOBAL,
            macroHandling = StMacroHandling.REMOVE
        )
        val preset = StPresetImporter.parse(
            """{"entries":[{"role":"system","content":"Use {{char}} and {@getvar::name@}"}]}"""
        )

        assertEquals("Visible {{char}} {@getvar::name@}", worldbook.entries.single().content)
        assertEquals("Visible", worldbookWithoutMacros.entries.single().content)
        assertTrue(preset.preset.systemPrompt.contains("[不支持的 SillyTavern 宏]"))
    }
}
