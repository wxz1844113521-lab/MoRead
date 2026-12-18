package com.mozhi.reader.core.illustration.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterAliasFilterTest {
    @Test fun filtersBuiltInGenericAliasesAndKeepsOrderWithoutDuplicates() {
        val result = filterSafeAliases(
            listOf(" 林晚 ", "少女", "老板", "爸爸", "晚晚", "少女", "", "林晚", "医生", "路人")
        )
        assertEquals(listOf("林晚", "晚晚"), result)
    }

    @Test fun supportsPerBookCustomBanWordsCaseInsensitively() {
        val result = CharacterAliasFilter.filterSafeAliases(
            listOf("林晚", "顾总", "阿晚", "顾总"),
            extraBan = setOf(" 顾总 ")
        )
        assertEquals(listOf("林晚", "阿晚"), result)
        assertTrue(CharacterAliasFilter.isGenericAlias("顾总", setOf("顾总")))
        assertFalse(CharacterAliasFilter.isGenericAlias("顾总"))
    }

    @Test fun isGenericAliasMatchesTrimmedTokens() {
        assertTrue(isGenericAlias(" 少年 "))
        assertTrue(isGenericAlias("服务员"))
        assertTrue(isGenericAlias("陌生人"))
        assertFalse(isGenericAlias("林晚"))
        assertFalse(isGenericAlias(""))
    }

    @Test fun characterDnaConflictsIgnoreGenericAliasesAndNames() {
        val characters = listOf(
            DnaCharacter(key = "a", name = "林晚", aliases = listOf("少女")),
            DnaCharacter(key = "b", name = "苏晴", aliases = listOf("少女", "阿晴"))
        )
        val issues = detectCharacterDnaConflicts(characters)
        assertFalse(issues.any { it.contains("少女") })

        val duplicateGeneric = listOf(
            DnaCharacter(key = "a", name = "少女", aliases = emptyList()),
            DnaCharacter(key = "b", name = "少女", aliases = emptyList())
        )
        assertTrue(detectCharacterDnaConflicts(duplicateGeneric).isEmpty())
    }

    @Test fun suggestAliasMergesSkipsGenericAliases() {
        val candidates = suggestAliasMerges(
            listOf(
                DnaCharacter(key = "a", name = "少女", aliases = emptyList()),
                DnaCharacter(key = "b", name = "少女时代", aliases = emptyList())
            )
        )
        assertTrue(candidates.isEmpty())

        val real = suggestAliasMerges(
            listOf(
                DnaCharacter(key = "a", name = "林晚", aliases = emptyList()),
                DnaCharacter(key = "b", name = "林晚晚", aliases = emptyList())
            )
        )
        assertEquals(1, real.size)
    }

    @Test fun sanitizeAliasFieldSplitsAndFilters() {
        assertEquals(
            listOf("阿晚"),
            CharacterAliasFilter.sanitizeAliasField("阿晚, 少女、Wan ，路人", setOf("Wan"))
        )
        assertEquals(
            listOf("阿晚", "Wan"),
            CharacterAliasFilter.sanitizeAliasField("阿晚, 少女、Wan ，路人")
        )
        assertEquals(listOf("阿晚"), CharacterAliasFilter.sanitizeAliasField("阿晚, 少女"))
    }
}