package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.ChatRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinMultiShotPlannerTest {
    @Test
    fun buildMessagesCarriesCastSummaryTextAndSchema() {
        val request = BuiltinPlanRequest(
            text = "正文段落：她推开门，月光洒进走廊。",
            imageLimit = 3,
            chapterTitle = "雨夜",
            characters = listOf(
                BuiltinCastMember("k1", "小红", "silver hair, blue eyes", "white dress")
            ),
            previousChapterSummary = "上一章：她在车站告别。",
            instruction = "保持冷色调"
        )

        val messages = BuiltinMultiShotPlanner.buildMessages(request)

        assertEquals(2, messages.size)
        assertEquals(ChatRole.SYSTEM, messages[0].role)
        assertEquals(ChatRole.USER, messages[1].role)
        val system = messages[0].content
        listOf("\"images\"", "\"source\"", "\"composition\"", "\"characters\"", "\"position\"").forEach {
            assertTrue("system prompt should contain $it", system.contains(it))
        }
        val user = messages[1].content
        assertTrue(user.contains("她推开门"))
        assertTrue(user.contains("上一章：她在车站告别"))
        assertTrue(user.contains("小红"))
        assertTrue(user.contains("silver hair, blue eyes"))
        assertTrue(user.contains("white dress"))
        assertTrue(user.contains("【期望张数】3"))
        assertTrue(user.contains("保持冷色调"))
        assertTrue(user.contains("雨夜"))
    }

    @Test
    fun parseLenientJsonSkipsOnlyBrokenShot() {
        val raw = """
            <think>
            这里是被思考块包裹的假镜头 {"images":[{"scene":"bad"}]}
            </think>
            ```json
            {
              "images": [
                {
                  "source": "她推开门",
                  "title": "推门",
                  "moment": "月光洒进走廊",
                  "rating": "sfw",
                  "size": "832x1216",
                  "scene": "doorway, moonlight",
                  "composition": {"shot": "wide shot", "lighting": "moonlight"},
                  "characters": [
                    {"name": "小红（女主）", "registered": true, "gender": "girl",
                     "position": {"x": 0.2, "y": 0.5, "depth": "midground"},
                     "tags": ["silver hair", "blue eyes"],}
                  ],
                },
                {"source": "坏镜头", "scene": , "title": "broken"},
                {"source": "回头", "title": "回头", "scene": "corridor", "composition": null}
              ]
            }
            ```
        """.trimIndent()

        val shots = BuiltinMultiShotPlanner.parse(raw)

        assertEquals(2, shots.size)
        val first = shots[0]
        assertEquals("她推开门", first.source)
        assertEquals("推门", first.title)
        assertEquals("月光洒进走廊", first.moment)
        assertEquals("832x1216", first.size)
        assertEquals("wide shot", first.composition.shot)
        assertEquals("moonlight", first.composition.lighting)
        assertEquals("", first.composition.camera)
        val character = first.characters.single()
        assertEquals("小红（女主）", character.name)
        assertTrue(character.registered)
        assertEquals("girl", character.gender)
        assertEquals(0.2f, character.position.x, 0.001f)
        assertEquals("midground", character.position.depth)
        assertEquals(listOf("silver hair", "blue eyes"), character.tags)

        val second = shots[1]
        assertEquals("回头", second.title)
        assertEquals("corridor", second.scene)
        assertEquals(BuiltinComposition(), second.composition)
        assertTrue(second.characters.isEmpty())

        assertEquals(1, BuiltinMultiShotPlanner.parse(raw, maxImages = 1).size)
    }

    @Test
    fun parseShotToleratesStringTagsAndStringPosition() {
        val block = """
            {"source": "她回头", "title": "回头", "tags": "a, b",
             "characters": [{"name": "阿明", "gender": "boy", "registered": false,
                             "tags": "black hair, scarf",
                             "position": {"x": "0.8", "y": 0.6, "depth": "foreground"}}],}
        """.trimIndent()

        val shot = BuiltinMultiShotPlanner.parseShot(block)

        assertNotNull(shot)
        val character = shot!!.characters.single()
        assertEquals(listOf("black hair", "scarf"), character.tags)
        assertEquals(0.8f, character.position.x, 0.001f)
        assertEquals(0.6f, character.position.y, 0.001f)
        assertTrue(character.position.depth.isNotEmpty())
    }

    @Test
    fun malformedOrEmptyShotsAreRejectedWithoutThrowing() {
        assertNull(BuiltinMultiShotPlanner.parseShot("not json"))
        assertNull(BuiltinMultiShotPlanner.parseShot("{}"))
        assertTrue(BuiltinMultiShotPlanner.parse("```json\n{broken\n```").isEmpty())
        assertTrue(BuiltinMultiShotPlanner.parse("").isEmpty())
    }
}