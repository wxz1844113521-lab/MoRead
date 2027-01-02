package com.mozhi.reader.ai.audiobook

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import com.mozhi.reader.ai.client.MiniMaxSpeechPerformance
import com.mozhi.reader.ai.client.MiniMaxSpeechPerformanceMapper
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs
import com.mozhi.reader.core.speech.FishTtsModels
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TheaterSettingsStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DialogueTrackIntegrationTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Before
    fun setUp() {
        ActiveNarrationStyle.current = NarrationStyle.NATURAL
        ActiveTheaterVoicePrefs.reset()
    }

    @After
    fun tearDown() {
        ActiveNarrationStyle.current = NarrationStyle.NATURAL
        ActiveTheaterVoicePrefs.reset()
    }

    @Test
    fun theaterSettingsBlocklistAndPunctuationPropagateImmediatelyToSanitizerAndDirector() = runBlocking {
        val file = File(temporary.root, "dt_integration.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = TheaterSettingsStore(
                PreferenceDataStoreFactory.create(
                    storage = OkioStorage(
                        FileSystem.SYSTEM,
                        PreferencesSerializer,
                        producePath = { file.absolutePath.toPath() }
                    ),
                    scope = scope
                )
            )
            val instruction = InlineVoiceEventCodec.encode(
                "[style:THEATER]",
                listOf(
                    InlineVoiceEvent("轻笑", "明天", 1),
                    InlineVoiceEvent("叹气", "算了", 1)
                )
            )
            val line = "好呀，明天见，算了吧。"
            val emotionMap = mapOf("开心" to "happy")

            // Default: blocklist empty, Fish half-width punctuation enabled.
            assertEquals("", ActiveVoiceDeliveryPrefs.current.bannedTagsRaw)
            assertTrue(ActiveVoiceDeliveryPrefs.current.fishFullWidthToHalfWidth)
            assertEquals(
                "[开心] 好呀,[轻笑]明天见,[叹气]算了吧.",
                PerformanceDirector.toFishStyledText(line, FishTtsModels.DRAMA_3, "开心", instruction, emotionMap)
            )

            // Update persisted settings -> immediately visible in ActiveVoiceDeliveryPrefs without restart.
            store.setTtsTagBlocklist("轻笑, WHISPER")
            store.setFishHalfwidthPunctuation(false)

            assertEquals("轻笑, WHISPER", ActiveVoiceDeliveryPrefs.current.bannedTagsRaw)
            assertFalse(ActiveVoiceDeliveryPrefs.current.fishFullWidthToHalfWidth)
            assertEquals(listOf(InlineVoiceEvent("叹气", "算了", 1)), PerformanceDirector.decodeEvents(instruction))
            assertEquals(
                "[开心] 好呀，明天见，[叹气]算了吧。",
                PerformanceDirector.toFishStyledText(line, FishTtsModels.DRAMA_3, "开心", instruction, emotionMap)
            )

            val miniMaxPerf = MiniMaxSpeechPerformanceMapper.map("开心", instruction)
            val miniMaxText = miniMaxPerf.applyToText(
                line,
                supportsInlineEvents = MiniMaxSpeechPerformance.supportsInlineEvents("speech-2.8-hd")
            )
            assertEquals("好呀，明天见，(sigh)算了吧。", miniMaxText)
            assertFalse(miniMaxText.contains("chuckle"))
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun parserToCodecToCrossModelAdaptersAndSystemGuardKeepMetadataSafe() {
        val rawJson = """
            {"assignments":[
              {
                "segment_id": 2,
                "role": "林晚",
                "confidence": 0.94,
                "evidence": "后置林晚笑说",
                "emotion": "开心",
                "instruction": "带着笑意压低声线，句末稍停",
                "events": [
                  {"tag": "轻笑", "before": "明天", "occurrence": 1},
                  {"tag": "叹气", "before": "走吧", "occurrence": 1}
                ]
              }
            ]}
        """.trimIndent()
        val parsed = AudiobookScriptParser.parseAssignments(rawJson, setOf(2)).single()
        val storedInstruction = InlineVoiceEventCodec.encode(parsed.instruction, parsed.events)
        val encodedForTts = PerformanceDirector.encodeWithStyle(storedInstruction, NarrationStyle.THEATER)
        assertTrue(InlineVoiceEventCodec.hasEventsMetadata(encodedForTts))

        val line = "好呀，明天见，走吧。"
        val fishDrama = PerformanceDirector.toFishStyledText(
            text = line,
            modelName = FishTtsModels.DRAMA_3,
            emotion = parsed.emotion,
            instruction = encodedForTts,
            emotionMap = mapOf("开心" to "happy")
        )
        assertTrue(fishDrama.startsWith("[开心]"))
        assertTrue(fishDrama.contains("[轻笑]明天"))
        assertTrue(fishDrama.contains("[叹气]走吧"))
        assertFalse(fishDrama.contains("[events:"))
        assertFalse(fishDrama.contains("[style:"))

        val miniMaxPerf = MiniMaxSpeechPerformanceMapper.map(parsed.emotion, encodedForTts)
        val miniMaxText = miniMaxPerf.applyToText(line, supportsInlineEvents = true)
        assertTrue(miniMaxText.contains("(chuckle)明天"))
        assertTrue(miniMaxText.contains("(sigh)走吧"))
        assertTrue(miniMaxText.contains("<#"))
        assertFalse(miniMaxText.contains("[events:"))
        assertFalse(miniMaxText.contains("[style:"))

        // Defense-in-depth for System TTS: strips metadata markers while keeping normal novel brackets.
        val mixedSystemInput = "[style:THEATER] [events:轻笑@明天#1] [系统提示] 好呀，明天见。"
        assertEquals("[系统提示] 好呀，明天见。", SystemTtsSpeaker.stripDirectionMetadata(mixedSystemInput))
        assertEquals("[系统提示] 好呀，明天见。", PerformanceDirector.sanitizeSpokenText(mixedSystemInput))
    }

    @Test
    fun activeVoiceDeliveryPrefsSetterUpdatesCoreTheaterSnapshot() {
        ActiveVoiceDeliveryPrefs.current = VoiceDeliveryPrefs(
            bannedTagsRaw = "大笑, sob",
            fishFullWidthToHalfWidth = false
        )
        assertEquals("大笑, sob", ActiveTheaterVoicePrefs.ttsTagBlocklist)
        assertFalse(ActiveTheaterVoicePrefs.fishHalfwidthPunctuation)

        ActiveTheaterVoicePrefs.reset()
        assertEquals("", ActiveVoiceDeliveryPrefs.current.bannedTagsRaw)
        assertTrue(ActiveVoiceDeliveryPrefs.current.fishFullWidthToHalfWidth)
    }

    @Test
    fun speechCacheKeyRespondsToBlocklistAndFishPunctuationWhilePreservingDefaultKey() {
        ActiveTheaterVoicePrefs.reset()
        fun fishKey() = com.mozhi.reader.ai.media.SpeechCacheKey.build(
            providerId = 1L,
            providerBaseUrl = "https://api.fish.audio/v1",
            providerExtraJson = "{}",
            modelId = 1L,
            modelName = FishTtsModels.DRAMA_3,
            modelExtraJson = "{}",
            text = "好呀，明天见。",
            voiceId = "v1",
            speed = null,
            volume = null,
            pitch = null,
            format = "mp3",
            emotion = "开心",
            instruction = null
        )
        val defaultKey = fishKey()
        assertEquals("", ActiveVoiceDeliveryPrefs.cacheSignature(isFishProvider = true))

        ActiveVoiceDeliveryPrefs.current = VoiceDeliveryPrefs(bannedTagsRaw = "轻笑", fishFullWidthToHalfWidth = true)
        val bannedKey = fishKey()
        assertTrue(defaultKey != bannedKey)

        ActiveVoiceDeliveryPrefs.current = VoiceDeliveryPrefs(bannedTagsRaw = "", fishFullWidthToHalfWidth = false)
        val fullWidthKey = fishKey()
        assertTrue(defaultKey != fullWidthKey)
        assertTrue(bannedKey != fullWidthKey)
    }
}
