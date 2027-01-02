package com.mozhi.reader.ai.audiobook

import com.mozhi.reader.ai.client.ElevenLabsTtsClient
import com.mozhi.reader.ai.client.FishTtsClient
import com.mozhi.reader.ai.client.GeminiTtsClient
import com.mozhi.reader.ai.client.MimoTtsClient
import com.mozhi.reader.ai.client.MiniMaxSpeechPerformance
import com.mozhi.reader.ai.client.MiniMaxSpeechPerformanceMapper
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderAdapter
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.FishModelTier
import com.mozhi.reader.core.speech.FishTtsModels
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.TtsApiProvider
import com.mozhi.reader.core.speech.defaultModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DialogueTrackPerformanceEngineTest {
    private val sampleAudio = byteArrayOf(1, 2, 3, 4)
    private val sampleWav = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(40); put("WAVEfmt ".toByteArray()); putInt(16)
        putShort(1); putShort(1); putInt(24000); putInt(48000); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(4); putInt(0)
    }.array()

    @Before
    fun resetGlobals() {
        ActiveNarrationStyle.current = NarrationStyle.NATURAL
        ActiveVoiceDeliveryPrefs.current = VoiceDeliveryPrefs()
    }

    @After
    fun restoreGlobals() {
        ActiveNarrationStyle.current = NarrationStyle.NATURAL
        ActiveVoiceDeliveryPrefs.current = VoiceDeliveryPrefs()
    }

    @Test
    fun inlineEventCodecRoundTripsAndPreservesStylePrefix() {
        val events = listOf(
            InlineVoiceEvent("耳语", "", 1),
            InlineVoiceEvent("轻笑", "明天@见#1;]", 2)
        )
        val encoded = InlineVoiceEventCodec.encode("[style:THEATER] 温柔低声", events)
        assertTrue(encoded!!.startsWith("[style:THEATER]"))
        assertTrue(InlineVoiceEventCodec.hasEventsMetadata(encoded))

        val reEncoded = PerformanceDirector.encodeWithStyle(encoded, NarrationStyle.THEATER)
        assertEquals(events, InlineVoiceEventCodec.decode(reEncoded))
        assertEquals(NarrationStyle.THEATER, PerformanceDirector.decodeStyle(reEncoded))
        assertEquals("温柔低声", PerformanceDirector.stripStylePrefix(reEncoded))

        // Idempotent re-encoding replaces old events block instead of duplicating it.
        val replaced = InlineVoiceEventCodec.encode(reEncoded, listOf(InlineVoiceEvent("叹气", "走吧", 1)))
        assertEquals(listOf(InlineVoiceEvent("叹气", "走吧", 1)), InlineVoiceEventCodec.decode(replaced))
    }

    @Test
    fun sanitizeSpokenTextAndStripPrefixPreventMetadataLeak() {
        val dirty = "[style:THEATER] [events:轻笑@明天#1;叹气@晚安#1] 好呀，明天见。"
        assertEquals("好呀，明天见。", PerformanceDirector.sanitizeSpokenText(dirty))
        assertEquals("好呀，明天见。", PerformanceDirector.stripStylePrefix(dirty))

        val midLineDirty = "好呀，[events:轻笑@明天#1]明天见。"
        assertEquals("好呀，明天见。", PerformanceDirector.sanitizeSpokenText(midLineDirty))
    }

    @Test
    fun applyInlineEventsAnchorsStartAndNthOccurrenceWithoutMutatingOriginal() {
        val original = "等等，你真的等等，别走。"
        val events = listOf(
            InlineVoiceEvent("耳语", "", 1),
            InlineVoiceEvent("短暂停顿", "等等", 2),
            InlineVoiceEvent("轻笑", "不存在的词", 1)
        )
        val rendered = InlineVoiceEventCodec.applyInlineEvents(original, events) { "[${it.tag}]" }
        assertEquals("[耳语]等等，你真的[短暂停顿]等等，别走。", rendered)
        assertEquals("等等，你真的等等，别走。", original)
    }

    @Test
    fun bannedTagsFilterToneAndEventsCaseInsensitivelyWithoutTouchingDialogueText() {
        ActiveVoiceDeliveryPrefs.current = VoiceDeliveryPrefs(bannedTagsRaw = "轻笑, WHISPER\n低语")
        val banned = ActiveVoiceDeliveryPrefs.bannedTags()
        assertNull(TtsDeliverySanitizer.filterTone("低语", banned))
        assertNull(TtsDeliverySanitizer.filterTone("Whisper", banned))
        assertEquals("开心", TtsDeliverySanitizer.filterTone("开心", banned))

        val events = listOf(
            InlineVoiceEvent("轻笑", "笑一笑", 1),
            InlineVoiceEvent("whispering", "秘密", 1),
            InlineVoiceEvent("叹气", "算了", 1)
        )
        assertEquals(
            listOf(InlineVoiceEvent("叹气", "算了", 1)),
            TtsDeliverySanitizer.filterEvents(events, banned)
        )

        val text = "笑一笑，算了。"
        val fishOut = PerformanceDirector.toFishStyledText(
            text = text,
            modelName = FishTtsModels.DRAMA_3,
            emotion = "开心",
            instruction = InlineVoiceEventCodec.encode("[style:THEATER]", events),
            emotionMap = mapOf("开心" to "happy")
        )
        assertEquals("[开心] 笑一笑,[叹气]算了.", fishOut)
        assertTrue(fishOut.contains("笑一笑"))
        assertFalse(fishOut.contains("[轻笑]"))
        assertFalse(fishOut.contains("whisper"))
    }

    @Test
    fun fullWidthPunctuationConvertsCleanlyForTtsPayloadOnly() {
        val raw = "“好呀，明天见！”她（小声）说：【别忘了、带伞；真的？】‘嗯’。"
        val expected = "\"好呀,明天见!\"她（小声）说:【别忘了,带伞;真的?】'嗯'."
        assertEquals(expected, TtsDeliverySanitizer.fullWidthToHalfWidth(raw))
        assertFalse(expected.contains("[别忘了"))
        assertFalse(expected.contains("(小声)"))
    }

    @Test
    fun halfWidthPunctuationPreservesRawAnchorsAndDeduplicatesSameOffsetTags() {
        val line = "苹果、香蕉，明天见。"
        val instruction = InlineVoiceEventCodec.encode(
            "[style:THEATER]",
            listOf(
                InlineVoiceEvent("轻笑", "，", 1),
                InlineVoiceEvent("微笑", "，", 1)
            )
        )
        val s2 = PerformanceDirector.toFishStyledText(
            text = line,
            modelName = FishTtsModels.S2_1_PRO,
            emotion = null,
            instruction = instruction,
            emotionMap = emptyMap()
        )
        assertEquals("[expressive]苹果,香蕉[chuckle],明天见.", s2)

        val quoted = "“你好，”她说。"
        val quoteInstruction = InlineVoiceEventCodec.encode(
            "[style:THEATER]",
            listOf(InlineVoiceEvent("叹气", "”", 1))
        )
        val quoteOut = PerformanceDirector.toFishStyledText(
            text = quoted,
            modelName = FishTtsModels.DRAMA_3,
            emotion = null,
            instruction = quoteInstruction,
            emotionMap = emptyMap()
        )
        assertEquals("\"你好,[叹气]\"她说.", quoteOut)
    }

    @Test
    fun crossModelBannedTagsFilterSynonymsAndPrefixedFishTiers() {
        assertEquals(FishModelTier.DRAMA_OR_S3, FishTtsModels.tier("fishaudio/drama-3"))
        assertEquals(FishModelTier.LEGACY_S1, FishTtsModels.tier("fish-speech-1.5"))

        ActiveVoiceDeliveryPrefs.current = VoiceDeliveryPrefs(bannedTagsRaw = "轻笑, laughs, fearful")
        val banned = ActiveVoiceDeliveryPrefs.bannedTags()
        val events = listOf(
            InlineVoiceEvent("chuckle", "明天", 1),
            InlineVoiceEvent("大笑", "哈哈", 1),
            InlineVoiceEvent("叹气", "算了", 1)
        )
        assertEquals(listOf(InlineVoiceEvent("叹气", "算了", 1)), TtsDeliverySanitizer.filterEvents(events, banned))

        val miniMax = MiniMaxSpeechPerformanceMapper.map(
            emotion = "开心",
            instruction = InlineVoiceEventCodec.encode("[style:THEATER]", events),
            bannedTags = banned
        )
        val miniMaxOut = miniMax.applyToText("明天哈哈算了。", supportsInlineEvents = true)
        assertFalse(miniMaxOut.contains("(chuckle)"))
        assertFalse(miniMaxOut.contains("(laughs)"))
        assertTrue(miniMaxOut.contains("(sigh)算了"))

        assertEquals(
            "neutral",
            com.mozhi.reader.ai.client.EmotionDialectMapper.map("恐惧", null, com.mozhi.reader.ai.client.TtsEmotionDialect.MINIMAX)?.value
        )
    }

    @Test
    fun fishModelTiersSupportDrama3S3ProS2AndSafeS1() = runBlocking {
        assertEquals("s2.1-pro", TtsApiProvider.FISH_AUDIO.defaultModel())
        assertEquals(FishModelTier.DRAMA_OR_S3, FishTtsModels.tier("drama-3"))
        assertEquals(FishModelTier.DRAMA_OR_S3, FishTtsModels.tier("s3-pro"))
        assertEquals(FishModelTier.S2, FishTtsModels.tier("s2.1-pro"))
        assertEquals(FishModelTier.S2, FishTtsModels.tier("s2-pro"))
        assertEquals(FishModelTier.LEGACY_S1, FishTtsModels.tier("s1"))

        val instruction = InlineVoiceEventCodec.encode(
            "[style:THEATER]",
            listOf(InlineVoiceEvent("轻笑", "明天", 1))
        )
        val line = "好呀，明天见。"

        var dramaText = ""
        FishTtsClient(provider("https://api.fish.audio/v1"), model("drama-3"), "k", fakeHttp { req ->
            dramaText = readBody(req)["text"]!!.jsonPrimitive.content
            audioReply(req)
        }).synthesizeSpeech(line, "v1", "mp3", null, null, "开心", instruction)
        assertEquals("[开心] 好呀,[轻笑]明天见.", dramaText)

        var s3Text = ""
        FishTtsClient(provider("https://api.fish.audio/v1"), model("s3-pro"), "k", fakeHttp { req ->
            s3Text = readBody(req)["text"]!!.jsonPrimitive.content
            audioReply(req)
        }).synthesizeSpeech(line, "v1", "mp3", null, null, "开心", instruction)
        assertEquals("[开心] 好呀,[轻笑]明天见.", s3Text)

        var s2Text = ""
        FishTtsClient(provider("https://api.fish.audio/v1"), model("s2.1-pro"), "k", fakeHttp { req ->
            s2Text = readBody(req)["text"]!!.jsonPrimitive.content
            audioReply(req)
        }).synthesizeSpeech(line, "v1", "mp3", null, null, "开心", instruction)
        assertEquals("[happy]好呀,[chuckle]明天见.", s2Text)

        var s1Text = ""
        val s1Instruction = InlineVoiceEventCodec.encode(
            "[style:THEATER] 这段自由指导不能念出来",
            listOf(InlineVoiceEvent("轻笑", "明天", 1), InlineVoiceEvent("不存在标签", "好呀", 1))
        )
        FishTtsClient(provider("https://api.fish.audio/v1"), model("s1"), "k", fakeHttp { req ->
            s1Text = readBody(req)["text"]!!.jsonPrimitive.content
            audioReply(req)
        }).synthesizeSpeech(line, "v1", "mp3", null, null, "悲伤", s1Instruction)
        assertEquals("(sad)好呀,(chuckle)明天见.", s1Text)
        assertFalse(s1Text.contains("自由指导"))
        assertFalse(s1Text.contains("不存在"))
    }

    @Test
    fun miniMax28MapsSupportedInterjectionsAndIgnoresUnsupportedOnes() {
        val instruction = InlineVoiceEventCodec.encode(
            "[style:THEATER] 句末短停",
            listOf(
                InlineVoiceEvent("轻笑", "好呀", 1),
                InlineVoiceEvent("叹气", "算了", 1),
                InlineVoiceEvent("耳语", "明天", 1),
                InlineVoiceEvent("未知动作", "吧", 1)
            )
        )
        val perf = MiniMaxSpeechPerformanceMapper.map("开心", instruction)
        assertTrue(MiniMaxSpeechPerformance.supportsInlineEvents("speech-2.8-hd"))
        assertFalse(MiniMaxSpeechPerformance.supportsInlineEvents("speech-02-hd"))

        val v28 = perf.applyToText("好呀，算了，明天吧。", supportsInlineEvents = true)
        assertTrue(v28.startsWith("(chuckle)好呀，(sigh)算了，明天吧。"))
        assertTrue(v28.contains("<#"))
        assertFalse(v28.contains("耳语"))
        assertFalse(v28.contains("未知动作"))

        val legacy = perf.applyToText("好呀，算了，明天吧。", supportsInlineEvents = false)
        assertFalse(legacy.contains("(chuckle)"))
        assertFalse(legacy.contains("(sigh)"))
        assertTrue(legacy.contains("<#"))
    }

    @Test
    fun mimoElevenLabsAndGeminiAdaptInlineAndStyleChannels() = runBlocking {
        val instruction = InlineVoiceEventCodec.encode(
            "[style:THEATER] 语气轻柔",
            listOf(InlineVoiceEvent("轻笑", "明天", 1))
        )
        val line = "好呀，明天见。"
        val encodedAudio = Base64.getEncoder().encodeToString(sampleAudio)

        var mimoStyle = ""
        var mimoSpoken = ""
        val mimoInstruction = InlineVoiceEventCodec.encode(
            "[style:THEATER] 语气轻柔",
            listOf(InlineVoiceEvent("轻笑", "明天", 1), InlineVoiceEvent("未知自由标签", "好呀", 1))
        )
        MimoTtsClient(provider("https://api.xiaomimimo.com/v1"), model("mimo-v2.5-tts", "/chat/completions"), "k", fakeHttp { req ->
            val messages = readBody(req)["messages"]!!.jsonArray
            mimoStyle = messages[0].jsonObject["content"]!!.jsonPrimitive.content
            mimoSpoken = messages[1].jsonObject["content"]!!.jsonPrimitive.content
            jsonReply(req, """{"choices":[{"message":{"audio":{"data":"$encodedAudio"}}}]}""")
        }).synthesizeSpeech(line, "mimo_default", "wav", null, null, null, "开心", mimoInstruction)
        assertFalse(mimoStyle.contains("[events:"))
        assertFalse(mimoStyle.contains("[style:"))
        assertEquals("好呀，(轻笑)明天见。", mimoSpoken)

        var elevenV2Text = ""
        ElevenLabsTtsClient(provider("https://api.elevenlabs.io/v1"), model("eleven_multilingual_v2"), "k", fakeHttp { req ->
            elevenV2Text = readBody(req)["text"]!!.jsonPrimitive.content
            audioReply(req)
        }).synthesizeSpeech(line, "voice-1", "mp3", 1f, "开心", instruction)
        assertEquals("好呀，明天见。", elevenV2Text)

        var elevenV3Text = ""
        ElevenLabsTtsClient(provider("https://api.elevenlabs.io/v1"), model("eleven_v3"), "k", fakeHttp { req ->
            elevenV3Text = readBody(req)["text"]!!.jsonPrimitive.content
            audioReply(req)
        }).synthesizeSpeech(line, "voice-1", "mp3", 1f, "开心", instruction)
        assertEquals("[happy]好呀，[chuckles]明天见。", elevenV3Text)

        var geminiSpoken = ""
        var geminiStyle = ""
        val wavB64 = Base64.getEncoder().encodeToString(sampleWav)
        GeminiTtsClient(
            provider("https://example.test/v1beta", AiProviderAdapter.GEMINI, "GEMINI"),
            model("gemini-3.8-flash-tts"),
            "k",
            fakeHttp { req ->
                val content = readBody(req)["input"]!!.jsonArray.single().jsonObject["content"]!!.jsonArray.single().jsonObject
                geminiSpoken = content["text"]!!.jsonPrimitive.content
                geminiStyle = content["annotations"]!!.jsonArray.single().jsonObject["style"]!!.jsonPrimitive.content
                jsonReply(req, """{"id":"g1","status":"completed","steps":[{"type":"model_output","content":[{"type":"audio","mime_type":"audio/wav","data":"$wavB64"}]}]}""")
            }
        ).synthesizeSpeech(line, emotion = "开心", instruction = instruction)
        assertEquals("好呀，明天见。", geminiSpoken)
        assertFalse(geminiStyle.contains("[events:"))
        assertFalse(geminiStyle.contains("[style:"))
        assertTrue(geminiStyle.contains("语气轻柔"))
    }

    @Test
    fun scriptParserHandlesOptionalAndMalformedEventsGracefully() {
        val raw = """{"assignments":[
          {"segment_id":1,"role":"林晚","confidence":0.9,"evidence":"后置林晚说","tone":"开心","instruction":"语速适中",
           "events":[{"tag":"[轻笑]","before":"明天","occurrence":1},"耳语",{"bad":true},{"tag":""},{"tag":"叹气","before":"走吧","occurrence":2},{"tag":"强调","before":"别","occurrence":1}]},
          {"segment_id":2,"role":"顾沉","confidence":0.88,"evidence":"动作承接","emotion":"悲伤","events":"malformed-string"}
        ]}"""
        val parsed = AudiobookScriptParser.parseAssignments(raw, setOf(1, 2))
        assertEquals(2, parsed.size)

        val first = parsed[0]
        assertEquals("开心", first.emotion)
        assertEquals(
            listOf(
                InlineVoiceEvent("轻笑", "明天", 1),
                InlineVoiceEvent("耳语", "", 1),
                InlineVoiceEvent("叹气", "走吧", 2)
            ),
            first.events
        )

        val second = parsed[1]
        assertEquals("悲伤", second.emotion)
        assertTrue(second.events.isEmpty())

        val theaterPrompt = buildScriptDirectorSystemPrompt(NarrationStyle.THEATER)
        assertTrue(theaterPrompt.contains("假装"))
        assertTrue(theaterPrompt.contains("events"))
        val naturalPrompt = buildScriptDirectorSystemPrompt(NarrationStyle.NATURAL)
        assertTrue(naturalPrompt.contains("NATURAL"))
        assertTrue(naturalPrompt.contains("克制"))
    }

    private fun provider(
        baseUrl: String,
        adapter: AiProviderAdapter = AiProviderAdapter.OPENAI,
        apiFormat: String = "OPENAI"
    ) = AiProviderEntity(
        id = 1,
        name = "test",
        baseUrl = baseUrl,
        apiKeyAlias = "alias",
        type = AiProviderType.TTS,
        apiFormat = apiFormat,
        adapter = adapter,
        createdAt = 0
    )

    private fun model(name: String, endpointPath: String = "") = AiModelEntity(
        id = 1,
        providerId = 1,
        modelName = name,
        type = AiModelType.TTS,
        endpointPath = endpointPath,
        extraJson = "{}",
        createdAt = 0
    )

    private fun fakeHttp(handler: (Request) -> Response) =
        OkHttpClient.Builder().addInterceptor { handler(it.request()) }.build()

    private fun readBody(request: Request) =
        Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject

    private fun audioReply(request: Request) = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
        .header("Content-Type", "audio/mpeg")
        .body(sampleAudio.toResponseBody("audio/mpeg".toMediaType()))
        .build()

    private fun jsonReply(request: Request, json: String) = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
        .header("Content-Type", "application/json")
        .body(json.toResponseBody("application/json".toMediaType()))
        .build()
}
