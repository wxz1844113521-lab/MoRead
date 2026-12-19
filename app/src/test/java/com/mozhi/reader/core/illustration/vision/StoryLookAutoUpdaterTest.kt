package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.client.BackgroundLlmGate
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoryLookAutoUpdaterTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun storeFile() = File(temporary.root, "nai-vision/story-look-v1.json")
    private fun cursorFile() = File(temporary.root, "nai-vision/story-look-cursor-v1.json")
    private fun noWaitGate() = BackgroundLlmGate.forTest(nowMillis = { 0L }, sleeper = { })

    private fun characters(vararg names: Pair<String, String>) = names.map { (key, name) ->
        StoryLookCharacterInput(characterKey = key, name = name, baseAppearance = "black_hair, ribbon, smile")
    }

    private fun chapters(count: Int) = (0 until count).map {
        StoryLookChapterText(index = it, title = "Chapter $it", text = "Chapter $it text with rain.")
    }

    @Test fun autoTrackingIsOffUntilTheUserTurnsItOn() = runBlocking {
        val store = StoryLookStore(storeFile())
        val cursor = StoryLookCursorStore(cursorFile())
        var calls = 0
        val updater = StoryLookAutoUpdater(store, cursor, noWaitGate()) { _, _ ->
            calls++
            """{"characters":[]}"""
        }
        val people = characters("lin" to "林")
        // 新书默认关闭：打开「角色」页不会悄悄消耗文本模型请求。
        assertFalse(updater.isAutoEnabled(7L))
        val skipped = updater.updateIfDue(7L, 4, chapters(6), people)
        assertEquals(StoryLookAutoUpdater.REASON_DISABLED, skipped.skippedReason)
        assertFalse(updater.isAutoUpdateDue(7L, 4))
        assertEquals(0, calls)

        updater.setAutoEnabled(7L, true)
        assertTrue(updater.isAutoEnabled(7L))
        assertTrue(updater.isAutoUpdateDue(7L, 4))
        assertTrue(updater.updateIfDue(7L, 4, chapters(6), people).ran)
        assertEquals(1, calls)
    }

    @Test fun autoUpdateRunsEveryFourChaptersAndPersistsCursorSidecar() = runBlocking {
        val store = StoryLookStore(storeFile())
        val cursor = StoryLookCursorStore(cursorFile())
        var calls = 0
        val updater = StoryLookAutoUpdater(store, cursor, noWaitGate()) { _, _ ->
            calls++
            """{"characters":[{"name":"林","add":[{"en":"wet hair","zh":"湿发","k":"look"}],"drop":["Ribbon"],"note":"淋雨后披散着湿发"}]}"""
        }
        val people = characters("lin" to "林")
        updater.setAutoEnabled(7L, true)
        val first = updater.updateIfDue(7L, 0, chapters(4), people)
        assertTrue(first.ran)
        assertEquals(listOf("lin"), first.updatedCharacters)
        assertEquals(1, calls)
        val patch = store.patch(7L, "lin")
        assertNotNull(patch)
        assertEquals(listOf("wet hair"), patch!!.add.map { it.en })
        assertEquals(listOf("Ribbon"), patch.drop)
        assertEquals("淋雨后披散着湿发", patch.note)
        assertEquals(0, updater.cursor(7L).lastUpdatedChapter)
        assertTrue(cursorFile().isFile)
        assertEquals("story-look-cursor-v1.json", cursorFile().name)

        val notDue = updater.updateIfDue(7L, 3, chapters(4), people)
        assertEquals(StoryLookAutoUpdater.REASON_NOT_DUE, notDue.skippedReason)
        assertEquals(1, calls)
        assertFalse(updater.isAutoUpdateDue(7L, 3))
        assertTrue(updater.isAutoUpdateDue(7L, 4))
    }

    @Test fun parserStripsThinkFencesIgnoresNonEnglishAddAndCapsLists() {
        val hugeAdds = (1..30).joinToString(",") { """{"en":"tag_$it","zh":"标签$it","k":"look"}""" }
        val raw = """
            <think>let me think {"characters":[]}</think>
            ```json
            {"characters":[{"name":"林","add":[
                {"en":"湿发","zh":"湿发","k":"look"},
                {"en":"wet hair","zh":"湿发","k":"look"},
                {"en":"Wet_Hair","zh":"重复","k":"look"},
                $hugeAdds
            ],"drop":["ribbon","Ribbon","hat","帽子","smile"],"note":" 淋雨后   披散着湿发  "}]}
            ```
        """.trimIndent()
        val parsed = parseStoryLookDeltas(raw, characters("lin" to "林", "other" to "路人"))
        assertEquals(1, parsed.size)
        val delta = parsed.single()
        assertEquals("lin", delta.characterKey)
        assertEquals(StoryLookAutoUpdater.MAX_ADD_PER_CHARACTER, delta.add.size)
        assertEquals("wet hair", delta.add.first().en)
        assertTrue(delta.add.none { it.en.any { c -> c.code > 127 } })
        assertEquals(listOf("ribbon", "smile"), delta.drop)
        assertEquals("淋雨后 披散着湿发", delta.note)
        assertFalse(isEnglishStoryLookTag("湿发"))
        assertTrue(isEnglishStoryLookTag("wet hair"))
    }

    @Test fun parserAcceptsCharacterKeyAndRejectsBrokenJson() {
        val raw = """{"characters":[{"name":"lin","add":[{"en":"silver_hair","zh":"银发","k":"outfit"}],"drop":[],"note":"新发型"}]}"""
        val delta = parseStoryLookDeltas(raw, characters("lin" to "林")).single()
        assertEquals(StoryLookKind.OUTFIT, delta.add.single().kind)
        assertTrue(parseStoryLookDeltas("<think>oops", characters("lin" to "林")).isEmpty())
        assertTrue(parseStoryLookDeltas("not json at all", characters("lin" to "林")).isEmpty())
        assertTrue(parseStoryLookDeltas("""{"characters":[{"name":"nobody","add":[{"en":"hat"}]}]}""",
            characters("lin" to "林")).isEmpty())
    }

    @Test fun parserCapsDropListAndMergeKeepsExistingAdds() {
        val base = (1..15).joinToString(", ") { "base_$it" }
        val input = StoryLookCharacterInput(
            characterKey = "lin", name = "林", baseAppearance = base,
            existingPatch = StoryLookPatch(
                characterKey = "lin",
                add = listOf(StoryLookTag(en = "wet hair", zh = "湿发")),
                drop = listOf("base_1"),
                note = "旧状态"
            )
        )
        val drops = (1..15).joinToString(",") { "\"base_$it\"" }
        val raw = """{"characters":[{"name":"林","add":[{"en":"Wet_Hair","zh":"重复"},{"en":"pale","zh":"苍白"}],"drop":[$drops],"note":""}]}"""
        val merged = mergeStoryLookPatch(input, parseStoryLookDeltas(raw, listOf(input)).single(), chapterIndex = 3)!!
        assertEquals(listOf("wet hair", "pale"), merged.add.map { it.en })
        assertEquals(StoryLookAutoUpdater.MAX_DROP_PER_CHARACTER, merged.drop.size)
        assertEquals("旧状态", merged.note)
        assertEquals(3, merged.updatedChapter)
    }

    @Test fun manualUpdateBypassesAutoSwitchAndClearAllResetsCursor() = runBlocking {
        val store = StoryLookStore(storeFile())
        val cursor = StoryLookCursorStore(cursorFile())
        var calls = 0
        val updater = StoryLookAutoUpdater(store, cursor, noWaitGate()) { _, _ ->
            calls++
            """{"characters":[{"name":"林","add":[{"en":"wet hair","zh":"湿发","k":"look"}],"drop":[],"note":"湿发"}]}"""
        }
        val people = characters("lin" to "林")
        updater.setAutoEnabled(7L, false)
        assertFalse(updater.isAutoEnabled(7L))
        val auto = updater.updateIfDue(7L, 0, chapters(2), people)
        assertEquals(StoryLookAutoUpdater.REASON_DISABLED, auto.skippedReason)
        assertEquals(0, calls)

        val manual = updater.updateNow(7L, 2, chapters(4).map { it.copy(index = it.index + 2) }, people)
        assertTrue(manual.ran)
        assertEquals(listOf("lin"), manual.updatedCharacters)
        assertEquals(1, calls)
        assertNotNull(store.patch(7L, "lin"))

        assertTrue(updater.clearAll(7L))
        assertTrue(store.patchesForBook(7L).isEmpty())
        assertEquals(-1, updater.cursor(7L).lastUpdatedChapter)
        assertFalse(updater.isAutoEnabled(7L))
        updater.setAutoEnabled(7L, true)
        assertTrue(updater.isAutoUpdateDue(7L, 2))
    }

    @Test fun concurrentCallsAreSingleFlightAndSecondReturnsBusy() = runBlocking {
        val store = StoryLookStore(storeFile())
        val cursor = StoryLookCursorStore(cursorFile())
        val gate = CompletableDeferred<String>()
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val updater = StoryLookAutoUpdater(store, cursor, noWaitGate()) { _, _ ->
            calls++
            started.complete(Unit)
            gate.await()
        }
        val people = characters("lin" to "林")
        val first = async(Dispatchers.Default) { updater.updateNow(7L, 0, chapters(2), people) }
        withContext(Dispatchers.Default) { started.await() }
        val second = updater.updateNow(7L, 0, chapters(2), people)
        assertEquals(StoryLookAutoUpdater.REASON_BUSY, second.skippedReason)
        gate.complete("""{"characters":[]}""")
        assertTrue(first.await().ran)
        assertEquals(1, calls)
    }

    @Test fun llmFailureReturnsErrorWithoutAdvancingCursor() = runBlocking {
        val store = StoryLookStore(storeFile())
        val cursor = StoryLookCursorStore(cursorFile())
        val updater = StoryLookAutoUpdater(store, cursor, noWaitGate()) { _, _ -> error("network down") }
        updater.setAutoEnabled(7L, true)
        val result = updater.updateIfDue(7L, 0, chapters(2), characters("lin" to "林"))
        assertEquals("network down", result.error)
        assertFalse(result.ran)
        assertNull(store.patch(7L, "lin"))
        assertEquals(-1, cursor.cursor(7L).lastUpdatedChapter)
        assertTrue(updater.isAutoUpdateDue(7L, 0))
    }

    @Test fun promptKeepsOnlyFourRecentChaptersAndCapsTextAt12000Chars() = runBlocking {
        val store = StoryLookStore(storeFile())
        val cursor = StoryLookCursorStore(cursorFile())
        var captured = ""
        val updater = StoryLookAutoUpdater(store, cursor, noWaitGate()) { _, user ->
            captured = user
            """{"characters":[]}"""
        }
        val longChapters = (0..5).map { index ->
            val body = if (index == 5) "a".repeat(20_000) else "b".repeat(6_000)
            StoryLookChapterText(index = index, title = "T$index", text = "CH${index}_MARK $body")
        }
        updater.updateNow(7L, 5, longChapters, characters("lin" to "林"))
        assertFalse(captured.contains("CH0_MARK"))
        assertFalse(captured.contains("CH1_MARK"))
        assertTrue(captured.contains("CH2_MARK"))
        assertTrue(captured.contains("CH5_MARK"))
        // 4 chapters share 12,000 chars -> 3,000 chars each.
        assertTrue(captured.contains("a".repeat(2_900)))
        assertFalse(captured.contains("a".repeat(3_100)))
    }

    @Test fun llmCallRunsThroughInjectedBackgroundGateAndAppliesCooldown() = runBlocking {
        var now = 0L
        val gate = BackgroundLlmGate.forTest(
            nowMillis = { now },
            sleeper = { slept -> now += slept },
            baseCooldownMillis = 400L
        )
        val updater = StoryLookAutoUpdater(
            StoryLookStore(storeFile()),
            StoryLookCursorStore(cursorFile()),
            gate
        ) { _, _ -> """{"characters":[]}""" }
        val result = updater.updateNow(7L, 0, chapters(2), characters("lin" to "林"))
        assertTrue(result.ran)
        assertEquals(400L, gate.nextAllowedAt - now)
    }

    @Test fun transientLlmFailureEscalatesGateBackoffBeforeReturningError() = runBlocking {
        var now = 0L
        val gate = BackgroundLlmGate.forTest(
            nowMillis = { now },
            sleeper = { slept -> now += slept }
        )
        val updater = StoryLookAutoUpdater(
            StoryLookStore(storeFile()),
            StoryLookCursorStore(cursorFile()),
            gate
        ) { _, _ -> throw com.mozhi.reader.ai.client.AiClientException.Http(503, "busy") }
        val result = updater.updateNow(7L, 0, chapters(2), characters("lin" to "林"))
        assertFalse(result.ran)
        assertEquals(1, gate.transientFailureCount)
        assertEquals(5_000L, gate.nextAllowedAt - now)
    }
}