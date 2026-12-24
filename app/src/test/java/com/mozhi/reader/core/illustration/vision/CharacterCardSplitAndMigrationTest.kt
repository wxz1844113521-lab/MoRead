package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustrationv2.host.ChapterNsfwRoutingSupport
import com.mozhi.reader.core.illustrationv2.host.buildHostCharacters
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRoleKind
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.feature.characters.buildUnifiedCharacterCards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CharacterCardSplitAndMigrationTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun splitsChineseAndEnglishAppearanceIntoPermanentAndOutfit() {
        val raw = """
            银色长发，琥珀色瞳孔，左眼角泪痣，身着黑色风衣与白色衬衫，腰佩长剑
            silver long hair, amber eyes, mole under eye, black coat, white shirt, hairpin
        """.trimIndent()
        val split = CharacterAppearanceSplitter.split(raw)
        assertTrue(split.permanentAppearance.contains("银色长发"))
        assertTrue(split.permanentAppearance.contains("琥珀色瞳孔"))
        assertTrue(split.permanentAppearance.contains("泪痣"))
        assertTrue(split.permanentAppearance.contains("silver long hair"))
        assertTrue(split.permanentAppearance.contains("amber eyes"))
        assertFalse(split.permanentAppearance.contains("黑色风衣"))
        assertFalse(split.permanentAppearance.contains("black coat"))

        assertTrue(split.defaultOutfit.contains("黑色风衣"))
        assertTrue(split.defaultOutfit.contains("长剑"))
        assertTrue(split.defaultOutfit.contains("black coat"))
        assertTrue(split.defaultOutfit.contains("hairpin"))
    }

    @Test fun legacyCharacterWithoutCardMetaRetainsAppearanceAndRefs() {
        val entity = NovelWorkbenchCharacterEntity(
            bookId = 1L, characterKey = "linwan", name = "林晚",
            appearance = "银色长发，琥珀瞳，黑色长裙", sinceChapter = 0,
            confirmed = true, appearanceLocked = true, updatedAt = 1L
        )
        val look = LookSpec(
            id = "look-1", characterKey = "linwan", name = "林晚", sinceChapter = 0,
            natural = entity.appearance, referenceIds = listOf("101", "102"), source = "manual"
        )
        val store = CharacterCardStore.inMemory()
        val storyLooks = StoryLookStore(tmp.newFile("story-look.json"))
        val chars = buildHostCharacters(
            bookId = 1L, chapterIndex = 0, entities = listOf(entity), looks = listOf(look),
            scope = ReadingScope.upto(0, Int.MAX_VALUE), includeSoftCharacters = true,
            storyLooks = storyLooks, isNsfw = false, characterCards = store
        )
        assertEquals(1, chars.size)
        assertEquals("银色长发，琥珀瞳，黑色长裙", chars.first().appearances.first().natural)
        assertEquals(listOf("101", "102"), chars.first().appearances.first().referenceIds)
    }

    @Test fun splitModeSkipsOutfitOnNsfwAndPreservesPermanentAndPrimaryRef() {
        val store = CharacterCardStore.inMemory()
        store.saveCard(
            bookId = 1L,
            CharacterCardMeta(
                characterKey = "linwan",
                permanentAppearance = "银色长发，琥珀色瞳孔，纤细体态",
                defaultOutfit = "黑色制服，红围巾",
                outfitCleared = false,
                referenceIds = listOf("ref-main", "ref-2", "ref-3", "ref-4")
            )
        )
        val entity = NovelWorkbenchCharacterEntity(
            bookId = 1L, characterKey = "linwan", name = "林晚",
            appearance = "旧文案", sinceChapter = 0,
            confirmed = true, appearanceLocked = true, updatedAt = 1L
        )
        val look = LookSpec(id = "l1", characterKey = "linwan", name = "林晚", sinceChapter = 0, natural = "旧文案", source = "manual")
        val storyLooks = StoryLookStore(tmp.newFile("story-look2.json"))

        val normal = buildHostCharacters(
            1L, 0, listOf(entity), listOf(look), ReadingScope.upto(0, Int.MAX_VALUE),
            true, storyLooks, isNsfw = false, characterCards = store
        )
        assertTrue(normal.first().appearances.first().natural.contains("黑色制服"))
        assertEquals(listOf("ref-main", "ref-2", "ref-3"), normal.first().appearances.first().referenceIds)

        val nsfw = buildHostCharacters(
            1L, 0, listOf(entity), listOf(look), ReadingScope.upto(0, Int.MAX_VALUE),
            true, storyLooks, isNsfw = true, characterCards = store
        )
        val nsfwNatural = nsfw.first().appearances.first().natural
        assertEquals("银色长发，琥珀色瞳孔，纤细体态", nsfwNatural)
        assertFalse(nsfwNatural.contains("黑色制服"))
        assertEquals("ref-main", nsfw.first().appearances.first().referenceIds.first())
    }

    @Test fun explicitClearOutfitOmitsOutfitEvenInNormalGenerationAndSurvivesAutoExtract() {
        val store = CharacterCardStore.inMemory()
        store.saveCard(
            1L,
            CharacterCardMeta(
                characterKey = "linwan",
                permanentAppearance = "黑色短发，蓝瞳",
                defaultOutfit = "白衬衫",
                outfitCleared = true
            )
        )
        // Auto extraction must keep outfitCleared=true and avoid restoring clothing.
        val afterExtract = store.applyExtractedAppearance(1L, "linwan", "黑色短发，蓝瞳，眼下有痣，身着长裙")
        assertTrue(afterExtract.outfitCleared)
        assertEquals("", afterExtract.defaultOutfit)
        assertTrue(afterExtract.permanentAppearance.contains("眼下有痣"))

        val entity = NovelWorkbenchCharacterEntity(
            bookId = 1L, characterKey = "linwan", name = "林晚",
            appearance = "legacy", sinceChapter = 0,
            confirmed = true, appearanceLocked = true, updatedAt = 1L
        )
        val look = LookSpec("l1", "linwan", "林晚", 0, "legacy", source = "manual")
        val storyLooks = StoryLookStore(tmp.newFile("story-look3.json"))
        val chars = buildHostCharacters(
            1L, 0, listOf(entity), listOf(look), ReadingScope.upto(0, Int.MAX_VALUE),
            true, storyLooks, isNsfw = false, characterCards = store
        )
        assertFalse(chars.first().appearances.first().natural.contains("长裙"))
        assertFalse(chars.first().appearances.first().natural.contains("白衬衫"))
    }

    @Test fun applyNsfwSnapshotRespectsSplitActiveWithoutRegexOverStripping() {
        val snap = CharacterSnapshot(
            key = "k1", name = "角色A",
            appearance = "银色长发，眼角泪痣\n黑色斗篷",
            wardrobe = "黑色斗篷",
            sourceChapterIndex = 0, sourceEndOffset = 10,
            permanentAppearance = "银色长发，眼角泪痣",
            outfitSplitActive = true
        )
        val input = GenerationSessionInput(
            bookId = 1L, chapterIndex = 0, stableAnchor = "a",
            passages = listOf(SelectedPassage("p1", 0, 0, 5, "hello")),
            bodyHash = "h", authorizedChapterIndexes = setOf(0), authorizedEndOffsets = mapOf(0 to 5),
            characterSnapshot = listOf(snap),
            recipe = ImageRecipe(
                cast = listOf(LookSpec("l1", "k1", "角色A", 0, "银色长发，眼角泪痣\n黑色斗篷", tags = "silver hair, black cloak")),
                references = listOf(ReferenceSpec("ref-1", ReferenceKind.CHARACTER, "k1"))
            ),
            schemeId = "s1", configFingerprint = "cf"
        )
        val out = ChapterNsfwRoutingSupport.applyNsfwSnapshot(input, isNsfw = true)
        assertEquals("银色长发，眼角泪痣", out.characterSnapshot.single().appearance)
        assertEquals("", out.characterSnapshot.single().wardrobe)
        assertEquals("银色长发，眼角泪痣", out.recipe.cast.single().natural)
        assertEquals(1, out.recipe.references.size)
        assertFalse(out.recipe.cast.single().tags.contains("cloak"))
    }

    @Test fun unifiedCardsSyncAudiobookRoleVoiceAndPackRoundTrips() {
        val entity = NovelWorkbenchCharacterEntity(
            bookId = 1L, characterKey = "k1", name = "林晚", aliases = "晚晚",
            appearance = "银发，白裙", sinceChapter = 0,
            confirmed = true, appearanceLocked = true, updatedAt = 1L
        )
        val role = AudiobookRoleEntity(
            id = 7L, bookId = 1L, name = "林晚", kind = AudiobookRoleKind.CHARACTER.name,
            gender = "FEMALE", engine = AudiobookEngine.AI.name, voiceId = "v-soft-1", characterKey = "k1"
        )
        val cards = buildUnifiedCharacterCards(
            characters = listOf(entity), cardMetas = emptyMap(), looks = emptyList(), gallery = emptyList(),
            audiobookRoles = listOf(role), aiVoices = emptyList(), systemVoices = emptyList(),
            narrativeRoles = emptyMap(), storyLooks = emptyMap(),
            defaultVoiceLabel = "默认音色", unboundVoiceLabel = "未绑定"
        )
        assertEquals(1, cards.size)
        assertEquals("v-soft-1", cards.first().voiceId)
        assertEquals(7L, cards.first().audiobookRoleId)
        assertEquals("FEMALE", cards.first().gender)

        val pack = CharacterCardPack(
            bookTitle = "测试书", exportedAt = 100L,
            cards = listOf(CharacterCardPackEntry("k1", "林晚", "晚晚", "FEMALE", "银发", "白裙", false, true, listOf("r1"), "AI", "v-soft-1"))
        )
        val decoded = CharacterCardPack.decode(CharacterCardPack.encode(pack))
        assertEquals(pack, decoded)
    }
}
