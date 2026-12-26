package com.mozhi.reader.feature.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.PixivSearchPromptSupport
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.illustrationv2.AsyncStatusReplyGuard
import com.mozhi.reader.ai.illustrationv2.validateDirectedFields
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.illustration.vision.composeStyleNegative
import com.mozhi.reader.core.illustration.vision.composeStylePrompt
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import kotlinx.coroutines.CancellationException

internal class DirectorLlmPolisher(
    private val clients: AiClientFactory,
    private val stylePresets: StylePresetStore? = null
) : GenerateConfirmPolisher {
    override suspend fun polish(request: GenerateConfirmPolishRequest): GenerateConfirmPolishResult {
        val resolved = clients.imageGeneration(request.schemeId)
        val capabilities = PixivSearchPromptSupport.effectiveCapabilities(resolved.settings?.provider, resolved.client.capabilities)
        val isPixiv = capabilities.pixivTagSearch
        val preset = if (isPixiv) PixivSearchPromptSupport.pixivDirectorSnapshot(request.preset, isNsfw = false)
        else styleAwarePreset(request)
        require(preset.systemPrompt.isNotBlank()) { "Director preset has no system prompt." }
        val messages = DirectorPromptBuilder.build(
            preset, request.constant, request.triggered, request.characterNotes,
            request.window, request.selection, request.instruction
        )
        val chat = clients.forRole(ModelRole.IMAGE_PROMPT)
        val options = chat.options.copy(
            temperature = preset.temperature ?: chat.options.temperature,
            topP = preset.topP ?: chat.options.topP,
            maxTokens = preset.maxTokens ?: chat.options.maxTokens,
            reasoning = null
        )
        val raw = callDirector(chat, messages, options, preset)
        val scene = if (isPixiv) PixivSearchPromptSupport.cleanDirectorOutput(raw)
        else DirectorPromptBuilder.cleanOutput(preset, raw)
        AsyncStatusReplyGuard.requireNotStatusReply(scene)
        require(scene.isNotBlank()) { "Director returned an empty prompt." }
        val positive = if (isPixiv) scene else DirectorPromptBuilder.composePositive(preset, scene)
        val negative = if (isPixiv) "" else DirectorPromptBuilder.composeNegative(preset, capabilities)
        validateDirectedFields(positive, negative, preset.targetModelType, capabilities)
        return GenerateConfirmPolishResult(positive, negative)
    }

    private fun styleAwarePreset(request: GenerateConfirmPolishRequest): DirectorPresetSnapshot {
        if (request.bookId <= 0L) return request.preset
        val activeStyle = stylePresets?.activeStyleForBook(request.bookId) ?: return request.preset
        val stylePositive = composeStylePrompt(activeStyle)
        val styleNegative = composeStyleNegative(activeStyle)
        return request.preset.copy(
            qualityPrefix = if (stylePositive.isBlank()) request.preset.qualityPrefix
            else ImagePromptQuality.mergeUniqueTags(request.preset.qualityPrefix, stylePositive),
            negativePrompt = if (styleNegative.isBlank()) request.preset.negativePrompt
            else ImagePromptQuality.mergeUniqueTags(request.preset.negativePrompt, styleNegative)
        )
    }

    private suspend fun callDirector(
        chat: ResolvedChatClient,
        messages: List<ChatMessage>,
        options: ChatOptions,
        preset: DirectorPresetSnapshot
    ): String {
        return try {
            ChatStreamSupport.chatStreamingWithRetry(chat.client, messages, options)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val last = messages.lastOrNull()
            if (last?.role != ChatRole.ASSISTANT) throw error
            val raw = ChatStreamSupport
                .chatStreamingWithRetry(chat.client, messages.dropLast(1), options).trim()
            val prefill = preset.prefill.trim()
            if (prefill.isNotEmpty() && !raw.startsWith(prefill, ignoreCase = true)) prefill + raw else raw
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object GenerateConfirmModule {
    @Provides
    fun provideGenerateConfirmPolisher(
        clients: AiClientFactory,
        @ApplicationContext context: Context
    ): GenerateConfirmPolisher = DirectorLlmPolisher(
        clients = clients,
        stylePresets = StylePresetStore(File(context.filesDir, "nai-vision/style-presets-v1.json"))
    )
}
