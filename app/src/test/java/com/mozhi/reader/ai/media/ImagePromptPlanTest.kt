package com.mozhi.reader.ai.media

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.validatePlannerSourceBudget
import com.mozhi.reader.core.library.windowPromptSource
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ImagePromptPlanTest {
    private val factory = mockk<AiClientFactory>()
    private val chat = mockk<ChatApiClient>()
    private val store = mockk<ImageApiSettingsStore>()
    private val instructions = mutableListOf<String>()
    private val selectedPlan = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI,
        baseUrl = "https://image.novelai.net",
        model = "nai-diffusion-4-5-full",
        promptAssistant = "SELECTED_ASSISTANT",
        systemPrompt = "SELECTED_SYSTEM"
    )

    @Test
    fun plannerSourceBudgetAcceptsBoundaryAndRejectsOverflowWithoutTruncating() {
        val withinBudget = "x".repeat(ImageConsistencyRepository.MAX_PLANNER_SOURCE_CHARS)
        validatePlannerSourceBudget(withinBudget)

        val overflow = "x".repeat(ImageConsistencyRepository.MAX_PLANNER_SOURCE_CHARS + 1)
        val error = assertThrows(IllegalArgumentException::class.java) {
            validatePlannerSourceBudget(overflow)
        }
        assertTrue(error.message.orEmpty().contains("超过当前场景整理输入预算"))
    }

    @Test
    fun plannerSourceWindowKeepsHeadAndTailAndReportsOmittedMiddle() {
        val source = (1..80).joinToString("\n\n") { "段落 $it：这是需要保留边界的正文。" }
        val window = windowPromptSource(source, 180)

        assertTrue(window.compressed)
        assertTrue(window.omittedMiddle)
        assertTrue(window.plannerInputLength <= 180)
        assertTrue(window.plannerInput.startsWith("段落 1"))
        assertTrue(window.plannerInput.contains("段落 80"))
        assertTrue(window.uncoveredChars > 0)
        assertEquals(source.length, window.coveredChars + window.uncoveredChars)
    }

    @Test
    fun plannerSourceWindowLeavesShortSourceUntouched() {
        val source = "第一段。\n\n第二段。"
        val window = windowPromptSource(source, 200)

        assertFalse(window.compressed)
        assertEquals(source, window.plannerInput)
        assertEquals(source.length, window.coveredChars)
        assertEquals(0, window.uncoveredChars)
    }

    private fun composer(): ImagePromptComposer {
        coEvery { store.current() } returns ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES,
            promptAssistant = "ACTIVE_ASSISTANT",
            systemPrompt = "ACTIVE_SYSTEM"
        )
        val provider = AiProviderEntity(
            id = 1, name = "chat", baseUrl = "https://example.test",
            apiKeyAlias = "test", type = AiProviderType.CHAT, createdAt = 0
        )
        coEvery { factory.forRole(any()) } returns ResolvedChatClient(chat, ChatOptions.Default, provider, "chat")
        coEvery { chat.chat(any(), any()) } answers {
            val messages = firstArg<List<ChatMessage>>()
            instructions += messages.first().content
            if (messages.first().content.contains("negative tags")) "watermark, text" else "1girl, rain"
        }
        return ImagePromptComposer(factory, store)
    }

    @Test
    fun explicitPlanSuppliesBothDialectAndInstructionsInsteadOfActivePlan() = runTest {
        val result = composer().compose("雨中的少女", planSettings = selectedPlan)

        assertEquals("1girl, rain", result)
        assertTrue(instructions.single().contains("Danbooru"))
        assertSelectedPlanUsed()
    }

    @Test
    fun illustrationRequestKeepsSelectedPlanForSceneCharacterAndNegativeConversion() = runTest {
        val readerSettings = mockk<ReaderSettingsRepository> {
            every { settings } returns flowOf(ReaderSettings())
        }
        val repository = ImageConsistencyRepository(
            mockk(), mockk(), mockk(), readerSettings, factory, store, composer(), mockk<Context>()
        )
        val client = mockk<ImageGenerationClient> {
            every { capabilities } returns ImageCapabilities(tags = true)
        }
        val recipe = ImageRecipe(
            promptOverride = "雨中的少女",
            cast = listOf(LookSpec("look", "girl", "Girl", tags = "黑色长发")),
            style = StyleSpec(negative = "文字和水印", conversionInstruction = "SELECTED_ASSISTANT", legacySystemInstruction = "SELECTED_SYSTEM")
        )

        val request = repository.request(recipe, client, planSettings = selectedPlan)

        assertEquals("1girl, rain", request.prompt)
        assertEquals(listOf("1girl, rain"), request.characterPrompts)
        assertEquals("watermark, text", request.negative)
        assertEquals(3, instructions.size)
        assertEquals(1, instructions.count { it.contains("negative tags") })
        assertSelectedPlanUsed()
    }

    private fun assertSelectedPlanUsed() {
        instructions.forEach { instruction ->
            assertTrue(instruction.contains("SELECTED_ASSISTANT"))
            assertTrue(instruction.contains("SELECTED_SYSTEM"))
            assertFalse(instruction.contains("ACTIVE_ASSISTANT"))
            assertFalse(instruction.contains("ACTIVE_SYSTEM"))
        }
        coVerify(exactly = 0) { store.current() }
    }
}
