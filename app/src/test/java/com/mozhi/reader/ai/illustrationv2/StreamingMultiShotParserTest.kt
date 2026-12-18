package com.mozhi.reader.ai.illustrationv2

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingMultiShotParserTest {
    @Test
    fun jsonShotsEmitAsSoonAsEachObjectClosesAndSkipThinkBlocks() {
        val blocks = mutableListOf<String>()
        val parser = StreamingMultiShotParser { blocks += it }

        parser.feed("<thi")
        parser.feed("nk>内部思考 {\"images\":[{\"scene\":\"bad\"}]}</thi")
        parser.feed("nk>\n```json\n{\"images\":[\n")
        parser.feed("{\"source\":\"第一镜\",\"title\":\"一\",")
        assertEquals(0, blocks.size)
        parser.feed("\"scene\":\"rain\"},{\"source\":\"第二镜\",\"title\":\"二\"")
        assertEquals(1, blocks.size)
        assertEquals("""{"source":"第一镜","title":"一","scene":"rain"}""", blocks[0])
        parser.feed("},{\"title\":\"第三镜\"}]}")
        parser.finish()

        assertEquals(3, blocks.size)
        assertEquals(3, parser.shotCount)
        assertEquals("第二镜", BuiltinMultiShotPlanner.parseShot(blocks[1])?.source)
        assertEquals("第三镜", BuiltinMultiShotPlanner.parseShot(blocks[2])?.title)
        assertTrue(blocks.none { it.contains("bad") })
    }

    @Test
    fun jsonStreamSurvivesSingleCharacterDeltasAndEscapedBraces() {
        val raw = """
            <reasoning>skip me { }</reasoning>
            {"images":[{"source":"一","scene":"street, \"quoted\" text"},
            {"source":"二","scene":"room between {braces}"}]}
        """.trimIndent()
        val blocks = mutableListOf<String>()
        val parser = StreamingMultiShotParser { blocks += it }
        raw.forEach { char -> parser.feed(char.toString()) }
        parser.finish()

        assertEquals(2, blocks.size)
        val first = BuiltinMultiShotPlanner.parseShot(blocks[0])
        val second = BuiltinMultiShotPlanner.parseShot(blocks[1])
        assertNotNull(first)
        assertNotNull(second)
        assertEquals("street, \"quoted\" text", first!!.scene)
        assertEquals("room between {braces}", second!!.scene)
    }

    @Test
    fun xmlImageBlocksEmitClosedBlocksWithoutTreatingImagesWrapperAsShot() {
        val raw = """<think>skip</think><images>
            <image>first prompt<size>832x1216</size></image>
            <image v2>second prompt</image>
        </images>"""
        val blocks = mutableListOf<String>()
        val parser = StreamingMultiShotParser { blocks += it }
        raw.chunked(5).forEach { chunk -> parser.feed(chunk) }
        parser.finish()

        assertEquals(2, blocks.size)
        assertTrue(blocks[0].startsWith("<image>"))
        assertTrue(blocks[0].endsWith("</image>"))
        assertTrue(blocks[0].contains("first prompt"))
        assertTrue(blocks[1].startsWith("<image v2>"))
        assertTrue(blocks[1].contains("second prompt"))
        assertTrue(blocks.none { it.contains("<images>") })
    }

    @Test
    fun incompleteShotsAndUnclosedThinkAreNotEmitted() {
        val blocks = mutableListOf<String>()
        val parser = StreamingMultiShotParser { blocks += it }
        parser.feed("<think>永远不结束的思考")
        parser.finish()
        assertTrue(blocks.isEmpty())

        val secondBlocks = mutableListOf<String>()
        val second = StreamingMultiShotParser { secondBlocks += it }
        second.feed("{\"images\":[{\"source\":\"未闭合镜头\"")
        second.finish()
        assertTrue(secondBlocks.isEmpty())

        val thirdBlocks = mutableListOf<String>()
        val third = StreamingMultiShotParser { thirdBlocks += it }
        third.feed("<images><image>未闭合</images>")
        third.finish()
        assertTrue(thirdBlocks.isEmpty())
    }

    @Test
    fun collectStreamWithIdleTimeoutCollectsAllDeltas() = runBlocking {
        val collected = mutableListOf<Int>()
        collectStreamWithIdleTimeout(flowOf(1, 2, 3), idleTimeoutMs = 1_000L) { collected += it }
        assertEquals(listOf(1, 2, 3), collected)
    }

    @Test
    fun collectStreamWithIdleTimeoutThrowsAfterIdleWindow() = runBlocking {
        val error = runCatching {
            collectStreamWithIdleTimeout(
                flow {
                    emit(1)
                    delay(400)
                    emit(2)
                },
                idleTimeoutMs = 60L
            ) {}
        }.exceptionOrNull()

        assertTrue(error is StreamIdleTimeoutException)
        assertEquals(60L, (error as StreamIdleTimeoutException).idleTimeoutMs)
    }

    @Test
    fun collectStreamWithIdleTimeoutPropagatesUpstreamFailure() = runBlocking {
        val error = runCatching {
            collectStreamWithIdleTimeout(
                flow<Int> {
                    emit(1)
                    error("upstream boom")
                },
                idleTimeoutMs = 1_000L
            ) {}
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("boom"))
    }
}