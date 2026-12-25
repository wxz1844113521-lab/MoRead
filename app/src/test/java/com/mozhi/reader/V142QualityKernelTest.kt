package com.mozhi.reader

import com.mozhi.reader.ai.client.NovelAiPromptBudgeter
import com.mozhi.reader.ai.client.PromptBudgetInput
import com.mozhi.reader.ai.illustrationv2.BuiltinCastMember
import com.mozhi.reader.ai.illustrationv2.BuiltinCharacterPlan
import com.mozhi.reader.ai.illustrationv2.BuiltinCharacterPosition
import com.mozhi.reader.ai.illustrationv2.BuiltinPlannedShot
import com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler
import com.mozhi.reader.ai.illustrationv2.CharacterSlotGuard
import com.mozhi.reader.ai.media.CharacterAnchorResolver
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageEvidenceKind
import com.mozhi.reader.ai.media.ImageGenerationEvidence
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.WardrobeInlineArtBridge
import com.mozhi.reader.core.database.entity.IllustrationEntity
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class V142QualityKernelTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("v142-quality-kernel").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun createImage(relativePath: String): File {
        val file = File(tempDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        return file
    }

    @Test
    fun promptBudgeterEnforcesFourTiersAndStyleSoftCapWithoutSplittingWeightBlocks() {
        val stylePrefix = listOf(
            "1.2::artist:alpha_one, artist:beta_two::",
            "1.1::artist:gamma_three, painterly::",
            "1.05::artist:delta_four, soft shading::",
            "artist:epsilon_five_very_long_name_0123456789",
            "artist:zeta_six_very_long_name_0123456789",
            "artist:eta_seven_very_long_name_0123456789",
            "artist:theta_eight_very_long_name_0123456789",
            "artist:iota_nine_very_long_name_0123456789",
            "artist:kappa_ten_very_long_name_0123456789"
        ).joinToString(", ")
        val core = "sfw, 1girl, 2koma, smiling, waving hand"
        val dna = "silver hair, amber eyes, mole under left eye"
        val env = (1..40).joinToString(", ") { "detailed_env_lighting_tag_$it" }

        val result = NovelAiPromptBudgeter.budget(
            PromptBudgetInput(
                p0Core = core,
                p1CharacterDna = dna,
                p2StylePrefix = stylePrefix,
                p3SecondaryEnvironment = env,
                maxChars = 1000
            )
        )

        assertTrue("Final prompt must fit 1000 chars: ${result.prompt.length}", result.prompt.length <= 1000)
        assertTrue("Style prefix must stay within 35% soft cap: ${result.stylePrefix.length}", result.stylePrefix.length <= 350)
        assertTrue(result.trimmedStyleTags > 0)
        assertTrue(result.trimmedEnvironmentTags > 0)
        assertFalse(result.bypassedStyleRewrite)

        // All P0 & P1 must survive intact.
        listOf("sfw", "1girl", "2koma", "smiling", "waving hand").forEach {
            assertTrue("Missing P0 tag $it in ${result.prompt}", result.prompt.contains(it))
        }
        listOf("silver hair", "amber eyes", "mole under left eye").forEach {
            assertTrue("Missing P1 DNA tag $it in ${result.prompt}", result.prompt.contains(it))
        }

        // `::...::` weight blocks and brackets must never be sliced mid-block.
        val colonPairs = Regex("::").findAll(result.stylePrefix).count()
        assertEquals("Weight delimiters must stay balanced in ${result.stylePrefix}", 0, colonPairs % 2)
        assertTrue(result.stylePrefix.contains("1.2::artist:alpha_one, artist:beta_two::"))
        assertFalse(result.stylePrefix.contains("artist:kappa_ten"))
    }

    @Test
    fun promptBudgeterPreservesBracketGroupsAndSupportsExactStyleExemption() {
        val exactStyle = (1..12).joinToString(", ") { "(artist_exact_$it, painterly style:1.1)" }
        assertTrue("Test fixture should exceed 350 chars", exactStyle.length > 350)

        val exempted = NovelAiPromptBudgeter.budget(
            PromptBudgetInput(
                p0Core = "sfw, 1girl, hugging",
                p1CharacterDna = "black hair, red eyes",
                p2StylePrefix = exactStyle,
                p3SecondaryEnvironment = "moonlight, balcony, soft shadows",
                maxChars = 1000,
                preserveExactStylePrefix = true
            )
        )

        assertTrue(exempted.bypassedStyleRewrite)
        assertEquals(0, exempted.trimmedStyleTags)
        assertEquals(exactStyle, exempted.stylePrefix)
        assertTrue(exempted.prompt.startsWith(exactStyle))

        val trimmed = NovelAiPromptBudgeter.trimStylePrefix(exactStyle, maxChars = 140)
        val openParens = trimmed.first.count { it == '(' }
        val closeParens = trimmed.first.count { it == ')' }
        assertEquals("Brackets must stay balanced in ${trimmed.first}", openParens, closeParens)
        assertTrue(trimmed.second > 0)
    }

    @Test
    fun characterSlotGuardAlignsDeduplicatesClearsSceneryAndFixesHeadcountConflicts() {
        // 1. Blank slot removal + duplicate key dedup + empty key preserved for passersby.
        val guarded = CharacterSlotGuard.guard(
            positive = "sfw, 1girl, night street",
            characterPrompts = listOf(
                "silver hair, blue eyes, on left",
                "   ",
                "silver hair, duplicate slot, on center",
                "black hair, scarf, girl, on right"
            ),
            characterCenters = listOf("0.1,0.5", "0.3,0.5", "0.5,0.5", "0.9,0.5"),
            characterKeys = listOf("k1", "blank", "K1", ""),
            preferredGenders = listOf("girl", "girl", "girl", "girl")
        )
        assertEquals(2, guarded.characterPrompts.size)
        assertEquals(listOf("0.1,0.5", "0.9,0.5"), guarded.characterCenters)
        assertEquals(listOf("k1", ""), guarded.characterKeys)
        assertEquals(listOf("k1"), guarded.nonBlankCharacterKeys)
        assertEquals(1, guarded.droppedBlankSlots)
        assertEquals(1, guarded.droppedDuplicates)
        assertTrue(guarded.adjustedCountTags)
        assertTrue("Expected 2girls after headcount fix, got: ${guarded.positive}", guarded.positive.contains("2girls"))
        assertFalse(guarded.positive.contains("1girl"))

        // 2. Empty cast (pure scenery) forcibly clears character slots and sets `no humans`.
        val scenery = CharacterSlotGuard.guard(
            positive = "sfw, 1girl, snowy mountain",
            characterPrompts = listOf("orphan character"),
            characterCenters = listOf("0.5,0.5"),
            characterKeys = listOf("k1"),
            castSize = 0
        )
        assertTrue(scenery.characterPrompts.isEmpty())
        assertTrue(scenery.characterCenters.isEmpty())
        assertTrue(scenery.characterKeys.isEmpty())
        assertTrue(scenery.positive.contains("no humans"))
        assertFalse(scenery.positive.contains("1girl"))
    }

    @Test
    fun builtinShotCompilerAppliesFourTierSizePriorityAlignmentAndComicMode() {
        val shotWithSize = BuiltinPlannedShot(size = "1216x832", scene = "city street")
        val shotWithoutSize = BuiltinPlannedShot(size = "", scene = "city street")

        // Priority 1: multi-panel comic canvas overrides explicit shot size & book default.
        assertEquals(
            "1024x1024",
            BuiltinShotCompiler.extractSize(
                shot = shotWithSize,
                defaultSize = "640x960",
                comicPanelMode = ComicPanelMode.FOUR_PANEL,
                bookDefaultSize = "1152x896"
            )
        )
        assertEquals(
            "832x1216",
            BuiltinShotCompiler.extractSize(
                shot = shotWithSize,
                comicPanelMode = ComicPanelMode.TWO_PANEL,
                bookDefaultSize = "1152x896"
            )
        )
        // Priority 2: explicit legal shot size beats book/preset default.
        assertEquals(
            "1216x832",
            BuiltinShotCompiler.extractSize(
                shot = shotWithSize,
                defaultSize = "640x960",
                bookDefaultSize = "1152x896"
            )
        )
        // Priority 3: book/style preset default beats global default.
        assertEquals(
            "1152x896",
            BuiltinShotCompiler.extractSize(
                shot = shotWithoutSize,
                defaultSize = "640x960",
                bookDefaultSize = "1152x896"
            )
        )
        // Priority 4: global fallback.
        assertEquals("832x1216", BuiltinShotCompiler.extractSize(shotWithoutSize))

        // Alignment to multiples of 64 + free tier convergence <= 1,048,576 px.
        val aligned = BuiltinShotCompiler.alignNovelAiSize("850x1200", freeTierOnly = false)
        assertEquals("832x1152", aligned)
        val freeConverted = BuiltinShotCompiler.alignNovelAiSize("2048x2048", freeTierOnly = true)
        val (fw, fh) = freeConverted.split('x').map(String::toInt)
        assertEquals(0, fw % 64)
        assertEquals(0, fh % 64)
        assertTrue("Free tier pixels $fw x $fh must be <= 1,048,576", fw.toLong() * fh <= 1_048_576L)
        assertEquals("1216x832", BuiltinShotCompiler.alignNovelAiSize("1536x1024", freeTierOnly = true))

        // End-to-end compilePrompt integrates budgeter + slot guard dedup.
        val cast = listOf(BuiltinCastMember("k1", "林晚", "silver hair, blue eyes", "white coat"))
        val compiled = BuiltinShotCompiler.compilePrompt(
            shot = BuiltinPlannedShot(
                size = "1536x1024",
                scene = "rainy rooftop",
                interaction = "looking sideways",
                characters = listOf(
                    BuiltinCharacterPlan(name = "林晚", gender = "girl", position = BuiltinCharacterPosition(0.3f, 0.5f)),
                    BuiltinCharacterPlan(name = "林晚", gender = "girl", position = BuiltinCharacterPosition(0.7f, 0.5f))
                )
            ),
            cast = cast,
            comicPanelMode = ComicPanelMode.THREE_PANEL,
            stylePrefix = "1.2::artist:test_one, painterly::",
            freeTierOnly = true
        )
        assertEquals("832x1216", compiled.size)
        assertEquals(1, compiled.characterPrompts.size)
        assertEquals(listOf("k1"), compiled.characterKeys)
        assertTrue(compiled.positive.contains("3koma"))
        assertTrue(compiled.positive.contains("1girl"))
        assertFalse(compiled.positive.contains("2girls"))
    }

    @Test
    fun anchorStoreCachesByFileMetadataEmitsVersionFlowAndClearBookRemovesScopedFilesOnly() {
        val filesDir = File(tempDir, "files")
        val storeFile = File(filesDir, "nai-vision/character-anchors-v1.json")
        val book1AnchorFile = File(filesDir, "illustrations/anchors/1/linwan.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(5, 6, 7))
        }
        val book2AnchorFile = File(filesDir, "illustrations/anchors/2/guchen.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(8, 9, 10))
        }
        val sharedGalleryFile = File(filesDir, "illustrations/gallery_shared.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(11, 12, 13))
        }

        val store = CharacterAnchorStore.forFile(storeFile)
        val initialVersion = store.versionFlow.value

        store.setAnchor(1L, "linwan", book1AnchorFile.absolutePath, "林晚", "card")
        val vAfterSet1 = store.versionFlow.value
        assertTrue(vAfterSet1 > initialVersion)

        store.setAnchor(2L, "guchen", book2AnchorFile.absolutePath, "顾沉", "gallery")
        val vAfterSet2 = store.versionFlow.value
        assertTrue(vAfterSet2 > vAfterSet1)

        val readsBefore = store.diskReadCount
        // Repeated reads without file metadata change must hit the in-memory cache.
        assertEquals(book1AnchorFile.absolutePath, store.anchor(1L, "linwan")?.imagePath)
        assertEquals(book2AnchorFile.absolutePath, store.anchor(2L, "guchen")?.imagePath)
        assertEquals(readsBefore, store.diskReadCount)

        assertTrue(store.clearBook(1L))
        assertTrue(store.versionFlow.value > vAfterSet2)
        assertTrue(store.anchorsForBook(1L).isEmpty())
        assertFalse("Book 1 anchor dir must be deleted", book1AnchorFile.exists())
        assertTrue("Book 2 anchor file must remain", book2AnchorFile.exists())
        assertTrue("Shared gallery file must remain untouched", sharedGalleryFile.exists())
        assertEquals(book2AnchorFile.absolutePath, store.anchor(2L, "guchen")?.imagePath)
        assertFalse(store.clearBook(1L))
    }

    @Test
    fun anchorResolverDownweightsStrengthAndFidelityForNsfwAndWardrobeSwapOnly() {
        val anchorImg = createImage("face_anchor.png")
        val store = CharacterAnchorStore.inMemory()
        store.setAnchor(
            bookId = 21L,
            characterKey = "linwan",
            imagePath = anchorImg.absolutePath,
            characterName = "林晚",
            strength = 0.85f,
            fidelity = 0.95f
        )
        val caps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 1,
            vibe = true,
            exclusiveCharacterAndStyle = true,
            tags = true
        )
        val baseRecipe = ImageRecipe(
            cast = listOf(LookSpec(id = "l1", characterKey = "linwan", name = "林晚")),
            evidence = listOf(ImageGenerationEvidence(ImageEvidenceKind.Passage, "selected-text", "tea room"))
        )

        val standard = CharacterAnchorResolver.applyToReferences(21L, baseRecipe, caps, store)
        assertEquals(0.85f, standard.references.single().strength, 0.001f)
        assertEquals(0.95f, standard.references.single().fidelity, 0.001f)
        assertFalse(standard.isFaceLockOnlyNsfw)
        assertFalse(standard.isFaceLockOnlyWardrobeSwap)

        val wardrobeSwap = CharacterAnchorResolver.applyToReferences(
            bookId = 21L,
            recipe = baseRecipe,
            capabilities = caps,
            store = store,
            wardrobeSwap = true
        )
        assertTrue(wardrobeSwap.isFaceLockOnlyWardrobeSwap)
        assertEquals(CharacterAnchorResolver.FACE_LOCK_MAX_STRENGTH, wardrobeSwap.references.single().strength, 0.001f)
        assertEquals(CharacterAnchorResolver.FACE_LOCK_MAX_FIDELITY, wardrobeSwap.references.single().fidelity, 0.001f)
        assertEquals(
            CharacterAnchorResolver.EVIDENCE_REASON_WARDROBE_SWAP,
            CharacterAnchorResolver.appendEvidence(emptyList(), wardrobeSwap).single().reason
        )

        val nsfw = CharacterAnchorResolver.applyToReferences(
            bookId = 21L,
            recipe = baseRecipe.copy(nsfw = true),
            capabilities = caps,
            store = store
        )
        assertTrue(nsfw.isFaceLockOnlyNsfw)
        assertEquals(CharacterAnchorResolver.FACE_LOCK_MAX_STRENGTH, nsfw.references.single().strength, 0.001f)
        assertEquals(CharacterAnchorResolver.FACE_LOCK_MAX_FIDELITY, nsfw.references.single().fidelity, 0.001f)
        assertEquals(
            CharacterAnchorResolver.EVIDENCE_REASON_NSFW,
            CharacterAnchorResolver.appendEvidence(emptyList(), nsfw).single().reason
        )
    }

    @Test
    fun compileWithCursorForwardsComicPanelModeBookDefaultSizeAndFreeTierOnly() {
        val body = "林晚站在雨夜天台上，回身望向灯火通明的城市。"
        val cast = listOf(BuiltinCastMember("k1", "林晚", "silver hair, blue eyes", "white coat"))
        val shotWithoutSize = BuiltinPlannedShot(
            source = "林晚站在雨夜天台上",
            scene = "rainy rooftop",
            interaction = "looking back",
            size = "",
            characters = listOf(
                BuiltinCharacterPlan(name = "林晚", gender = "girl", position = BuiltinCharacterPosition(0.5f, 0.5f))
            )
        )

        val comicBatch = BuiltinShotCompiler.compileWithCursor(
            body = body,
            chapterIndex = 0,
            readableEnd = body.length,
            shots = listOf(shotWithoutSize),
            cast = cast,
            comicPanelMode = ComicPanelMode.FOUR_PANEL,
            stylePrefix = "artist:test_style",
            bookDefaultSize = "1152x896",
            preserveExactStylePrefix = true,
            promptMaxChars = 1000,
            freeTierOnly = true
        )
        assertEquals(1, comicBatch.shots.size)
        assertEquals("1024x1024", comicBatch.shots.single().size)
        assertTrue(comicBatch.shots.single().positive.contains("4koma"))
        assertTrue(comicBatch.shots.single().positive.startsWith("artist:test_style"))

        val defaultSizeBatch = BuiltinShotCompiler.compileWithCursor(
            body = body,
            chapterIndex = 0,
            readableEnd = body.length,
            shots = listOf(shotWithoutSize),
            cast = cast,
            bookDefaultSize = "1536x1024",
            freeTierOnly = true
        )
        assertEquals("1216x832", defaultSizeBatch.shots.single().size)
        assertFalse(defaultSizeBatch.shots.single().positive.contains("4koma"))

        val viaCompile = BuiltinShotCompiler.compile(
            body = body,
            chapterIndex = 0,
            readableEnd = body.length,
            shots = listOf(shotWithoutSize),
            cast = cast,
            bookDefaultSize = "1152x896",
            freeTierOnly = true
        )
        assertEquals("1152x896", viaCompile.single().size)
    }

    @Test
    fun wardrobeSwapRecipeFlagsAndTriggersAnchorResolverDownweight() {
        val anchorImg = createImage("wardrobe_anchor.png")
        val store = CharacterAnchorStore.inMemory()
        store.setAnchor(
            bookId = 31L,
            characterKey = "linwan",
            imagePath = anchorImg.absolutePath,
            characterName = "林晚",
            strength = 0.88f,
            fidelity = 0.94f
        )
        val caps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 1,
            vibe = true,
            exclusiveCharacterAndStyle = true,
            tags = true
        )
        val original = ImageRecipe(
            cast = listOf(LookSpec(id = "l1", characterKey = "linwan", name = "林晚"))
        )
        assertFalse("Legacy recipe JSON defaults wardrobeSwap to false", ImageRecipeCodec.decode("{}")!!.wardrobeSwap)

        val art = IllustrationEntity(
            id = 99L,
            bookId = 31L,
            chapterIndex = 1,
            sourceText = "茶室午后",
            prompt = "1girl, silver hair, white dress",
            imagePath = anchorImg.absolutePath,
            recipeJson = original.encode(),
            castKeys = """["linwan"]""",
            createdAt = 1L
        )
        val swappedRecipe = WardrobeInlineArtBridge.buildWardrobeSwapRecipe(
            art = art,
            positive = "1girl, silver hair, crimson silk dress"
        )
        assertTrue(swappedRecipe.wardrobeSwap)
        assertTrue(ImageRecipeCodec.decode(swappedRecipe.encode())!!.wardrobeSwap)

        val resolved = CharacterAnchorResolver.applyToReferences(
            bookId = 31L,
            recipe = swappedRecipe,
            capabilities = caps,
            store = store,
            prompt = "1girl, silver hair, crimson silk dress",
            wardrobeSwap = swappedRecipe.wardrobeSwap
        )
        assertTrue(resolved.isFaceLockOnlyWardrobeSwap)
        assertEquals(CharacterAnchorResolver.FACE_LOCK_MAX_STRENGTH, resolved.references.single().strength, 0.001f)
        assertEquals(CharacterAnchorResolver.FACE_LOCK_MAX_FIDELITY, resolved.references.single().fidelity, 0.001f)
        assertEquals(
            CharacterAnchorResolver.EVIDENCE_REASON_WARDROBE_SWAP,
            CharacterAnchorResolver.appendEvidence(emptyList(), resolved).single().reason
        )
    }
}
