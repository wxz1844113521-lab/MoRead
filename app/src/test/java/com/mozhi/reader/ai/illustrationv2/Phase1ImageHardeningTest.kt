package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.NovelAiImageClient
import com.mozhi.reader.ai.media.ActiveKeyPoolLease
import com.mozhi.reader.ai.media.CharacterAnchorResolver
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.ai.media.CharacterAnchorV2Support
import com.mozhi.reader.ai.media.IllustrationQueueGuardStore
import com.mozhi.reader.ai.media.ImageBatchErrorKind
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageDispatchExecutor
import com.mozhi.reader.ai.media.ImageKeyPoolCoordinator
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.core.backup.BackupArchiveManager
import com.mozhi.reader.core.backup.BackupMode
import com.mozhi.reader.core.illustrationv2.host.BuiltinCharacterDnaSupport
import com.mozhi.reader.core.illustrationv2.host.ChapterWardrobeAndDnaSupport
import com.mozhi.reader.core.illustrationv2.host.HostCharacter
import com.mozhi.reader.core.illustrationv2.host.HostOutfit
import com.mozhi.reader.core.illustrationv2.host.StDirectorHostSupport
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageMetadataWriter
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.security.ImageApiKeyPoolStore
import com.mozhi.reader.feature.illustrationautomation.shouldRetryAutomationFailure
import com.mozhi.reader.feature.settings.PersonalConfigPack
import com.mozhi.reader.feature.settings.PersonalConfigPackCodec
import com.mozhi.reader.feature.settings.PersonalImagePresetEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Phase1ImageHardeningTest {
    @get:Rule val temp = TemporaryFolder()

    // --- Block 1.1: V2 Character Anchor Face-Locking ---

    @Test fun anchorPathValidationAndExactRequestResolutionPreserveAnchorRefs() {
        val root = temp.newFolder("anchors")
        val bookDir = File(root, "42").apply { mkdirs() }
        val img = File(bookDir, "lin.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val store = CharacterAnchorStore.forFile(File(temp.root, "character-anchors-v1.json"), root)
        store.setAnchor(42L, "lin_wan", img.absolutePath, "林晚")

        assertNull(CharacterAnchorV2Support.characterKeyFromAssetId("anchor://../secret"))
        assertNull(CharacterAnchorV2Support.characterKeyFromAssetId("anchor://a/b"))
        assertEquals("lin_wan", CharacterAnchorV2Support.characterKeyFromAssetId("anchor://lin_wan"))
        assertNotNull(CharacterAnchorV2Support.resolveAnchorFile("anchor://lin_wan", 42L, store, root))

        val look = LookSpec(id = "look1", characterKey = "lin_wan", name = "林晚", tags = "silver hair", referenceIds = listOf("lib-old"))
        val style = StyleSpec(referenceIds = listOf("style-1"))
        val caps = ImageCapabilities(tags = true, maxReferences = 4, maxCharacterReferences = 1, vibe = true, exclusiveCharacterAndStyle = true)
        val initial = ImageRecipe(style = style, cast = listOf(look), references = listOf(ReferenceSpec("style-1", ReferenceKind.STYLE)))
        val planned = CharacterAnchorV2Support.planV2AnchorReferences(42L, initial, caps, store)
        assertEquals(listOf("anchor://lin_wan"), planned.references.map { it.assetId })

        val pinnedRecipe = initial.copy(references = planned.references)
        val versions = CharacterAnchorV2Support.computeReferenceVersions(pinnedRecipe, 42L, emptyMap(), store)
        val inputRecipe = pinnedRecipe.copy(referenceVersions = versions)
        assertTrue(CharacterAnchorV2Support.hasValidInputReferences(inputRecipe))

        // After director clears cast = emptyList() and marks exactRequest = true, anchor path must still resolve.
        val frozen = inputRecipe.copy(cast = emptyList(), exactRequest = true)
        val exactRes = CharacterAnchorV2Support.resolveForExactRequest(42L, frozen, caps, store)
        assertEquals(frozen.references, exactRes.references)
        assertEquals(img.absolutePath, exactRes.anchorAssetPaths["anchor://lin_wan"])
    }

    // --- Block 1.2: Timeout Non-Retry, Queue Guard & Key-Pool Lease ---

    @Test fun timeoutsAnd504NeverRetryOrFailoverAcrossLayers() {
        val timeouts = listOf(
            AiClientException.Timeout(),
            SocketTimeoutException("read timed out"),
            TimeoutException("timed out"),
            RuntimeException("wrapped", SocketTimeoutException("nested"))
        )
        timeouts.forEach { err ->
            assertFalse("shot retry: ${err.javaClass.simpleName}", shouldRetryTransientShotError(err))
            assertFalse("worker retry: ${err.javaClass.simpleName}", shouldRetryAutomationFailure(err, 0))
            assertFalse("scheme failover: ${err.javaClass.simpleName}", ImageDispatchExecutor.isSchemeFailoverError(err))
        }
        assertFalse(shouldRetryTransientShotError(AiClientException.Http(504, "gateway timeout")))
        assertFalse(shouldRetryAutomationFailure(AiClientException.Http(504, "gateway timeout"), 0))
        assertFalse(ImageDispatchExecutor.isSchemeFailoverError(AiClientException.Http(504, "gateway timeout")))
        assertTrue(shouldRetryTransientShotError(AiClientException.Http(503, "unavailable")))
        assertTrue(shouldRetryAutomationFailure(AiClientException.Http(503, "unavailable"), 0))
    }

    @Test fun queueGuardClassifies402AndInvalidKeyWithoutTrippingOnCharWord() {
        assertEquals(ImageBatchErrorKind.BUDGET_EXCEEDED, IllustrationQueueGuardStore.classifyError(AiClientException.Http(402, "payment required")))
        assertEquals(ImageBatchErrorKind.AUTH, IllustrationQueueGuardStore.classifyError(AiClientException.InvalidKey(401)))
        assertEquals(ImageBatchErrorKind.BUDGET_EXCEEDED, IllustrationQueueGuardStore.classifyError(IllegalStateException("余额不足")))
        assertEquals(ImageBatchErrorKind.NETWORK_OR_SERVER, IllustrationQueueGuardStore.classifyError(IllegalArgumentException("提示词超过 1000 字符")))
    }

    @Test fun keyPoolCoordinatorPublishesActiveLeaseInCoroutineContext() = runBlocking {
        val coordinator = ImageKeyPoolCoordinator(sleeper = {})
        var seenLease: ActiveKeyPoolLease? = null
        coordinator.executeWithKeyPool(
            poolKey = "pool-a",
            keys = listOf("k1"),
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://image.novelai.net",
            model = "nai-diffusion-4-5-full"
        ) { _, _, _, _ ->
            seenLease = currentCoroutineContext()[ActiveKeyPoolLease]
        }
        assertNotNull(seenLease)
        assertEquals("pool-a", seenLease?.poolKey)
    }

    // --- Block 1.3: Backup Dirs, #pool Sanitize/Clear, Same-Origin Guard, EXIF/WebP ---

    @Test fun fullBackupIncludesSixAiDirsWhileLightweightExcludesThem() {
        val aiDirs = listOf("nai-vision", "nai-lorebook", "nai-director", "nai-analysis", "stage-director", "theater-takes")
        val full = BackupArchiveManager.directoriesFor(BackupMode.FULL)
        val lite = BackupArchiveManager.directoriesFor(BackupMode.LIGHTWEIGHT)
        aiDirs.forEach { dir ->
            assertTrue("FULL missing $dir", dir in full)
            assertFalse("LIGHTWEIGHT must exclude $dir", dir in lite)
        }
    }

    @Test fun configPackStripsPixivPoolKeysAndKeyPoolClearRemovesPrimaryAndPool() {
        val pixivProviderPool = ImageApiKeyPoolStore.poolAlias(ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.PIXIV))
        val pixivPresetPool = ImageApiKeyPoolStore.poolAlias(ImageApiSettingsStore.presetApiKeyAlias("px-1"))
        val naiPresetPool = ImageApiKeyPoolStore.poolAlias(ImageApiSettingsStore.presetApiKeyAlias("nai-1"))
        val pack = PersonalConfigPack(
            exportedAt = 1L,
            includesSecrets = true,
            imagePresets = listOf(
                PersonalImagePresetEntry("px-1", "Pixiv", ImageApiProvider.PIXIV, ImageProviderProfile()),
                PersonalImagePresetEntry("nai-1", "NAI", ImageApiProvider.NOVELAI, ImageProviderProfile())
            ),
            apiSecrets = mapOf(
                pixivProviderPool to "secret-pixiv-provider-pool",
                pixivPresetPool to "secret-pixiv-preset-pool",
                naiPresetPool to "[\"k1\",\"k2\"]"
            )
        )
        val sanitized = PersonalConfigPackCodec.sanitize(pack, includeSecrets = true)
        assertEquals(setOf(naiPresetPool), sanitized.apiSecrets?.keys)

        val mem = mutableMapOf<String, String>()
        val poolStore = ImageApiKeyPoolStore(mem::get, { k, v -> mem[k] = v }, mem::remove)
        poolStore.saveKeys("preset_nai", listOf("k1", "k2"))
        assertTrue(mem.containsKey("preset_nai") && mem.containsKey("preset_nai#pool"))
        poolStore.clearPool("preset_nai")
        assertTrue(mem.isEmpty())
    }

    @Test fun novelAiSameOriginGuardProtectsBearerOnCrossOriginUrls() {
        val client = NovelAiImageClient(
            baseUrl = "https://relay.example.com/v1",
            apiKey = "sk-secret",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = OkHttpClient()
        )
        assertTrue(client.isSameOriginAsEndpoint("https://relay.example.com/img/1.png", "https://relay.example.com/v1/images/generations"))
        assertFalse(client.isSameOriginAsEndpoint("https://cdn.other-host.com/img/1.png", "https://relay.example.com/v1/images/generations"))
        assertFalse(client.isSameOriginAsEndpoint("http://relay.example.com/img/1.png", "https://relay.example.com/v1/images/generations"))
    }

    @Test fun webpMetadataWriterUsesLittleEndianRiffTiffUtf16LeAndSynthesizesVp8x() {
        val vp8 = buildMinimalVp8Webp(width = 640, height = 480)
        val comment = "1girl, 红裙\nSteps: 28"
        val written = ImageMetadataWriter.write(vp8, comment)
        assertEquals(written.size - 8, readU32LE(written, 4))
        assertEquals("VP8X", String(written, 12, 4, Charsets.US_ASCII))
        assertEquals(10, readU32LE(written, 16))
        assertTrue((written[20].toInt() and 0x08) != 0)
        assertEquals(639, readU24LE(written, 24))
        assertEquals(479, readU24LE(written, 27))

        val exifStart = findRiffPayload(written, "EXIF")
        assertNotNull(exifStart)
        val s = exifStart!!
        assertEquals("II", String(written, s, 2, Charsets.US_ASCII))
        assertEquals(42, readU16LE(written, s + 2))
        assertEquals(8, readU32LE(written, s + 4))
        val userCommentLen = readU32LE(written, s + 32)
        val userCommentOff = readU32LE(written, s + 36)
        val ucBytes = written.copyOfRange(s + userCommentOff, s + userCommentOff + userCommentLen)
        assertEquals("UNICODE\u0000", String(ucBytes, 0, 8, Charsets.US_ASCII))
        assertEquals(comment, String(ucBytes, 8, ucBytes.size - 8, Charsets.UTF_16LE))

        // VP8L with alpha bit set
        val vp8l = buildMinimalVp8lWebp(width = 320, height = 240, hasAlpha = true)
        val writtenL = ImageMetadataWriter.write(vp8l, "solo")
        assertEquals("VP8X", String(writtenL, 12, 4, Charsets.US_ASCII))
        assertEquals(0x18, writtenL[20].toInt() and 0x18)
        assertEquals(319, readU24LE(writtenL, 24))
        assertEquals(239, readU24LE(writtenL, 27))

        // Truncated WebP returns untouched bytes
        val broken = byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(), 8, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(), 'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), ' '.code.toByte(), 2, 0, 0, 0, 0, 0)
        assertArrayEquals(broken, ImageMetadataWriter.write(broken, "solo"))
    }

    // --- Block 1.4: Chinese Outfit/DNA Split & Cache Persistence ---

    @Test fun mixedChineseOutfitKeepsEnglishPositiveAndPreResolvedDnaExpandsDollarMarkers() {
        val outfit = HostOutfit(
            id = "o-uniform",
            name = "校服",
            detail = "夏季海军蓝水手服, sailor uniform, pleated skirt",
            positive = "sailor uniform, pleated skirt",
            description = "夏季海军蓝水手服"
        )
        assertEquals("sailor uniform, pleated skirt", ChapterWardrobeAndDnaSupport.resolveOutfitEnglishPrompt(outfit, multilingual = false))
        assertEquals(outfit.detail, ChapterWardrobeAndDnaSupport.resolveOutfitEnglishPrompt(outfit, multilingual = true))

        val ch = HostCharacter(
            key = "lin_wan",
            name = "林晚",
            appearances = listOf(LookSpec("l1", "lin_wan", "林晚", natural = "银发红瞳", tags = "")),
            appearanceLocked = true
        )
        val snap = StDirectorSnapshot(
            "p1", "preset",
            listOf(StDirectorImage(0, "林晚走过", "", "", "\$林晚\$, \$校服\$"))
        )
        val expanded = StDirectorHostSupport.expandDollarMarkers(
            snap, listOf(ch), listOf(outfit), emptyList(),
            multilingual = false, isNsfw = false,
            preResolvedAppearances = mapOf("lin_wan" to "silver hair, red eyes"),
            wardrobeFallbacks = mapOf("lin_wan" to "white dress")
        )
        val scene = expanded.images.single().sceneComposition
        assertTrue(scene.contains("silver hair, red eyes"))
        assertTrue(scene.contains("sailor uniform, pleated skirt"))

        // DNA cache disk persistence round-trip
        val cacheFile = File(temp.root, "dna-cache.json")
        BuiltinCharacterDnaSupport.clearCacheForTest()
        BuiltinCharacterDnaSupport.seedCacheForTest(9L, "lin_wan", "银发红瞳", "silver hair, red eyes")
        BuiltinCharacterDnaSupport.persistCacheToFile(cacheFile)
        BuiltinCharacterDnaSupport.clearCacheForTest()
        BuiltinCharacterDnaSupport.loadCacheFromFile(cacheFile)
        assertTrue(cacheFile.isFile && cacheFile.readText().contains("silver hair, red eyes"))
    }

    private fun buildMinimalVp8Webp(width: Int, height: Int): ByteArray {
        val vp8 = ByteArray(10)
        vp8[0] = 0x00 // keyframe
        vp8[3] = 0x9D.toByte(); vp8[4] = 0x01; vp8[5] = 0x2A
        vp8[6] = (width and 0xFF).toByte(); vp8[7] = ((width ushr 8) and 0x3F).toByte()
        vp8[8] = (height and 0xFF).toByte(); vp8[9] = ((height ushr 8) and 0x3F).toByte()
        return wrapRiffWebp("VP8 ", vp8)
    }

    private fun buildMinimalVp8lWebp(width: Int, height: Int, hasAlpha: Boolean): ByteArray {
        val bits = ((width - 1) and 0x3FFF) or (((height - 1) and 0x3FFF) shl 14) or (if (hasAlpha) 1 shl 28 else 0)
        val vp8l = byteArrayOf(0x2F, (bits and 0xFF).toByte(), ((bits ushr 8) and 0xFF).toByte(), ((bits ushr 16) and 0xFF).toByte(), ((bits ushr 24) and 0xFF).toByte())
        return wrapRiffWebp("VP8L", vp8l)
    }

    private fun wrapRiffWebp(fourcc: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        val riffSize = 4 + 8 + payload.size + (payload.size and 1)
        out.write(byteArrayOf((riffSize and 0xFF).toByte(), ((riffSize ushr 8) and 0xFF).toByte(), ((riffSize ushr 16) and 0xFF).toByte(), ((riffSize ushr 24) and 0xFF).toByte()))
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(fourcc.toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf((payload.size and 0xFF).toByte(), ((payload.size ushr 8) and 0xFF).toByte(), ((payload.size ushr 16) and 0xFF).toByte(), ((payload.size ushr 24) and 0xFF).toByte()))
        out.write(payload)
        if ((payload.size and 1) != 0) out.write(0)
        return out.toByteArray()
    }

    private fun findRiffPayload(bytes: ByteArray, name: String): Int? {
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val fourcc = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = readU32LE(bytes, offset + 4)
            if (fourcc == name) return offset + 8
            offset += 8 + size + (size and 1)
        }
        return null
    }

    private fun readU16LE(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun readU24LE(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16)
    private fun readU32LE(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
}
