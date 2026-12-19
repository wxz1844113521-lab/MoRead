package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterSuggestionPresentationTest {
    private fun suggestion(
        id: String,
        characterKey: String? = null,
        name: String = "慕雪仪",
        field: String = SuggestionFields.APPEARANCE,
        start: Int = 3,
        end: Int = 3,
        value: String = "白衣胜雪，眉目清冷"
    ) = CharacterSuggestion(
        id = id,
        bookId = 7L,
        characterKey = characterKey,
        name = name,
        field = field,
        oldValue = "",
        newValue = value,
        sourceChapterStart = start,
        sourceChapterEnd = end
    )

    private fun character(
        key: String,
        name: String,
        appearance: String = "",
        locked: Boolean = false,
        confirmed: Boolean = false
    ) = NovelWorkbenchCharacterEntity(
        bookId = 7L,
        characterKey = key,
        name = name,
        appearance = appearance,
        appearanceLocked = locked,
        confirmed = confirmed,
        updatedAt = 0L
    )

    @Test fun foldsSameCharacterChapterAndFieldIntoOneGroup() {
        val groups = groupCharacterSuggestions(
            listOf(
                suggestion("a", name = "慕雪仪"),
                suggestion("b", name = "慕雪仪"),
                suggestion("c", name = "慕雪仪", field = SuggestionFields.DESCRIPTION),
                suggestion("d", name = "慕雪仪", start = 4, end = 4),
                suggestion("e", name = "沈砚", start = 3, end = 3)
            )
        )
        assertEquals(4, groups.size)
        assertEquals(listOf("a", "b"), groups.first().ids)
        assertEquals(2, groups.first().duplicateCount)
        assertEquals("a", groups.first().primary.id)
    }

    @Test fun foldsSameCharacterKeyEvenWhenNamesDiffer() {
        val groups = groupCharacterSuggestions(
            listOf(
                suggestion("a", characterKey = "k1", name = "慕雪仪"),
                suggestion("b", characterKey = "k1", name = "慕雪怡")
            )
        )
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].duplicateCount)
    }

    @Test fun singleChapterSpanCollapsesToPlainChapterNumber() {
        val single = suggestionChapterSpan(3, 3)
        assertEquals(4, single.startChapter)
        assertEquals(4, single.endChapter)
        assertTrue(single.isSingle)
        val range = suggestionChapterSpan(3, 5)
        assertEquals(4, range.startChapter)
        assertEquals(6, range.endChapter)
        assertFalse(range.isSingle)
    }

    @Test fun countsDistinctExistingCharactersWithFixedAppearance() {
        val characters = listOf(
            character("k1", "慕雪仪", appearance = "白衣胜雪", locked = true, confirmed = true),
            character("k2", "沈砚", appearance = ""),
            character("k3", "林晚", appearance = "墨发雪肤")
        )
        val suggestions = listOf(
            suggestion("a", characterKey = "k1", name = "慕雪仪"),
            suggestion("b", characterKey = "k1", name = "慕雪仪", start = 5, end = 5),
            suggestion("c", characterKey = "k2", name = "沈砚"),
            suggestion("d", characterKey = null, name = "林晚"),
            suggestion("e", characterKey = null, name = "新路人", field = SuggestionFields.DESCRIPTION)
        )
        assertEquals(2, countExistingFixedAppearanceCharacters(suggestions, characters))
        assertEquals(0, countExistingFixedAppearanceCharacters(emptyList(), characters))
    }

    @Test fun appearancePresentationSplitsChineseSentenceAndEnglishTags() {
        val split = appearancePresentation("墨发雪肤，左眼下有泪痣。silver hair, red eyes\nwhite robe")
        assertEquals("墨发雪肤，左眼下有泪痣。", split.main)
        assertEquals("silver hair, red eyes, white robe", split.promptTags)

        val multiline = appearancePresentation("黑衣少年。\nblack hair, dark coat")
        assertEquals("黑衣少年。", multiline.main)
        assertEquals("black hair, dark coat", multiline.promptTags)

        val chineseOnly = appearancePresentation(" 青衫书生，眉目温和 ")
        assertEquals("青衫书生，眉目温和", chineseOnly.main)
        assertEquals("", chineseOnly.promptTags)

        val englishOnly = appearancePresentation("silver hair, red eyes")
        assertEquals("silver hair, red eyes", englishOnly.main)
        assertEquals("", englishOnly.promptTags)

        val blank = appearancePresentation("   ")
        assertEquals("", blank.main)
        assertEquals("", blank.promptTags)
    }
}