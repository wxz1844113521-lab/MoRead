package com.mozhi.reader.feature.reader

import androidx.lifecycle.ViewModelStore
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderSavedImageStateTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun delayedCapabilityResultCannotReopenDismissedImageOrOverwriteAnotherImage() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val models = ViewModelStore()
        try {
            val firstProbe = CompletableDeferred<Boolean>()
            val secondProbe = CompletableDeferred<Boolean>()
            val thirdProbe = CompletableDeferred<Boolean>()
            val responses = listOf(firstProbe, secondProbe, thirdProbe)
            val media = mockk<AiMediaGenerationService>(relaxed = true)
            var probes = 0
            coEvery { media.readerImageCapabilities() } coAnswers {
                com.mozhi.reader.ai.media.ImageCapabilities(imageToImage = responses[probes++].await())
            }
            val speaker = mockk<SystemTtsSpeaker>(relaxed = true)
            every { speaker.isSpeaking } returns MutableStateFlow(false)
            val model = ReaderSelectionMediaViewModel(media, mockk(relaxed = true), speaker,
                mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
                mockk(relaxed = true), mockk(relaxed = true))
            models.put("saved-image", model)
            val first = image("first.png")
            val second = image("second.png")

            model.showSavedImage(first)
            runCurrent()
            model.dismissImage()
            firstProbe.complete(true)
            runCurrent()
            assertNull(model.uiState.value.imagePath)
            assertNull(model.uiState.value.imageGeneration)

            model.showSavedImage(first)
            runCurrent()
            model.showSavedImage(second)
            runCurrent()
            secondProbe.complete(true)
            runCurrent()
            assertEquals(second.imagePath, model.uiState.value.imagePath)
            assertEquals(second.prompt, model.uiState.value.imageGeneration?.basePrompt)
            assertFalse(model.uiState.value.supportsImageToImage)
            thirdProbe.complete(true)
            runCurrent()
            assertEquals(second.imagePath, model.uiState.value.imagePath)
            assertTrue(model.uiState.value.supportsImageToImage)
        } finally {
            models.clear()
            Dispatchers.resetMain()
        }
    }

    private fun image(name: String) = IllustrationEntity(bookId = 1, prompt = name,
        imagePath = temporaryFolder.newFile(name).absolutePath, createdAt = 1)
}
