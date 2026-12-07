package com.mozhi.reader.core.library

import com.mozhi.reader.core.database.entity.IllustrationEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IllustrationEmbeddingPolicyTest {
    @Test
    fun `chapter illustration with text anchor is embedded automatically`() {
        assertTrue(image(chapter = 3, anchor = """{"quote":"雨停以后"}""").shouldEmbedInReader())
        assertTrue(image(chapter = 0, source = "雨停以后").shouldEmbedInReader())
    }

    @Test
    fun `book level image or default zero offset alone is not embedded`() {
        assertFalse(image(chapter = null, source = "封面").shouldEmbedInReader())
        assertFalse(image(chapter = 0, source = "").shouldEmbedInReader())
    }

    private fun image(
        chapter: Int?,
        source: String = "",
        anchor: String = ""
    ) = IllustrationEntity(
        bookId = 7,
        chapterIndex = chapter,
        charOffset = 0,
        sourceText = source,
        prompt = "prompt",
        imagePath = "/tmp/image.png",
        textAnchorJson = anchor,
        createdAt = 1
    )
}
