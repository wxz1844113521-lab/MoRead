package com.mozhi.reader

import com.mozhi.reader.ai.media.AnchorPortraitFraming
import com.mozhi.reader.ai.media.CharacterAnchorPortraitPrompts
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.feature.characters.AnchorCapabilityAssessment
import com.mozhi.reader.feature.characters.AnchorChannelCapability
import com.mozhi.reader.feature.characters.CharacterAnchorGenerationStorage
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class V142OneTapAnchorPortraitTest {
    private lateinit var tempDir: File
    private lateinit var cacheDir: File
    private lateinit var filesDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("v142-one-tap-anchor-test").toFile()
        cacheDir = File(tempDir, "cache").apply { mkdirs() }
        filesDir = File(tempDir, "files").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun compileBustAndFullBodyUseDefaultSizeAndDistinctFraming() {
        val look = LookSpec(
            id = "look-1",
            characterKey = "linwan",
            name = "林晚",
            tags = "long silver hair, amber eyes, mole under left eye"
        )

        val bust = CharacterAnchorPortraitPrompts.compile(
            look = look,
            framing = AnchorPortraitFraming.BUST_FACE_LOCK,
            gender = CharacterCardMeta.GENDER_FEMALE
        )
        val full = CharacterAnchorPortraitPrompts.compile(
            look = look,
            framing = AnchorPortraitFraming.FULL_BODY_STANDING,
            gender = CharacterCardMeta.GENDER_FEMALE
        )

        assertEquals("832x1216", bust.size)
        assertEquals("832x1216", full.size)
        assertTrue(bust.positive.contains("1girl"))
        assertTrue(bust.positive.contains("upper body"))
        assertTrue(bust.positive.contains("front view"))
        assertTrue(bust.positive.contains("simple background"))
        assertTrue(bust.positive.contains("long silver hair"))
        assertTrue(bust.positive.contains("amber eyes"))
        assertTrue(bust.negative.contains("multiple people"))
        assertTrue(bust.negative.contains("from behind"))

        assertTrue(full.positive.contains("full body"))
        assertTrue(full.positive.contains("standing"))
        assertTrue(full.positive.contains("head to toe"))
        assertTrue(full.negative.contains("cropped legs"))
        assertFalse(bust.usedChineseFallback)
        assertFalse(full.usedChineseFallback)
    }

    @Test
    fun stripStoryNoiseDropsActionsAndCrowdWithoutTouchingPermanentTraits() {
        val raw = "2girls, crowd, running, holding hands, looking back, from above, in rain, " +
            "long silver hair, dark blue eyes, hair ribbon, midnight blue cardigan, scar on cheek, fighting"

        val (cleaned, stripped) = CharacterAnchorPortraitPrompts.stripStoryNoise(raw)

        assertTrue(cleaned.contains("long silver hair"))
        assertTrue(cleaned.contains("dark blue eyes"))
        assertTrue(cleaned.contains("hair ribbon"))
        assertTrue(cleaned.contains("midnight blue cardigan"))
        assertTrue(cleaned.contains("scar on cheek"))

        assertFalse(cleaned.contains("2girls"))
        assertFalse(cleaned.contains("crowd"))
        assertFalse(cleaned.contains("running"))
        assertFalse(cleaned.contains("holding hands"))
        assertFalse(cleaned.contains("looking back"))
        assertFalse(cleaned.contains("from above"))
        assertFalse(cleaned.contains("in rain"))
        assertFalse(cleaned.contains("fighting"))
        assertTrue(stripped.size >= 7)
    }

    @Test
    fun compileFusesActiveStylePresetPrefixAndNegative() {
        val style = StylePreset(
            id = "preset-ink",
            name = "修仙水墨",
            artistTags = "chinese ink wash, shan shui",
            styleTags = "muted ink palette, rice paper texture",
            negativeTags = "neon, photorealistic"
        )
        val look = LookSpec(
            id = "look-2",
            characterKey = "guchen",
            name = "顾沉",
            tags = "short black hair, cold grey eyes"
        )

        val compiled = CharacterAnchorPortraitPrompts.compile(
            look = look,
            framing = AnchorPortraitFraming.BUST_FACE_LOCK,
            stylePreset = style,
            gender = CharacterCardMeta.GENDER_MALE
        )

        assertTrue(compiled.positive.startsWith("chinese ink wash, shan shui, muted ink palette, rice paper texture"))
        assertTrue(compiled.positive.contains("1boy"))
        assertTrue(compiled.positive.contains("short black hair"))
        assertTrue(compiled.negative.contains("neon"))
        assertTrue(compiled.negative.contains("photorealistic"))
    }

    @Test
    fun compileWithTranslatorTranslatesChineseOnlyLookAndFallsBackGracefully() = runBlocking {
        val chineseLook = LookSpec(
            id = "look-zh",
            characterKey = "suxue",
            name = "苏雪",
            natural = "银白长发，琥珀色眼眸，左耳一枚细银环，正在雨中奔跑回头",
            tags = ""
        )
        var calls = 0
        val translated = CharacterAnchorPortraitPrompts.compileWithTranslator(
            look = chineseLook,
            framing = AnchorPortraitFraming.BUST_FACE_LOCK,
            gender = CharacterCardMeta.GENDER_FEMALE
        ) {
            calls++
            "long silver hair, amber eyes, silver earring, running, looking back"
        }
        assertEquals(1, calls)
        assertFalse(translated.usedChineseFallback)
        assertTrue(translated.positive.contains("long silver hair"))
        assertTrue(translated.positive.contains("amber eyes"))
        assertFalse(translated.positive.contains("looking back"))
        assertFalse(translated.positive.contains("running"))

        val fallback = CharacterAnchorPortraitPrompts.compileWithTranslator(
            look = chineseLook,
            framing = AnchorPortraitFraming.BUST_FACE_LOCK
        ) { "" }
        assertTrue(fallback.usedChineseFallback)
        assertTrue(fallback.positive.contains("银白长发"))
        assertFalse(fallback.positive.contains("奔跑"))
        assertFalse(fallback.positive.contains("回头"))
    }

    @Test
    fun evaluatesThreeStateChannelCapabilityAndStyleYieldFlag() {
        val nativeCaps = ImageCapabilities(
            maxReferences = 3,
            maxCharacterReferences = 1,
            vibe = true,
            exclusiveCharacterAndStyle = true
        )
        val nativeNoStyle = AnchorCapabilityAssessment.evaluate(nativeCaps, "NovelAI 4.5", hasStyleReference = false)
        assertEquals(AnchorChannelCapability.NATIVE_FACE_LOCK, nativeNoStyle.capability)
        assertFalse(nativeNoStyle.styleRefWillYield)

        val nativeWithStyle = AnchorCapabilityAssessment.evaluate(nativeCaps, "NovelAI 4.5", hasStyleReference = true)
        assertEquals(AnchorChannelCapability.NATIVE_FACE_LOCK, nativeWithStyle.capability)
        assertTrue(nativeWithStyle.styleRefWillYield)

        val vibeCaps = ImageCapabilities(maxReferences = 3, maxCharacterReferences = 0, vibe = true)
        val vibe = AnchorCapabilityAssessment.evaluate(vibeCaps, "NovelAI 4.0", hasStyleReference = true)
        assertEquals(AnchorChannelCapability.VIBE_FALLBACK, vibe.capability)
        assertFalse(vibe.styleRefWillYield)

        val relayCaps = ImageCapabilities(maxReferences = 0, maxCharacterReferences = 0, vibe = false)
        val relay = AnchorCapabilityAssessment.evaluate(relayCaps, "OpenAI Relay", hasStyleReference = true)
        assertEquals(AnchorChannelCapability.AVATAR_ONLY, relay.capability)
        assertFalse(relay.styleRefWillYield)
    }

    @Test
    fun candidateTempDirCleanupAndFormalAnchorCommitWorkAtomically() {
        val sessionId = "session-abc-123"
        val cand0 = CharacterAnchorGenerationStorage.writeCandidateBytes(cacheDir, sessionId, 0, byteArrayOf(1, 2, 3, 4))
        val cand1 = CharacterAnchorGenerationStorage.writeCandidateBytes(cacheDir, sessionId, 1, byteArrayOf(5, 6, 7, 8, 9))
        val sessionDir = CharacterAnchorGenerationStorage.candidateSessionDir(cacheDir, sessionId)
        assertTrue(sessionDir.startsWith(File(cacheDir, "anchor-candidates")))
        assertTrue(cand0.isFile && cand1.isFile)

        // Cancel/cleanup removes temp session directory completely.
        assertTrue(CharacterAnchorGenerationStorage.cleanupSessionDir(cacheDir, sessionId))
        assertFalse(sessionDir.exists())

        // Recreate candidates and commit candidate 1 as formal anchor.
        val commitSession = "session-commit-456"
        val c0 = CharacterAnchorGenerationStorage.writeCandidateBytes(cacheDir, commitSession, 0, byteArrayOf(10, 11))
        val c1 = CharacterAnchorGenerationStorage.writeCandidateBytes(cacheDir, commitSession, 1, byteArrayOf(21, 22, 23, 24))
        val store = CharacterAnchorStore.forFile(File(filesDir, "anchors.json"))

        val result = CharacterAnchorGenerationStorage.commitSelectedAnchor(
            cacheDir = cacheDir,
            filesDir = filesDir,
            sessionId = commitSession,
            bookId = 42L,
            characterKey = "lin wan/../evil",
            characterName = "林晚",
            selectedFile = c1,
            anchorStore = store
        )

        assertTrue(result.isSuccess)
        val formal = result.getOrThrow()
        assertEquals(
            File(filesDir, "illustrations/anchors/42/${CharacterAnchorGenerationStorage.safeCharacterKey("lin wan/../evil")}.png").canonicalPath,
            formal.canonicalPath
        )
        assertTrue(formal.isFile)
        assertEquals(4L, formal.length())
        assertFalse(c0.exists())
        assertFalse(c1.exists())
        assertFalse(CharacterAnchorGenerationStorage.candidateSessionDir(cacheDir, commitSession).exists())

        val stored = store.anchor(42L, "lin wan/../evil")
        assertNotNull(stored)
        assertEquals(formal.absolutePath, stored!!.imagePath)
        assertEquals("林晚", stored.characterName)
        assertEquals(CharacterAnchorGenerationStorage.SOURCE_LABEL_ONE_TAP, stored.sourceLabel)
    }

    @Test
    fun safeCharacterKeySanitizesUnsafeAndUnicodeInputs() {
        assertEquals("linwan", CharacterAnchorGenerationStorage.safeCharacterKey("linwan"))
        val sanitized = CharacterAnchorGenerationStorage.safeCharacterKey("../a/b c")
        assertFalse(sanitized.contains('/'))
        assertFalse(sanitized.contains(".."))
        assertFalse(sanitized.contains(' '))
        val cjkFallback = CharacterAnchorGenerationStorage.safeCharacterKey("林晚")
        assertTrue(cjkFallback.startsWith("char_"))
    }

    @Test
    fun candidateGenerationRetainsSuccessfulCandidateOnPartialFailureAndRethrowsCancellation() = runBlocking {
        // Concurrent: index 0 succeeds, index 1 fails -> keeps candidate 0.
        val (parallelOk, parallelErr) = CharacterAnchorGenerationStorage.runCandidatesWithPartialSuccess(
            count = 2,
            useSerial = false
        ) { idx ->
            if (idx == 1) throw IllegalStateException("network timeout")
            "candidate-$idx"
        }
        assertEquals(listOf("candidate-0"), parallelOk)
        assertEquals("network timeout", parallelErr?.message)

        // Serial: index 0 succeeds, index 1 fails -> keeps candidate 0.
        val (serialOk, serialErr) = CharacterAnchorGenerationStorage.runCandidatesWithPartialSuccess(
            count = 2,
            useSerial = true
        ) { idx ->
            if (idx == 1) throw RuntimeException("server 502")
            "candidate-$idx"
        }
        assertEquals(listOf("candidate-0"), serialOk)
        assertEquals("server 502", serialErr?.message)

        // All failed -> empty list with captured failure.
        val (noneOk, allErr) = CharacterAnchorGenerationStorage.runCandidatesWithPartialSuccess(
            count = 2,
            useSerial = false
        ) { idx -> throw IllegalStateException("fail-$idx") }
        assertTrue(noneOk.isEmpty())
        assertNotNull(allErr)

        // Cancellation must propagate instead of being swallowed by partial-success handling.
        var cancelledPropagated = false
        try {
            CharacterAnchorGenerationStorage.runCandidatesWithPartialSuccess(
                count = 2,
                useSerial = false
            ) { idx ->
                if (idx == 0) throw CancellationException("user cancelled")
                "candidate-1"
            }
        } catch (_: CancellationException) {
            cancelledPropagated = true
        }
        assertTrue(cancelledPropagated)
    }
}
