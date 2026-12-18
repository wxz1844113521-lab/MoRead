package com.mozhi.reader.ai.illustrationv2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinShotCompilerTest {
    private val cast = listOf(
        BuiltinCastMember("k1", "小红", "silver hair, blue eyes", "white dress"),
        BuiltinCastMember("k2", "阿明", "short black hair", "school uniform")
    )

    @Test
    fun compilesRatingCountPositionCastAndStripsSizeMarkers() {
        val shot = BuiltinPlannedShot(
            source = "她推开门",
            title = "推门",
            rating = "sfw",
            size = "832x1216",
            scene = "rainy street, 832x1216, night",
            composition = BuiltinComposition(
                shot = "wide shot",
                camera = "from below",
                layout = "rule of thirds",
                lighting = "moonlight"
            ),
            interaction = "holding umbrella",
            characters = listOf(
                BuiltinCharacterPlan(
                    name = "小红（女主）",
                    registered = true,
                    gender = "girl",
                    appearance = "wet hair",
                    pose = "standing",
                    action = "pushing door",
                    expression = "calm",
                    gaze = "looking ahead",
                    outfit = "white dress",
                    position = BuiltinCharacterPosition(0.2f, 0.55f, "midground"),
                    tags = listOf("umbrella")
                )
            )
        )

        val prompt = BuiltinShotCompiler.compilePrompt(shot, cast)

        assertEquals("832x1216", prompt.size)
        assertTrue(prompt.positive.startsWith("sfw, 1girl, "))
        assertTrue(prompt.positive.contains("rainy street"))
        assertTrue(prompt.positive.contains("wide shot"))
        assertTrue(prompt.positive.contains("moonlight"))
        assertTrue(prompt.positive.contains("holding umbrella"))
        assertFalse(prompt.positive.contains("832x1216"))
        val characterPrompt = prompt.characterPrompts.single()
        assertTrue(characterPrompt.contains("silver hair"))
        assertTrue(characterPrompt.contains("blue eyes"))
        assertTrue(characterPrompt.contains("white dress"))
        assertTrue(characterPrompt.contains("wet hair"))
        assertTrue(characterPrompt.contains("standing"))
        assertTrue(characterPrompt.contains("on left"))
        assertEquals("0.1,0.5", prompt.characterCenters.single())
        assertEquals(listOf("k1"), prompt.characterKeys)
        assertEquals("她推开门", prompt.anchorText)
    }

    @Test
    fun compilesMultipleCharactersNoHumansAndUnregisteredPassThrough() {
        val twoPeople = BuiltinPlannedShot(
            scene = "walking in the park",
            characters = listOf(
                BuiltinCharacterPlan(name = "小红", registered = true, gender = "girl", position = BuiltinCharacterPosition(0.3f, 0.5f)),
                BuiltinCharacterPlan(
                    name = "路人少年",
                    registered = false,
                    gender = "boy",
                    tags = listOf("black hair", "scarf"),
                    position = BuiltinCharacterPosition(0.7f, 0.5f)
                )
            )
        )
        val compiled = BuiltinShotCompiler.compilePrompt(twoPeople, cast)
        assertTrue(compiled.positive.startsWith("sfw, 1girl, 1boy, "))
        assertTrue(compiled.positive.contains("walking in the park"))
        assertEquals(2, compiled.characterPrompts.size)
        assertTrue(compiled.characterPrompts[0].contains("white dress"))
        assertTrue(compiled.characterPrompts[0].contains("on left"))
        assertTrue(compiled.characterPrompts[1].contains("black hair"))
        assertTrue(compiled.characterPrompts[1].contains("scarf"))
        assertTrue(compiled.characterPrompts[1].contains("on right"))
        assertFalse(compiled.characterPrompts[1].contains("school uniform"))
        assertEquals("0.3,0.5", compiled.characterCenters[0])
        assertEquals("0.7,0.5", compiled.characterCenters[1])
        assertEquals(listOf("k1"), compiled.characterKeys)

        val scenery = BuiltinShotCompiler.compilePrompt(
            BuiltinPlannedShot(scene = "empty snow field", characters = emptyList())
        )
        assertTrue(scenery.positive.startsWith("sfw, no humans, "))
        assertTrue(scenery.characterPrompts.isEmpty())
    }

    @Test
    fun nsfwNudeShotSkipsRegisteredFixedOutfitAndExtractsSceneSize() {
        val shot = BuiltinPlannedShot(
            rating = "nsfw",
            size = "",
            scene = "bedroom, nude, 1216x832, soft light",
            characters = listOf(
                BuiltinCharacterPlan(
                    name = "小红",
                    registered = true,
                    gender = "girl",
                    appearance = "silver hair",
                    pose = "lying",
                    outfit = "white dress",
                    position = BuiltinCharacterPosition(0.8f, 0.3f)
                )
            )
        )

        val prompt = BuiltinShotCompiler.compilePrompt(shot, cast)

        assertEquals("1216x832", prompt.size)
        assertTrue(prompt.positive.startsWith("nsfw, 1girl, "))
        assertTrue(prompt.positive.contains("bedroom"))
        assertTrue(prompt.positive.contains("nude"))
        assertFalse(prompt.positive.contains("1216x832"))
        val characterPrompt = prompt.characterPrompts.single()
        assertTrue(characterPrompt.contains("silver hair"))
        assertFalse(characterPrompt.contains("white dress"))
        assertTrue(characterPrompt.contains("on right"))
        assertEquals("0.9,0.3", prompt.characterCenters.single())
        assertEquals("nsfw", prompt.rating)
    }

    @Test
    fun coordinateSnappingAndPositionWordsFollowFiveByFiveGrid() {
        listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f).forEach { value ->
            assertEquals(value, BuiltinShotCompiler.snapCoordinate(value), 0.0001f)
        }
        assertEquals(0.1f, BuiltinShotCompiler.snapCoordinate(0.05f), 0.0001f)
        assertEquals(0.9f, BuiltinShotCompiler.snapCoordinate(0.95f), 0.0001f)
        assertEquals(0.1f, BuiltinShotCompiler.snapCoordinate(-1f), 0.0001f)
        assertEquals(0.9f, BuiltinShotCompiler.snapCoordinate(2f), 0.0001f)
        assertEquals(0.5f, BuiltinShotCompiler.snapCoordinate(Float.NaN), 0.0001f)
        assertEquals("on left", BuiltinShotCompiler.positionWordFor(0.1f))
        assertEquals("on left", BuiltinShotCompiler.positionWordFor(0.3f))
        assertEquals("centered", BuiltinShotCompiler.positionWordFor(0.5f))
        assertEquals("on right", BuiltinShotCompiler.positionWordFor(0.7f))
        assertEquals("on right", BuiltinShotCompiler.positionWordFor(0.9f))
        assertEquals("小红", BuiltinShotCompiler.normalizeCharacterName("小红（女主）"))
        assertEquals("小红", BuiltinShotCompiler.normalizeCharacterName(" 小红 (主角) "))
    }

    @Test
    fun compileMapsPlannedShotsToExactUtf16Passages() {
        val body = "雨夜街道上，少女撑着伞慢慢走过。\n\n她推开门，月光洒进走廊，灰尘在光柱里漂浮。"
        val shots = listOf(
            BuiltinPlannedShot(
                source = "雨夜街道上，少女撑着伞慢慢走过。",
                title = "雨夜",
                scene = "rainy street, umbrella",
                size = "832x1216",
                characters = listOf(BuiltinCharacterPlan(name = "小红", gender = "girl"))
            ),
            BuiltinPlannedShot(
                source = "她推开门，月光洒进走廊",
                title = "推门",
                moment = "月光洒进走廊",
                scene = "doorway, moonlight",
                size = "1216x832",
                characters = listOf(BuiltinCharacterPlan(name = "小红", gender = "girl"))
            )
        )

        val compiled = BuiltinShotCompiler.compile(
            body = body,
            chapterIndex = 2,
            readableEnd = body.length,
            shots = shots,
            cast = cast,
            stableAnchor = "builtin-multi"
        )

        assertEquals(2, compiled.size)
        assertEquals(listOf("st-img-0", "st-img-1"), compiled.map { it.passage.id })
        assertEquals(listOf(0, 1), compiled.map { it.order })
        assertEquals(body.indexOf("雨夜街道上"), compiled[0].passage.startOffset)
        assertEquals(body.indexOf("她推开门"), compiled[1].passage.startOffset)
        compiled.forEach { shot ->
            assertEquals(2, shot.passage.chapterIndex)
            assertEquals(
                body.substring(shot.passage.startOffset, shot.passage.endOffset),
                shot.passage.text
            )
            assertTrue(shot.passage.startOffset in 0 until shot.passage.endOffset)
            assertTrue(shot.passage.endOffset <= body.length)
        }
        assertEquals("832x1216", compiled[0].size)
        assertEquals("1216x832", compiled[1].size)
        assertEquals("推门", compiled[1].title)
        assertEquals("k1", compiled[0].characterKeys.single())
    }

    @Test
    fun compileFlexiblyAnchorsParaphrasedSourceWithoutFailing() {
        val body = "第一段，她站在窗边看雨。\n\n第二段，远处传来钟声。"
        val shots = listOf(
            BuiltinPlannedShot(source = "完全改写过的定位句", title = "窗边", scene = "window, rain"),
            BuiltinPlannedShot(source = "", moment = "钟声", title = "钟声", scene = "distant tower")
        )
        val compiled = BuiltinShotCompiler.compile(body, 0, body.length, shots)
        assertEquals(2, compiled.size)
        compiled.forEach { shot ->
            assertEquals(body.substring(shot.passage.startOffset, shot.passage.endOffset), shot.passage.text)
            assertTrue(shot.passage.endOffset <= body.length)
        }
    }
}