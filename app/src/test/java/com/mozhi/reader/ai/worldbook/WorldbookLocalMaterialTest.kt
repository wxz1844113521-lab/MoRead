package com.mozhi.reader.ai.worldbook

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class WorldbookLocalMaterialTest {
    @Test fun optionalLocalMaterialsMatchFrozenStructureWithoutLoggingTheirContents() {
        val directory = System.getenv("MOREAD_WORLDBOOK_FIXTURE_DIR")
        assumeTrue(directory != null)
        val specifications = listOf(
            Triple("--油猴世界书nai4改(4) (1).json", 6, setOf("0", "1", "2")),
            Triple("nai4 变量分角色.json", 8, setOf("0", "1", "2", "5"))
        )
        specifications.forEach { (filename, count, disabled) ->
            val original = File(directory!!, filename).readText(Charsets.UTF_8)
            val parsed = WorldbookParser.parse(original, "local-material.json").document
            assertEquals(count, parsed.entries.size)
            assertTrue(parsed.entries.filterNot { it.sourceEnabled }.map { it.id }.toSet() == disabled)
            assertTrue(Json.parseToJsonElement(original) == Json.parseToJsonElement(WorldbookParser.encode(parsed)))
            val preview = WorldbookEffectiveEngine.preview(parsed, 1, true)
            assertTrue(preview.rules.map { it.id } == parsed.entries.filter { it.sourceEnabled }.map { it.id })
            if (count == 8) {
                assertTrue(WorldbookEffectiveEngine.variables(parsed.entries.single { it.id == "7" }.content)
                    .containsAll(setOf("角色启用列表", "通用角色启用列表", "通用服装启用列表")))
            }
        }
    }
}
