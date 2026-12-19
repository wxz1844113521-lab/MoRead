package com.mozhi.reader.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookMetadataCleanerTest {
    @Test
    fun coverTitleDropsFilenameMetadataAndKeepsMainTitle() {
        assertEquals("疯狂水世界", coverDisplayTitle("疯狂水世界：别人打捞海水过滤器，我只要美女"))
        assertEquals("斗破苍穹", coverDisplayTitle("01_58排版_连载_斗破苍穹（完结）"))
        assertEquals("三体", coverDisplayTitle("【精校】三体_1.txt"))
        assertEquals("Re:Zero", coverDisplayTitle("Re:Zero"))
        assertEquals("夜的命名术", coverDisplayTitle("夜的命名术（全本）"))
        assertEquals("", coverDisplayTitle("   "))
    }

    @Test
    fun authorNameExtractsRealAuthorFromMetadataNoise() {
        assertEquals("六位帝皇玩", cleanedAuthorName("01_58排版_连载_作品作者：六位帝皇玩_1"))
        assertEquals("君が来た", cleanedAuthorName("排版01_44连载_作品作者：君が来た"))
        assertEquals("六位帝皇玩", cleanedAuthorName("01_58排版_连载_六位帝皇玩_1"))
        assertEquals("猫腻", cleanedAuthorName("【精校】猫腻（完结）"))
        assertEquals("fark2026", cleanedAuthorName("fark2026"))
        assertEquals("연승용더미", cleanedAuthorName("연승용더미"))
        assertNull(cleanedAuthorName("某个超长文件名式作者名字超过二十四个字符限制的情况说明_123.txt"))
        assertNull(cleanedAuthorName("   "))
    }

    @Test
    fun recentChapterLineDoesNotRepeatChapterNumber() {
        assertEquals("漆黑烈焰使 · 第46章 剑光破妄", recentChapterLine("漆黑烈焰使", 50, "第46章 剑光破妄"))
        assertEquals("作者 · 第12回 初见", recentChapterLine("作者", 50, "第12回 初见"))
        assertEquals("作者 · 第三节 雨夜", recentChapterLine("作者", 50, "第三节 雨夜"))
        assertEquals("作者 · 第十二章 归来", recentChapterLine("作者", 3, "第十二章 归来"))
        assertEquals("作者 · 第 51 章 剑光破妄", recentChapterLine("作者", 50, "剑光破妄"))
        assertEquals("未知作者 · 第 7 章", recentChapterLine("  ", 6, "  "))
    }
}
