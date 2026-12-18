package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.stpreset.StDirectorInput
import com.mozhi.reader.ai.stpreset.StImageReplyParser
import com.mozhi.reader.ai.stpreset.StPresetDirector
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChapterLedgerStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun storeFile() = File(temporary.root, "nai-vision/chapter-ledger-v1.json")

    @Test fun savesPerChapterAndReturnsPreviousTwoLedgers() {
        val file = storeFile()
        val store = ChapterLedgerStore(file)
        store.save(7L, 0, "chapter-0 ledger")
        store.save(7L, 1, "  chapter-1 ledger  ")
        store.save(7L, 2, "chapter-2 ledger")

        val reopened = ChapterLedgerStore(file)
        assertEquals("chapter-1 ledger", reopened.ledger(7L, 1))
        assertEquals("chapter-1 ledger" to "chapter-0 ledger", reopened.previousLedgers(7L, 2))
        assertEquals("chapter-2 ledger" to "chapter-1 ledger", reopened.previousLedgers(7L, 3))
        assertEquals("chapter-0 ledger" to "", reopened.previousLedgers(7L, 1))
        assertEquals("" to "", reopened.previousLedgers(7L, 0))
        assertEquals("" to "", reopened.previousLedgers(8L, 5))
        assertEquals("", reopened.ledger(7L, -1))
        assertTrue(file.isFile)
        assertEquals("chapter-ledger-v1.json", file.name)
    }

    @Test fun blankSaveClearsStaleLedgerAndClearForBookRemovesAll() {
        val store = ChapterLedgerStore(storeFile())
        store.save(7L, 1, "old")
        store.save(7L, 2, "next")
        store.save(7L, 1, "   ")
        assertEquals("", store.ledger(7L, 1))
        assertEquals("next", store.ledger(7L, 2))

        assertTrue(store.clearForBook(7L))
        assertEquals("", store.ledger(7L, 2))
        assertEquals(false, store.clearForBook(7L))
    }

    @Test fun replyParserExtractsOptionalLedgerWithoutAffectingImages() {
        val reply = """
            <images>
              <image>
                <regex>雨停了</regex>
                <prompts>
                  <scene_composition>rain stops</scene_composition>
                </prompts>
              </image>
            </images>
            <ledger>
              - 林晚：黑色长发，左臂受伤
              - 场景：雨夜街道
            </ledger>
        """.trimIndent()
        val parsed = StImageReplyParser.parse(reply)
        assertEquals(1, parsed.images.size)
        assertEquals("- 林晚：黑色长发，左臂受伤\n  - 场景：雨夜街道", parsed.ledger)

        val imageOnly = "<images><image><regex>雨停了</regex><prompts>" +
            "<scene_composition>rain stops</scene_composition></prompts></image></images>"
        val withoutLedger = StImageReplyParser.parse(imageOnly)
        assertEquals("", withoutLedger.ledger)

        val unclosed = StImageReplyParser.parse(imageOnly + "<ledger>未闭合")
        assertEquals("", unclosed.ledger)
    }

    @Test fun directorVariablesMapLedgersAndTemplateEngineExpandsThem() {
        val input = StDirectorInput(
            body = "雨停了。".repeat(10),
            readableEnd = 3,
            prevLedger = "上一章账本",
            prevPrevLedger = "上两章账本"
        )
        val variables = StPresetDirector.buildVariables(input)
        assertEquals("上一章账本", variables.prevLedger)
        assertEquals("上两章账本", variables.prevPrevLedger)

        val document = StPresetDocument(
            id = "doc",
            name = "doc",
            entries = listOf(
                StPresetEntry(
                    identifier = "main",
                    content = "当前：{{分镜账本}}；更早：{{分镜账本_上一份}}"
                )
            )
        )
        val rendered = StPresetDirector.buildMessages(document, input)
        assertTrue(rendered.messages.any { it.content.contains("当前：上一章账本；更早：上两章账本") })
    }
}