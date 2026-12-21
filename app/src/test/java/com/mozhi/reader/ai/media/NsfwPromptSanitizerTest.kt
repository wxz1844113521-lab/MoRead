package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.illustrationv2.BuiltinCastMember
import com.mozhi.reader.ai.illustrationv2.BuiltinCharacterPlan
import com.mozhi.reader.ai.illustrationv2.BuiltinPlannedShot
import com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.vision.StoryLookKind
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookStore
import com.mozhi.reader.core.illustration.vision.StoryLookTag
import com.mozhi.reader.core.illustrationv2.host.buildHostCharacters
import com.mozhi.reader.core.retrieval.ReadingScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NsfwPromptSanitizerTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun stripWardrobeTokensKeepsPhysicalTraitsAndDropsClothing() {
        val cleaned = NsfwPromptSanitizer.stripWardrobeTokens(
            "silver hair, blue eyes, white dress, school uniform, petite, black stockings, ribbon",
            tags = true
        )
        assertTrue(cleaned.contains("silver hair"))
        assertTrue(cleaned.contains("blue eyes"))
        assertTrue(cleaned.contains("petite"))
        assertFalse(cleaned.contains("white dress"))
        assertFalse(cleaned.contains("school uniform"))
        assertFalse(cleaned.contains("stockings"))
    }

    @Test fun sanitizeNegativePromptRemovesNsfwBlockersWhileKeepingQualityAndAnatomy() {
        val cleaned = NsfwPromptSanitizer.sanitizeNegativePrompt(
            "nsfw, explicit, nude, naked, r18, lowres, worst quality, bad anatomy, bad hands, extra digits"
        )
        assertFalse(cleaned.contains("nsfw"))
        assertFalse(cleaned.contains("explicit"))
        assertFalse(cleaned.contains("nude"))
        assertFalse(cleaned.contains("naked"))
        assertFalse(cleaned.contains("r18"))
        assertTrue(cleaned.contains("lowres"))
        assertTrue(cleaned.contains("worst quality"))
        assertTrue(cleaned.contains("bad anatomy"))
        assertTrue(cleaned.contains("bad hands"))
    }

    @Test fun buildHostCharactersInNsfwModeSkipsOutfitPatchesAndStripsWardrobe() {
        val storyStore = StoryLookStore(tmp.newFile("story-look.json"))
        storyStore.savePatch(
            7L,
            StoryLookPatch(
                characterKey = "sagiri",
                add = listOf(
                    StoryLookTag("blush", "脸红", StoryLookKind.LOOK),
                    StoryLookTag("pink hoodie", "粉色卫衣", StoryLookKind.OUTFIT)
                ),
                updatedChapter = 1
            )
        )
        val entities = listOf(
            NovelWorkbenchCharacterEntity(
                bookId = 7L,
                characterKey = "sagiri",
                name = "纱雾",
                appearance = "silver hair, blue eyes, white dress, knee-high socks",
                confirmed = true,
                appearanceLocked = false,
                sinceChapter = 0,
                updatedAt = 1L
            )
        )
        val nsfwChars = buildHostCharacters(
            bookId = 7L,
            chapterIndex = 1,
            entities = entities,
            looks = emptyList(),
            scope = ReadingScope.upto(1, Int.MAX_VALUE),
            includeSoftCharacters = true,
            storyLooks = storyStore,
            isNsfw = true
        )
        val look = nsfwChars.single().appearances.single()
        assertTrue(look.natural.contains("silver hair"))
        assertTrue(look.natural.contains("blush"))
        assertFalse(look.natural.contains("pink hoodie"))
        assertFalse(look.natural.contains("white dress"))
        assertFalse(look.natural.contains("socks"))
    }

    @Test fun stFreezeAndBuiltinCompilerSanitizeForNsfw() {
        val compiled = BuiltinShotCompiler.compilePrompt(
            shot = BuiltinPlannedShot(
                rating = "nsfw",
                scene = "bedroom, warm lamp",
                characters = listOf(BuiltinCharacterPlan(name = "纱雾", gender = "girl"))
            ),
            cast = listOf(
                BuiltinCastMember(
                    key = "sagiri",
                    name = "纱雾",
                    appearance = "silver hair, blue eyes, white nightgown",
                    outfit = "blue pajamas"
                )
            ),
            isNsfw = true
        )
        assertEquals("nsfw", compiled.rating)
        assertTrue(compiled.characterPrompts.single().contains("silver hair"))
        assertFalse(compiled.characterPrompts.single().contains("nightgown"))
        assertFalse(compiled.characterPrompts.single().contains("pajamas"))

        val passage = SelectedPassage("st-img-0", 0, 0, 5, "夜色朦胧。")
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 0,
            stableAnchor = "a1",
            passages = listOf(passage),
            bodyHash = "h1",
            authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to 5),
            characterSnapshot = emptyList(),
            recipe = ImageRecipe(nsfw = true),
            schemeId = "nai",
            configFingerprint = "cfg",
            director = DirectorPresetSnapshot(negativePrompt = "nsfw, nude, worst quality"),
            stDirector = StDirectorSnapshot(
                presetId = "st1",
                presetName = "ST",
                images = listOf(
                    StDirectorImage(
                        order = 0,
                        regex = "夜色朦胧。",
                        sceneComposition = "1girl, nude, bedroom",
                        characters = listOf(StDirectorCharacter(0, "silver hair, nude", "0.5,0.5", "nsfw, explicit, extra digits"))
                    )
                )
            )
        )
        val frozen = StPresetFrozenPrompt.freeze(
            input,
            PlannedShot("s1", 0, listOf("st-img-0"), "夜色"),
            ImageCapabilities(tags = true, perCharacterPrompt = true)
        )
        assertFalse(frozen.negative.contains("nsfw"))
        assertFalse(frozen.negative.contains("nude"))
        assertTrue(frozen.negative.contains("worst quality"))
        assertFalse(frozen.characterNegativePrompts.single().contains("explicit"))
        assertTrue(frozen.characterNegativePrompts.single().contains("extra digits"))
    }

    @Test fun wordBoundaryPreventsFalsePositivesAndProsePreservesHairEyes() {
        val safeTags = NsfwPromptSanitizer.stripWardrobeTokens(
            "what, that, landscape, suitable, childhood, address, escape, harvest, white_dress, school_uniform",
            tags = true
        )
        listOf("what", "that", "landscape", "suitable", "childhood", "address", "escape", "harvest").forEach { word ->
            assertTrue("Expected '$word' to be preserved in '$safeTags'", safeTags.contains(word))
        }
        assertFalse(safeTags.contains("white_dress"))
        assertFalse(safeTags.contains("school_uniform"))

        val cleanedProse = NsfwPromptSanitizer.stripWardrobeTokens(
            "银色长发蓝色眼睛的少女穿着白色连衣裙和黑色丝袜",
            tags = false
        )
        assertTrue("Expected hair/eyes preserved, got: $cleanedProse", cleanedProse.contains("银色长发蓝色眼睛的少女"))
        assertFalse(cleanedProse.contains("白色连衣裙"))
        assertFalse(cleanedProse.contains("黑色丝袜"))

        assertEquals("", NsfwPromptSanitizer.stripWardrobeTokens("穿着白色连衣裙", tags = false))
    }

    @Test fun builtinNsfwCompilerPreservesShotPlanClothingWhileStrippingArchiveWardrobe() {
        val compiled = BuiltinShotCompiler.compilePrompt(
            shot = BuiltinPlannedShot(
                rating = "nsfw",
                scene = "dim bedroom",
                characters = listOf(
                    BuiltinCharacterPlan(
                        name = "纱雾",
                        gender = "girl",
                        appearance = "silver hair, lace lingerie, black stockings",
                        outfit = "bikini"
                    )
                )
            ),
            cast = listOf(
                BuiltinCastMember(
                    key = "sagiri",
                    name = "纱雾",
                    appearance = "silver hair, blue eyes, white dress, school uniform",
                    outfit = "school uniform"
                )
            ),
            isNsfw = true
        )
        val prompt = compiled.characterPrompts.single()
        assertFalse(prompt.contains("white dress"))
        assertFalse(prompt.contains("school uniform"))
        assertTrue(prompt.contains("lace lingerie"))
        assertTrue(prompt.contains("black stockings"))
        assertTrue(prompt.contains("bikini"))
    }
}
