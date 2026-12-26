package com.mozhi.reader.feature.reader

import android.content.Context
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.SlotCenter
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.vision.InlineArtTweakKind
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPresetStore
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.composeStyleNegative
import com.mozhi.reader.core.illustration.vision.composeStylePrompt
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImagePurpose
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderArtQuickPickersLogicTest {
    @get:Rule val tempDir = TemporaryFolder()

    private val media = mockk<AiMediaGenerationService>()
    private val illustrations = mockk<IllustrationRepository>()
    private val settingsStore = mockk<ImageApiSettingsStore>()
    private val composer = mockk<ImagePromptComposer>()

    private val v5 = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI,
        baseUrl = "https://example.test",
        model = "nai-diffusion-5-full",
        size = "1024x1024"
    )

    @Test
    fun tweakPresetStorePersistsIsolatesValidatesAndDeletesCustomOnly() {
        val file = File(tempDir.newFolder("tweak-store"), "inline-art-tweak-presets-v1.json")
        val storeA = InlineArtTweakPresetStore.forFile(file)
        assertTrue(storeA.loadAll().isEmpty())

        var blankRejected = false
        try {
            storeA.addCustom(InlineArtTweakKind.COMPOSITION, "   ", "low angle")
        } catch (_: IllegalArgumentException) {
            blankRejected = true
        }
        assertTrue(blankRejected)

        val comp = storeA.addCustom(InlineArtTweakKind.COMPOSITION, "  低角度仰拍  ", "  极低角度广角仰拍，增强压迫感  ")
        val exprFallback = storeA.addCustom(InlineArtTweakKind.EXPRESSION, "  冷笑挑眉  ", "   ")

        assertEquals("低角度仰拍", comp.name)
        assertEquals("极低角度广角仰拍，增强压迫感", comp.instruction)
        assertFalse(comp.builtIn)
        assertEquals("冷笑挑眉", exprFallback.name)
        assertEquals("冷笑挑眉", exprFallback.instruction)

        // Category isolation and cross-instance persistence
        val storeB = InlineArtTweakPresetStore.forFile(file)
        assertEquals(listOf(comp.id), storeB.customPresets(InlineArtTweakKind.COMPOSITION).map { it.id })
        assertEquals(listOf(exprFallback.id), storeB.customPresets(InlineArtTweakKind.EXPRESSION).map { it.id })
        assertEquals(2, storeB.loadAll().size)

        // Deleting custom item succeeds; unknown id fails
        assertTrue(storeB.deleteCustom(comp.id))
        assertFalse(storeB.deleteCustom("non-existent-id"))
        val storeC = InlineArtTweakPresetStore.forFile(file)
        assertTrue(storeC.customPresets(InlineArtTweakKind.COMPOSITION).isEmpty())
        assertEquals(listOf(exprFallback.id), storeC.customPresets(InlineArtTweakKind.EXPRESSION).map { it.id })

        // Built-in entries persisted in JSON cannot be removed via deleteCustom
        file.writeText(
            """
            {
              "schemaVersion": 1,
              "presets": [
                {
                  "id": "builtin-close-up",
                  "kind": "COMPOSITION",
                  "name": "特写",
                  "instruction": "close-up shot",
                  "builtIn": true,
                  "updatedAt": 1
                }
              ]
            }
            """.trimIndent()
        )
        assertFalse(storeC.deleteCustom("builtin-close-up"))
        assertEquals(1, storeC.loadAll().size)
        assertTrue(storeC.customPresets(InlineArtTweakKind.COMPOSITION).isEmpty())
    }

    @Test
    fun performStylePresetSwapSwitchesPresetRebuildsStyleAndKeepsCharacterRefs() = runTest {
        coEvery { settingsStore.current() } returns v5
        val targetPreset = StylePreset(
            id = "custom-oil-01",
            name = "复古厚涂油画",
            artistTags = "classical oil painting, impasto",
            styleTags = "dramatic chiaroscuro, warm gallery light",
            negativeTags = "anime, flat color, watermark",
            boundSteps = 26,
            boundScale = 6.5f,
            boundSampler = "k_dpmpp_2m",
            boundSize = "1216x832"
        )
        val art = richIllustrationArt()
        val candidate = candidateArt(id = 99L)
        val capturedPrompts = mutableListOf<String>()
        val capturedRecipes = mutableListOf<ImageRecipe>()

        // Simulate LLM returning revised scene prompt that omitted one target style tag
        coEvery { composer.revise(art.prompt, any(), planSettings = v5, preferUncensored = true) } returns
            "1girl, silver hair, red eyes, snow night, impasto"
        coEvery {
            media.generateIllustration(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        } coAnswers {
            capturedPrompts += arg<String>(4)
            arg<ImageRecipe?>(10)?.let { capturedRecipes += it }
            candidate
        }
        coEvery { illustrations.keepStudioCandidate(candidate, any(), any()) } returns candidate

        var switchedCalls = 0
        controller(backgroundScope).performStylePresetSwap(
            bookId = 7L,
            art = art,
            preset = targetPreset,
            onSwitchPreset = { switchedCalls++ }
        )

        assertEquals(1, switchedCalls)
        assertEquals(1, capturedRecipes.size)
        val prompt = capturedPrompts.single()
        val recipe = capturedRecipes.single()
        val expectedStylePrompt = composeStylePrompt(targetPreset)
        val expectedStyleNegative = composeStyleNegative(targetPreset)

        assertTrue(prompt.contains("classical oil painting"))
        assertTrue(prompt.contains("dramatic chiaroscuro"))
        assertEquals(prompt, recipe.promptOverride)

        // Style spec switched cleanly to target preset and old style refs / channel bindings cleared
        assertEquals(targetPreset.id, recipe.style.presetId)
        assertEquals(expectedStylePrompt, recipe.style.tags)
        assertEquals(expectedStylePrompt, recipe.style.natural)
        assertTrue(recipe.style.negative.contains(expectedStyleNegative))
        assertTrue(recipe.style.negative.contains("bad hands"))
        assertEquals("", recipe.style.fixedPositive)
        assertTrue(recipe.style.referenceIds.isEmpty())
        assertNull(recipe.generationChannelPresetId)
        assertFalse(recipe.generationChannelBound)
        assertEquals("", recipe.generationChannelConfigHash)
        assertEquals("1216x832", recipe.size)
        assertNotNull(recipe.generation)
        assertEquals(26, recipe.generation?.steps)
        assertEquals(6.5f, recipe.generation?.scale)
        assertEquals("k_dpmpp_2m", recipe.generation?.sampler)
        assertTrue(recipe.exactRequest)
        assertNull(recipe.seed)
        assertFalse(recipe.seedIsAutomatic)
        assertFalse(recipe.automaticRouting)

        // STYLE reference dropped, CHARACTER reference & permanent character traits strictly preserved
        assertEquals(listOf("char-ref-1"), recipe.references.map { it.assetId })
        assertTrue(recipe.references.all { it.kind == ReferenceKind.CHARACTER })
        assertEquals(mapOf("char-ref-1" to "v-char-1"), recipe.referenceVersions)
        assertEquals(listOf("lin"), recipe.cast.map { it.characterKey })
        assertEquals(listOf("1girl, silver hair, red eyes"), recipe.frozenCharacterPrompts)
        assertEquals(listOf(listOf(SlotCenter(0.35f, 0.5f))), recipe.characterCenters)
        assertEquals(listOf("mutated face"), recipe.characterNegativePrompts)

        coVerify(exactly = 1) {
            illustrations.keepStudioCandidate(candidate, discardSourceAfterSave = true, replace = art)
        }
    }

    @Test
    fun performLockedPartialTweakLocksStyleCastAndAllRefsForCompositionAndExpression() = runTest {
        coEvery { settingsStore.current() } returns v5
        val art = richIllustrationArt()
        val candidate = candidateArt(id = 100L)
        val capturedRecipes = mutableListOf<ImageRecipe>()

        val compInstr = ReaderInlineArtPrompts.buildLockedPartialTweakInstruction(
            InlineArtTweakKind.COMPOSITION, "仰拍", "低角度仰拍全身构图"
        )
        val exprInstr = ReaderInlineArtPrompts.buildLockedPartialTweakInstruction(
            InlineArtTweakKind.EXPRESSION, "微笑", "眉眼柔和带淡淡笑意"
        )
        assertFalse(ReaderInlineArtPrompts.isStyleChangeInstruction(compInstr))
        assertFalse(ReaderInlineArtPrompts.isStyleChangeInstruction(exprInstr))

        coEvery { composer.revise(art.prompt, any(), planSettings = v5, preferUncensored = true) } returnsMany listOf(
            "1girl, silver hair, low angle view, snow",
            "1girl, silver hair, gentle smile, snow"
        )
        coEvery {
            media.generateIllustration(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        } coAnswers {
            arg<ImageRecipe?>(10)?.let { capturedRecipes += it }
            candidate
        }
        coEvery { illustrations.keepStudioCandidate(candidate, any(), any()) } returns candidate

        val ctrl = controller(backgroundScope)
        ctrl.performLockedPartialTweak(7L, art, InlineArtTweakKind.COMPOSITION, "仰拍", "低角度仰拍全身构图")
        ctrl.performLockedPartialTweak(7L, art, InlineArtTweakKind.EXPRESSION, "微笑", "眉眼柔和带淡淡笑意")

        assertEquals(2, capturedRecipes.size)
        for (recipe in capturedRecipes) {
            assertEquals("builtin-ink-xianxia", recipe.style.presetId)
            assertEquals("masterpiece, ink wash", recipe.style.fixedPositive)
            assertEquals(listOf("style-ref-1"), recipe.style.referenceIds)
            assertEquals("nai-v5-lane", recipe.generationChannelPresetId)
            assertTrue(recipe.generationChannelBound)
            assertEquals("cfg-hash-01", recipe.generationChannelConfigHash)
            assertEquals(listOf("lin"), recipe.cast.map { it.characterKey })
            assertEquals(listOf("1girl, silver hair, red eyes"), recipe.frozenCharacterPrompts)
            assertEquals(listOf(listOf(SlotCenter(0.35f, 0.5f))), recipe.characterCenters)
            assertEquals(listOf("mutated face"), recipe.characterNegativePrompts)
            assertEquals(listOf("char-ref-1", "style-ref-1"), recipe.references.map { it.assetId })
            assertEquals(
                mapOf("char-ref-1" to "v-char-1", "style-ref-1" to "v-style-1"),
                recipe.referenceVersions
            )
        }

        coVerify(exactly = 2) {
            illustrations.keepStudioCandidate(candidate, discardSourceAfterSave = true, replace = art)
        }
    }

    private fun controller(scope: CoroutineScope) = ReaderInlineArtController(
        context = mockk<Context>(relaxed = true),
        media = media,
        illustrations = illustrations,
        settingsStore = settingsStore,
        promptComposer = composer,
        scope = scope
    )

    private fun richIllustrationArt(): IllustrationEntity {
        val recipe = ImageRecipe(
            style = StyleSpec(
                presetId = "builtin-ink-xianxia",
                natural = "chinese ink wash painting",
                tags = "chinese ink wash painting, shan shui",
                negative = "bad hands, lowres",
                fixedPositive = "masterpiece, ink wash",
                referenceIds = listOf("style-ref-1")
            ),
            purpose = ImagePurpose.INLINE,
            cast = listOf(LookSpec(id = "look-1", characterKey = "lin", name = "林雪", tags = "silver hair, red eyes")),
            references = listOf(
                ReferenceSpec(assetId = "char-ref-1", kind = ReferenceKind.CHARACTER, characterKey = "lin"),
                ReferenceSpec(assetId = "style-ref-1", kind = ReferenceKind.STYLE)
            ),
            referenceVersions = mapOf("char-ref-1" to "v-char-1", "style-ref-1" to "v-style-1"),
            generationChannelPresetId = "nai-v5-lane",
            generationChannelBound = true,
            generationChannelConfigHash = "cfg-hash-01",
            frozenCharacterPrompts = listOf("1girl, silver hair, red eyes"),
            characterCenters = listOf(listOf(SlotCenter(0.35f, 0.5f))),
            characterNegativePrompts = listOf("mutated face")
        )
        return IllustrationEntity(
            id = 11L,
            bookId = 7L,
            chapterIndex = 2,
            charOffset = 48,
            textAnchorJson = "anchor-11",
            sourceText = "雪夜长廊下，林雪静静回眸。",
            imagePath = "old-11.png",
            prompt = "chinese ink wash painting, 1girl, silver hair, red eyes, snow night",
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), recipe),
            createdAt = 100L
        )
    }

    private fun candidateArt(id: Long) = IllustrationEntity(
        id = id,
        bookId = 7L,
        chapterIndex = 2,
        charOffset = 48,
        textAnchorJson = "anchor-11",
        sourceText = "雪夜长廊下，林雪静静回眸。",
        imagePath = "new-$id.png",
        prompt = "updated",
        recipeJson = "{}",
        createdAt = 200L
    )
}
