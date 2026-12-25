package com.mozhi.reader.ai.media

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CharacterAnchorResolverTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("anchor-resolver-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun createDummyImage(name: String, content: ByteArray = byteArrayOf(1, 2, 3, 4)): File {
        val file = File(tempDir, name)
        file.parentFile?.mkdirs()
        file.writeBytes(content)
        return file
    }

    @Test
    fun setReplaceClearAnchorPersistsAcrossStoreInstances() {
        val storeFile = File(tempDir, "anchors.json")
        val firstImg = createDummyImage("linwan_card.png")
        val secondImg = createDummyImage("linwan_gallery_best.png")
        val store1 = CharacterAnchorStore.forFile(storeFile)

        store1.setAnchor(
            bookId = 7L,
            characterKey = "linwan",
            imagePath = firstImg.absolutePath,
            characterName = "林晚",
            sourceLabel = "card"
        )

        val reloaded1 = CharacterAnchorStore.forFile(storeFile)
        val initial = reloaded1.anchor(7L, "linwan")
        assertNotNull(initial)
        assertEquals(firstImg.absolutePath, initial!!.imagePath)
        assertEquals("林晚", initial.characterName)
        assertEquals("card", initial.sourceLabel)
        assertEquals(setOf("linwan"), reloaded1.charactersUsingImage(7L, firstImg.absolutePath))

        reloaded1.setAnchor(
            bookId = 7L,
            characterKey = "linwan",
            imagePath = secondImg.absolutePath,
            sourceLabel = "gallery"
        )

        val reloaded2 = CharacterAnchorStore.forFile(storeFile)
        val replaced = reloaded2.anchor(7L, "linwan")
        assertNotNull(replaced)
        assertEquals(secondImg.absolutePath, replaced!!.imagePath)
        assertEquals("林晚", replaced.characterName)
        assertEquals("gallery", replaced.sourceLabel)
        assertTrue(reloaded2.charactersUsingImage(7L, firstImg.absolutePath).isEmpty())
        assertEquals(setOf("linwan"), reloaded2.charactersUsingImage(7L, secondImg.absolutePath))

        assertTrue(reloaded2.clearAnchor(7L, "linwan"))
        assertFalse(reloaded2.clearAnchor(7L, "linwan"))

        val reloaded3 = CharacterAnchorStore.forFile(storeFile)
        assertNull(reloaded3.anchor(7L, "linwan"))
        assertTrue(reloaded3.anchorsForBook(7L).isEmpty())
    }

    @Test
    fun corruptedPrimaryFileRecoversFromBackup() {
        val storeFile = File(tempDir, "anchors-recover.json")
        val imgA = createDummyImage("a.png")
        val imgB = createDummyImage("b.png")
        val store = CharacterAnchorStore.forFile(storeFile)

        // First write creates primary; second write rotates first valid state into .bak.
        store.setAnchor(1L, "linwan", imgA.absolutePath, "林晚", "card")
        store.setAnchor(1L, "guchen", imgB.absolutePath, "顾沉", "gallery")

        val backupFile = File(storeFile.parentFile, "${storeFile.name}.bak")
        assertTrue("Expected backup file to exist after second write", backupFile.isFile)

        // Corrupt primary JSON file completely.
        storeFile.writeText("{ broken json !!!")

        val reader = CharacterAnchorStore.forFile(storeFile)
        val recovered = reader.anchorsForBook(1L)
        assertTrue("Expected read to recover from backup", reader.lastReadRecoveredFromBackup)
        assertEquals(imgA.absolutePath, recovered["linwan"]?.imagePath)
    }

    @Test
    fun missingAnchorFileGracefullyFallsBackToDefaultReferences() {
        val anchorImg = createDummyImage("temp_anchor.png")
        val store = CharacterAnchorStore.inMemory()
        store.setAnchor(3L, "linwan", anchorImg.absolutePath, "林晚", "gallery")
        assertTrue(anchorImg.delete())

        val defaultCharRef = ReferenceSpec("lib-default-portrait", ReferenceKind.CHARACTER, "linwan")
        val defaultStyleRef = ReferenceSpec("lib-style-1", ReferenceKind.STYLE)
        val recipe = ImageRecipe(
            cast = listOf(LookSpec(id = "l1", characterKey = "linwan", name = "林晚")),
            references = listOf(defaultCharRef, defaultStyleRef)
        )
        val caps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 1,
            vibe = true,
            exclusiveCharacterAndStyle = true,
            tags = true
        )

        val result = CharacterAnchorResolver.applyToReferences(3L, recipe, caps, store)
        assertFalse(result.hasAppliedAnchor)
        assertTrue(result.fellBackMissing)
        assertNull(result.vibeAnchor)
        assertEquals(listOf(defaultCharRef, defaultStyleRef), result.references)
    }

    @Test
    fun prioritizedAnchorOverridesDefaultCharRefAndDropsExclusiveStyle() {
        val anchorImg = createDummyImage("locked_face.png")
        val store = CharacterAnchorStore.inMemory()
        store.setAnchor(9L, "linwan", anchorImg.absolutePath, "林晚", "gallery", strength = 0.78f, fidelity = 0.92f)

        val recipe = ImageRecipe(
            cast = listOf(LookSpec(id = "l1", characterKey = "linwan", name = "林晚", referenceIds = listOf("old-portrait"))),
            references = listOf(
                ReferenceSpec("old-portrait", ReferenceKind.CHARACTER, "linwan"),
                ReferenceSpec("style-vibe", ReferenceKind.STYLE)
            )
        )
        val v45Caps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 1,
            vibe = true,
            exclusiveCharacterAndStyle = true,
            tags = true
        )

        val result = CharacterAnchorResolver.applyToReferences(9L, recipe, v45Caps, store)
        assertTrue(result.hasAppliedAnchor)
        assertFalse(result.fellBackMissing)
        assertEquals(1, result.references.size)
        val ref = result.references.single()
        assertEquals(CharacterAnchorResolver.anchorAssetId("linwan"), ref.assetId)
        assertEquals(ReferenceKind.CHARACTER, ref.kind)
        assertEquals("linwan", ref.characterKey)
        assertEquals(0.78f, ref.strength, 0.001f)
        assertEquals(0.92f, ref.fidelity, 0.001f)
        assertEquals(anchorImg.absolutePath, result.anchorAssetPaths[ref.assetId])

        val evidence = CharacterAnchorResolver.appendEvidence(emptyList(), result)
        assertEquals(1, evidence.size)
        assertEquals(ImageEvidenceKind.Character, evidence.single().kind)
        assertEquals(CharacterAnchorResolver.EVIDENCE_SOURCE, evidence.single().source)
        assertEquals(CharacterAnchorResolver.EVIDENCE_REASON_STANDARD, evidence.single().reason)
    }

    @Test
    fun vibeOnlyBackendUsesLeadAnchorAsVibeTransferWhenNoOtherRefsPresent() {
        val anchorImg = createDummyImage("v4_vibe_anchor.png")
        val store = CharacterAnchorStore.inMemory()
        store.setAnchor(12L, "linwan", anchorImg.absolutePath, "林晚", "card")

        val recipe = ImageRecipe(
            cast = listOf(LookSpec(id = "l1", characterKey = "linwan", name = "林晚")),
            references = emptyList()
        )
        val v4Caps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 0,
            vibe = true,
            exclusiveCharacterAndStyle = true,
            tags = true
        )

        val result = CharacterAnchorResolver.applyToReferences(12L, recipe, v4Caps, store)
        assertTrue(result.hasAppliedAnchor)
        assertNotNull(result.vibeAnchor)
        assertEquals("linwan", result.vibeAnchor!!.characterKey)
        assertEquals(anchorImg.absolutePath, result.vibeAnchor!!.imagePath)
        assertTrue(result.references.isEmpty())
    }

    @Test
    fun textOnlyRelayBackendLeavesReferencesUntouched() {
        val anchorImg = createDummyImage("relay_anchor.png")
        val store = CharacterAnchorStore.inMemory()
        store.setAnchor(5L, "linwan", anchorImg.absolutePath, "林晚", "gallery")

        val recipe = ImageRecipe(
            cast = listOf(LookSpec(id = "l1", characterKey = "linwan", name = "林晚")),
            references = emptyList()
        )
        val relayCaps = ImageCapabilities(
            maxReferences = 0,
            maxCharacterReferences = 0,
            vibe = false,
            tags = true
        )

        val result = CharacterAnchorResolver.applyToReferences(5L, recipe, relayCaps, store)
        assertFalse(result.hasAppliedAnchor)
        assertNull(result.vibeAnchor)
        assertTrue(result.references.isEmpty())
    }

    @Test
    fun nsfwModeMarksFaceLockOnlyWithoutInjectingAnyEverydayOutfitWords() {
        val anchorImg = createDummyImage("nsfw_face_anchor.png")
        val store = CharacterAnchorStore.inMemory()
        store.setAnchor(15L, "linwan", anchorImg.absolutePath, "林晚", "card")

        val look = LookSpec(
            id = "l1",
            characterKey = "linwan",
            name = "林晚",
            natural = "silver hair, amber eyes, school uniform, white shirt"
        )
        val recipe = ImageRecipe(
            cast = listOf(look),
            nsfw = true,
            evidence = listOf(ImageGenerationEvidence(ImageEvidenceKind.Passage, "selected-text", "intimate bedroom scene"))
        )
        val caps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 1,
            vibe = true,
            exclusiveCharacterAndStyle = true,
            tags = true
        )

        val result = CharacterAnchorResolver.applyToReferences(15L, recipe, caps, store)
        assertTrue(result.hasAppliedAnchor)
        assertTrue(result.isFaceLockOnlyNsfw)

        val evidence = CharacterAnchorResolver.appendEvidence(recipe.evidence, result)
        val anchorEntry = evidence.last()
        assertEquals(CharacterAnchorResolver.EVIDENCE_REASON_NSFW, anchorEntry.reason)
        assertFalse(anchorEntry.value.contains("uniform"))
        assertFalse(anchorEntry.value.contains("shirt"))
        assertFalse(anchorEntry.reason.contains("outfit"))
        assertFalse(anchorEntry.reason.contains("dress"))
    }
}
