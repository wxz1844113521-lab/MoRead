package com.mozhi.reader.core.media

import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialArchiveExtractorTest {
    @Test
    fun extractsCharacterAndOutfitArchivesInOrder() {
        val text = """
            开场白。
            <character>
            NAME: 沈清弦
            ALIASES: 大师姐, 清弦
            TRIGGER: shen_qingxian
            DESCRIPTION: 冷峻的女修
            OUTFITS: 月白道袍, 玄色劲装
            hair: long_hair, black_hair
            face: blue_eyes
            </character>
            中间段落。
            <outfit>
            名称: 月白道袍
            upper: hanfu, wide_sleeves
            lower: long_skirt
            </outfit>
        """.trimIndent()

        val archives = MaterialArchiveExtractor.extract(text)

        assertEquals(2, archives.size)
        val character = archives[0]
        assertEquals(MaterialParts.KIND_CHARACTER, character.kind)
        assertEquals("沈清弦", character.name)
        assertEquals(listOf("大师姐", "清弦"), character.aliases)
        assertEquals("shen_qingxian", character.trigger)
        assertEquals("冷峻的女修", character.description)
        assertEquals(listOf("月白道袍", "玄色劲装"), character.boundOutfits)
        assertEquals("long_hair, black_hair", character.parts["hair"])
        assertEquals("blue_eyes", character.parts["face"])

        val outfit = archives[1]
        assertEquals(MaterialParts.KIND_OUTFIT, outfit.kind)
        assertEquals("月白道袍", outfit.name)
        assertEquals("hanfu, wide_sleeves", outfit.parts["top"])
        assertEquals("long_skirt", outfit.parts["bottom"])
    }

    @Test
    fun markdownListsAndBoldKeysAreAccepted() {
        val text = """
            <character>
            - **名称**：白露
            - 别名：小露、露露
            1. **发型**：silver_hair, twin_tails
            - `眼睛`：red_eyes
            </character>
        """.trimIndent()

        val archive = MaterialArchiveExtractor.extract(text).single()

        assertEquals("白露", archive.name)
        assertEquals(listOf("小露", "露露"), archive.aliases)
        assertEquals("silver_hair, twin_tails", archive.parts["hair"])
        assertEquals("red_eyes", archive.parts["face"])
    }

    @Test
    fun layeredPartSyntaxIsPreservedAndChineseKeysNormalized() {
        val text = """
            <character>
            name: 林晚
            胸部: medium_breasts|[exposed]cleavage|[nude]nipples
            腰腹: |[exposed]midriff
            </character>
        """.trimIndent()

        val archive = MaterialArchiveExtractor.extract(text).single()

        assertEquals("medium_breasts|[exposed]cleavage|[nude]nipples", archive.parts["breasts"])
        assertEquals("|[exposed]midriff", archive.parts["abdomen"])
    }

    @Test
    fun placeholderValuesAreIgnored() {
        val text = """
            <character>
            name: 顾行舟
            aliases: 无
            trigger: -
            description: 暂无
            outfits: 无绑定
            hair: none
            face: n/a
            </character>
        """.trimIndent()

        val archive = MaterialArchiveExtractor.extract(text).single()

        assertTrue(archive.aliases.isEmpty())
        assertEquals("", archive.trigger)
        assertEquals("", archive.description)
        assertTrue(archive.boundOutfits.isEmpty())
        assertTrue(archive.parts.isEmpty())
    }

    @Test
    fun nameWithoutColonIsRejected() {
        assertNull(MaterialArchiveExtractor.parseBlock(MaterialParts.KIND_CHARACTER, "这只是一段说明\n没有键值"))
        assertEquals(emptyList<MaterialArchiveExtractor.Archive>(),
            MaterialArchiveExtractor.extract("<character>\n没有键值\n</character>"))
    }

    @Test
    fun unclosedBlockDoesNotConsumeFollowingArchive() {
        val text = """
            <character>
            name: 残缺
            <outfit>
            名称: 完整长裙
            upper: dress
            </outfit>
        """.trimIndent()

        val archives = MaterialArchiveExtractor.extract(text)

        assertEquals(1, archives.size)
        assertEquals(MaterialParts.KIND_OUTFIT, archives.single().kind)
        assertEquals("完整长裙", archives.single().name)
    }

    @Test
    fun nameLineAliasesAreSplitAndDeduplicated() {
        val text = """
            <character>
            name: 苏晚 | 晚晚 | 苏苏
            aliases: 晚晚, 阿晚
            </character>
        """.trimIndent()

        val archive = MaterialArchiveExtractor.extract(text).single()

        assertEquals("苏晚", archive.name)
        assertEquals(listOf("晚晚", "苏苏", "阿晚"), archive.aliases)
    }

    @Test
    fun duplicatePartKeysMergeLayeredTags() {
        val text = """
            <character>
            name: 叶知秋
            hair: long_hair
            hair: black_hair|[covered]hair_ornament
            </character>
        """.trimIndent()

        val archive = MaterialArchiveExtractor.extract(text).single()

        assertEquals("long_hair, black_hair|[covered]hair_ornament", archive.parts["hair"])
    }

    private fun existing(): StudioMaterialEntity = StudioMaterialEntity(
        id = "m1",
        bookId = 7,
        name = "沈清弦",
        category = "CHARACTER",
        kind = MaterialParts.KIND_CHARACTER,
        partsJson = MaterialParts.encodeParts(mapOf("hair" to "long_hair")),
        trigger = "",
        aliases = "清弦",
        description = "",
        createdAt = 1,
        updatedAt = 1
    )

    private fun archive(): MaterialArchiveExtractor.Archive =
        MaterialArchiveExtractor.parseBlock(
            MaterialParts.KIND_CHARACTER,
            """
            name: 沈清弦
            aliases: 大师姐
            trigger: shen_qingxian
            description: 冷峻的女修
            hair: black_hair
            face: blue_eyes
            """.trimIndent()
        )!!

    @Test
    fun overwriteReplacesNonEmptyFieldsAndKeepsEmptyOnes() {
        val merged = MaterialArchiveMerge.merge(existing(), archive(), ArchiveMergeStrategy.OVERWRITE, now = 9)

        assertEquals("m1", merged.id)
        assertEquals("shen_qingxian", merged.trigger)
        assertEquals("冷峻的女修", merged.description)
        assertEquals("清弦,大师姐", merged.aliases)
        assertEquals(mapOf("hair" to "black_hair", "face" to "blue_eyes"),
            MaterialParts.decodeParts(merged.partsJson))
        assertEquals(9, merged.updatedAt)
    }

    @Test
    fun fillEmptyKeepsExistingValues() {
        val merged = MaterialArchiveMerge.merge(existing(), archive(), ArchiveMergeStrategy.FILL_EMPTY, now = 9)

        assertEquals("long_hair", MaterialParts.decodeParts(merged.partsJson)["hair"])
        assertEquals("blue_eyes", MaterialParts.decodeParts(merged.partsJson)["face"])
        assertEquals("shen_qingxian", merged.trigger)
        assertEquals("冷峻的女修", merged.description)
    }

    @Test
    fun importNewAlwaysCreatesAnotherRow() {
        val merged = MaterialArchiveMerge.merge(existing(), archive(), ArchiveMergeStrategy.IMPORT_NEW, now = 9)

        assertTrue(merged.id != "m1")
        assertEquals(7L, merged.bookId)
        assertEquals("沈清弦", merged.name)
        assertEquals(1L, merged.createdAt)
    }

    @Test
    fun aliasesUnionUnderEveryStrategy() {
        val incoming = archive()
        listOf(ArchiveMergeStrategy.OVERWRITE, ArchiveMergeStrategy.FILL_EMPTY).forEach { strategy ->
            val merged = MaterialArchiveMerge.merge(existing(), incoming, strategy, now = 9)
            assertEquals(listOf("清弦", "大师姐"), merged.aliases.split(","))
        }
    }
}
