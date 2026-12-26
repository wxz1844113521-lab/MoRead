package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.BuiltinMultiShotPlanner
import com.mozhi.reader.ai.illustrationv2.BuiltinPlanRequest
import com.mozhi.reader.ai.illustrationv2.BuiltinPlannedShot
import com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler
import com.mozhi.reader.ai.illustrationv2.DirectorPlan
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.freezeDirectedPrompt
import com.mozhi.reader.ai.illustrationv2.sessionInput
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.RecipeAssembler
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.library.plannerInstruction
import com.mozhi.reader.core.media.PixivAiFilter
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivFetchMode
import com.mozhi.reader.core.media.PixivRatingMode
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Full-mock tests for:
 * 1) Pixiv-dedicated LLM search prompt rules across planners (and zero AI style/quality prefix pollution).
 * 2) Tiered quality-preserving 0-hit fallback ladder:
 *    full+threshold -> full+500 -> 2-tag+500 -> 1-tag+500 -> 1-tag no threshold, with cacheKey reuse.
 */
class PixivSearchPromptAndFallbackTest {

    private val fakePng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
    )

    private fun mockHttpClient(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun jsonResponse(request: Request, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun imageResponse(request: Request): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(fakePng.toResponseBody("image/png".toMediaType()))
            .build()

    @Test
    fun safeThreeTagSearchFollowsFullFiveStepQualityPreservingLadderAndCachesPool() = runBlocking {
        val searchWords = mutableListOf<String>()
        val pool = PixivPoolCache()
        val http = mockHttpClient { req ->
            when {
                req.url.encodedPath.startsWith("/ajax/search/artworks/") -> {
                    searchWords += req.url.queryParameter("word").orEmpty()
                    if (searchWords.size < 5) {
                        // Steps 0..3 return blocked-tag items only -> filtered to empty.
                        jsonResponse(
                            req,
                            """{ "error": false, "body": { "illustManga": { "data": [
                                { "id": "bad${searchWords.size}", "aiType": 1, "tags": ["漫画", "銀髪"], "urls": { "regular": "https://i.pximg.net/bad.png" } }
                            ] } } }"""
                        )
                    } else {
                        jsonResponse(
                            req,
                            """{ "error": false, "body": { "illustManga": { "data": [
                                { "id": "ok1", "aiType": 1, "tags": ["銀髪"], "urls": { "regular": "https://i.pximg.net/ok1.png" } },
                                { "id": "ok2", "aiType": 1, "tags": ["銀髪"], "urls": { "regular": "https://i.pximg.net/ok2.png" } }
                            ] } } }"""
                        )
                    }
                }
                req.url.host == "i.pximg.net" -> imageResponse(req)
                else -> jsonResponse(req, "{}")
            }
        }

        val client = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = "",
            settings = PixivCompanionSettings(
                fetchMode = PixivFetchMode.TAG_SEARCH,
                mode = PixivRatingMode.SAFE,
                qualityBoost = true,
                qualityThreshold = "5000users入り",
                aiFilter = PixivAiFilter.HIDE_AI
            ),
            httpClient = http,
            poolCache = pool
        )

        val prompt = """<pic tags="銀髪, 笑顔, カフェ" />"""
        val first = client.generateImages(ImageRequest(prompt = prompt))
        assertArrayEquals(fakePng, first.first().bytes)
        assertEquals(
            listOf(
                "銀髪 笑顔 カフェ 5000users入り",
                "銀髪 笑顔 カフェ 500users入り",
                "銀髪 笑顔 500users入り",
                "銀髪 500users入り",
                "銀髪"
            ),
            searchWords
        )

        // Redraw reuses the pool stored under the original cacheKey with 0 new search calls.
        val second = client.generateImages(ImageRequest(prompt = prompt))
        assertArrayEquals(fakePng, second.first().bytes)
        assertEquals(5, searchWords.size)
    }

    @Test
    fun stopsImmediatelyWhenQuality500OrTwoTagBoostHitsWithoutDroppingQuality() = runBlocking {
        val searchWords = mutableListOf<String>()
        val http = mockHttpClient { req ->
            when {
                req.url.encodedPath.startsWith("/ajax/search/artworks/") -> {
                    val word = req.url.queryParameter("word").orEmpty()
                    searchWords += word
                    if (word == "銀髪 笑顔 500users入り") {
                        jsonResponse(
                            req,
                            """{ "error": false, "body": { "illustManga": { "data": [
                                { "id": "hit2", "aiType": 1, "tags": ["銀髪", "笑顔"], "urls": { "regular": "https://i.pximg.net/hit2.png" } }
                            ] } } }"""
                        )
                    } else {
                        jsonResponse(req, """{ "error": false, "body": { "illustManga": { "data": [] } } }""")
                    }
                }
                req.url.host == "i.pximg.net" -> imageResponse(req)
                else -> jsonResponse(req, "{}")
            }
        }
        val client = PixivImageClient(
            proxyBaseUrl = "",
            phpSessId = "",
            settings = PixivCompanionSettings(
                fetchMode = PixivFetchMode.TAG_SEARCH,
                mode = PixivRatingMode.SAFE,
                qualityBoost = true,
                qualityThreshold = "1000users入り"
            ),
            httpClient = http,
            poolCache = PixivPoolCache()
        )
        client.generateImages(ImageRequest(prompt = """<pic tags="銀髪, 笑顔, カフェ" />"""))
        assertEquals(
            listOf(
                "銀髪 笑顔 カフェ 1000users入り",
                "銀髪 笑顔 カフェ 500users入り",
                "銀髪 笑顔 500users入り"
            ),
            searchWords
        )
        assertTrue(searchWords.all { "users入り" in it })
    }

    @Test
    fun pixivPromptRulesCoverMultiShotLegacyAndDirectorWithoutStylePollution() = runBlocking {
        // 1) BuiltinMultiShotPlanner Pixiv mode prompt
        val multiMessages = BuiltinMultiShotPlanner.buildMessages(
            BuiltinPlanRequest(text = "银发少女在咖啡馆里露出温柔的微笑。", imageLimit = 2, pixivSearchMode = true, isNsfw = true)
        )
        val multiSys = multiMessages.first().content
        assertTrue(multiSys.contains("<pic tags="))
        assertTrue(multiSys.contains("<pic-bg tags="))
        assertTrue(multiSys.contains("<pic-cg tags="))
        assertTrue(multiSys.contains("masterpiece"))
        assertTrue(multiSys.contains("R-18"))

        // 2) BuiltinShotCompiler Pixiv mode keeps raw <pic> tag without injecting sfw/1girl/stylePrefix
        val compiled = BuiltinShotCompiler.compilePrompt(
            shot = BuiltinPlannedShot(
                source = "银发少女在咖啡馆里露出温柔的微笑。",
                title = "咖啡馆微笑",
                rating = "sfw",
                scene = """<pic tags="銀髪, 笑顔, カフェ" />"""
            ),
            stylePrefix = "artist:foo, masterpiece, watercolor",
            pixivSearchMode = true
        )
        assertEquals("""<pic tags="銀髪, 笑顔, カフェ" />""", compiled.positive)
        assertEquals("", compiled.size)
        assertFalse(compiled.positive.contains("masterpiece"))
        assertFalse(compiled.positive.contains("1girl"))

        // 3) Director snapshot & freezeDirectedPrompt strip qualityPrefix/negative/prefill/AI triggers
        val rawDirector = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset()).copy(
            qualityPrefix = "artist:xyz, masterpiece, best quality, watercolor",
            negativePrompt = DirectorPresets.DEFAULT_NEGATIVE,
            prefill = "A detailed illustration of "
        )
        val pixivDirector = PixivSearchPromptSupport.pixivDirectorSnapshot(rawDirector, isNsfw = false)
        assertEquals("", pixivDirector.qualityPrefix)
        assertEquals("", pixivDirector.negativePrompt)
        assertEquals("", pixivDirector.prefill)
        assertTrue(pixivDirector.systemPrompt.contains("<插图规则>"))
        assertTrue(pixivDirector.systemPrompt.contains("<pic-bg"))
        assertTrue(pixivDirector.systemPrompt.contains("<pic-cg"))

        val pixivCaps = ImageCapabilities(tags = true, multilingual = true, pixivTagSearch = true)
        val input = sessionInput().copy(director = rawDirector)
        val frozen = freezeDirectedPrompt(
            input = input,
            plan = DirectorPlan(input.recipe, """<pic tags="銀髪, 笑顔, カフェ" />""", LoreHits()),
            capabilities = pixivCaps,
            novelAiProtocol = false
        ) { fail("Pixiv mode must not rewrite Japanese tags into English"); "" }
        assertEquals("""<pic tags="銀髪, 笑顔, カフェ" />""", frozen.positive)
        assertEquals("", frozen.negative)
        assertFalse(frozen.draft)

        // 4) StPresetFrozenPrompt allows valid <pic*> tags, omits style/negatives, still rejects stray XML
        val stPassage = input.passages.first().copy(id = "st-img-0")
        val stInput = input.copy(
            passages = listOf(stPassage),
            stDirector = StDirectorSnapshot(
                presetId = "builtin-multi-shot",
                presetName = "Pixiv",
                images = listOf(
                    StDirectorImage(order = 0, regex = stPassage.text, sceneComposition = """<pic-bg tags="夕暮れ, 海辺, 風景" />""")
                )
            )
        )
        val stFrozen = StPresetFrozenPrompt.freeze(stInput, PlannedShot("s1", 0, listOf("st-img-0"), "scene"), pixivCaps)
        assertEquals("""<pic-bg tags="夕暮れ, 海辺, 風景" />""", stFrozen.positive)
        assertEquals("", stFrozen.negative)
        StPresetFrozenPrompt.validate(stFrozen.positive, stFrozen.negative, stFrozen.character, pixivCaps)
        assertTrue(runCatching {
            StPresetFrozenPrompt.validate("<image>leak</image>", "", emptyList(), pixivCaps)
        }.isFailure)

        // 5) RecipeAssembler & legacy plannerInstruction isolate Pixiv from watercolor style presets
        val assembled = RecipeAssembler.assemble(
            ImageRecipe(
                style = StyleSpec(
                    presetId = "watercolor",
                    natural = "soft watercolor illustration",
                    tags = "watercolor, artist:abc, masterpiece",
                    fixedPositive = "best quality",
                    negative = "lowres, watermark"
                ),
                shot = ShotSpec(setting = """<pic tags="黒髪, 制服, 教室" />""")
            ),
            pixivCaps
        )
        assertEquals("""<pic tags="黒髪, 制服, 教室" />""", assembled.prompt)
        assertEquals("", assembled.negative)
        assertFalse(assembled.prompt.contains("watercolor"))
        assertFalse(assembled.prompt.contains("masterpiece"))

        val legacySys = plannerInstruction(custom = "", tags = true, pixivSearchMode = true)
        assertTrue(legacySys.contains("<插图规则>"))
        assertTrue(legacySys.contains("<pic tags="))
    }
}
