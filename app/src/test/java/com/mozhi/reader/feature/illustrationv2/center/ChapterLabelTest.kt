package com.mozhi.reader.feature.illustrationv2.center

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterLabelTest {
    @Test fun derivesConciseChapterLabelFromOwnTitle() {
        assertEquals("第6章", chapterTitleLabel("第6章 假婴初成，玉凤剑舞（修）"))
        assertEquals("第12章", chapterTitleLabel(" 第 12 章 风起"))
        assertEquals("序章", chapterTitleLabel("序章"))
        assertNull(chapterTitleLabel("  "))
        assertNull(chapterTitleLabel(null))
    }
}