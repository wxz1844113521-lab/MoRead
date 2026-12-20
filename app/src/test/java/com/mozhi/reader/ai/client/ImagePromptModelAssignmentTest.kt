package com.mozhi.reader.ai.client

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ai.media.ImagePromptComposer
import io.mockk.verify
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.ModelAssignmentEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.datastore.GlobalPromptPresetStore
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.ai.provider.AiProviderRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ImagePromptModelAssignmentTest {
    private val dao = mockk<AiProviderDao>()
    private val providers = mockk<AiProviderRepository>()
    private val imageSettings = mockk<ImageApiSettingsStore>()
    private val apiKeys = mockk<ApiKeyStore>()
    private val provider = AiProviderEntity(
        id = 1,
        name = "Test provider",
        baseUrl = "https://example.test/v1",
        apiKeyAlias = "test-key",
        type = AiProviderType.CHAT,
        createdAt = 0
    )
    private val factory = AiClientFactory(
        dao, providers, mockk(), mockk(), apiKeys, OkHttpClient(), mockk<GlobalPromptPresetStore>()
    )

    init {
        every { providers.apiKeyFor(provider) } returns "test-only-key"
        coEvery { dao.getProvider(1) } returns provider
        coEvery { dao.getModel(any()) } answers {
            val id = firstArg<Long>()
            AiModelEntity(id = id, providerId = 1, modelName = "model-$id", createdAt = 0)
        }
    }

    @Test
    fun `dedicated image prompt assignment takes precedence without reading fallback roles`() = runTest {
        coEvery { dao.getAssignment(ModelRole.IMAGE_PROMPT) } returns
            ModelAssignmentEntity(ModelRole.IMAGE_PROMPT, 9)

        assertEquals("model-9", factory.forRole(ModelRole.IMAGE_PROMPT).modelName)

        coVerify(exactly = 0) { dao.getAssignment(ModelRole.CHEAP) }
        coVerify(exactly = 0) { dao.getAssignment(ModelRole.CHAT) }
    }

    @Test
    fun `unassigned image prompt role falls back to cheap before chat`() = runTest {
        coEvery { dao.getAssignment(ModelRole.IMAGE_PROMPT) } returns null
        coEvery { dao.getAssignment(ModelRole.CHEAP) } returns ModelAssignmentEntity(ModelRole.CHEAP, 7)
        coEvery { dao.getAssignment(ModelRole.CHAT) } returns ModelAssignmentEntity(ModelRole.CHAT, 8)

        assertEquals("model-7", factory.forRole(ModelRole.IMAGE_PROMPT).modelName)

        coVerify(exactly = 0) { dao.getAssignment(ModelRole.CHAT) }
    }

    @Test
    fun `dedicated st multi director assignment takes precedence without reading fallback roles`() = runTest {
        coEvery { dao.getAssignment(ModelRole.ST_MULTI_DIRECTOR) } returns
            ModelAssignmentEntity(ModelRole.ST_MULTI_DIRECTOR, 11)

        assertEquals("model-11", factory.forRole(ModelRole.ST_MULTI_DIRECTOR).modelName)

        coVerify(exactly = 0) { dao.getAssignment(ModelRole.IMAGE_PROMPT) }
        coVerify(exactly = 0) { dao.getAssignment(ModelRole.CHEAP) }
        coVerify(exactly = 0) { dao.getAssignment(ModelRole.CHAT) }
    }

    @Test
    fun `unassigned st multi director falls back to image prompt without reading cheap or chat`() = runTest {
        coEvery { dao.getAssignment(ModelRole.ST_MULTI_DIRECTOR) } returns null
        coEvery { dao.getAssignment(ModelRole.IMAGE_PROMPT) } returns
            ModelAssignmentEntity(ModelRole.IMAGE_PROMPT, 10)

        assertEquals("model-10", factory.forRole(ModelRole.ST_MULTI_DIRECTOR).modelName)

        coVerify(exactly = 0) { dao.getAssignment(ModelRole.CHEAP) }
        coVerify(exactly = 0) { dao.getAssignment(ModelRole.CHAT) }
    }

    @Test
    fun `unassigned st multi director falls through image prompt to cheap then chat`() = runTest {
        coEvery { dao.getAssignment(ModelRole.ST_MULTI_DIRECTOR) } returns null
        coEvery { dao.getAssignment(ModelRole.IMAGE_PROMPT) } returns null
        coEvery { dao.getAssignment(ModelRole.CHEAP) } returns ModelAssignmentEntity(ModelRole.CHEAP, 7)
        coEvery { dao.getAssignment(ModelRole.CHAT) } returns ModelAssignmentEntity(ModelRole.CHAT, 8)

        assertEquals("model-7", factory.forRole(ModelRole.ST_MULTI_DIRECTOR).modelName)

        coVerify(exactly = 0) { dao.getAssignment(ModelRole.CHAT) }
    }

    @Test
    fun `single image prompt routing ignores dedicated st multi director model`() = runTest {
        coEvery { dao.getAssignment(ModelRole.IMAGE_PROMPT) } returns null
        coEvery { dao.getAssignment(ModelRole.CHEAP) } returns null
        coEvery { dao.getAssignment(ModelRole.CHAT) } returns ModelAssignmentEntity(ModelRole.CHAT, 8)

        assertEquals("model-8", factory.forRole(ModelRole.IMAGE_PROMPT).modelName)

        coVerify(exactly = 0) { dao.getAssignment(ModelRole.ST_MULTI_DIRECTOR) }
    }

    @Test
    fun `prompt composer skips repeated provider model fallback routes`() = runTest {
        val chat = mockk<ChatApiClient>()
        val promptFactory = mockk<AiClientFactory>()
        coEvery { imageSettings.current() } returns ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES
        )
        coEvery { promptFactory.forRole(any()) } returns ResolvedChatClient(
            chat, ChatOptions.Default, provider, "shared-model"
        )
        var calls = 0
        every { chat.chatStream(any(), any(), any()) } answers {
            calls += 1
            if (calls == 1) flow { throw AiClientException.InvalidKey(401) }
            else flowOf(ChatDelta.Text("a girl in the rain"))
        }

        val error = runCatching {
            ImagePromptComposer(promptFactory, imageSettings).compose("雨中的少女")
        }.exceptionOrNull()

        assertTrue(error is AiClientException.PromptPreparation)
        assertEquals(1, calls)
        verify(exactly = 1) { chat.chatStream(any(), any(), any()) }
        coVerify(exactly = 0) { chat.chat(any(), any()) }
        coVerify(exactly = 4) { promptFactory.forRole(any()) }
    }

    @Test
    fun `st multi director role assignment survives Room write and read`() = runTest {
        val database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(),
            MoReadDatabase::class.java
        ).build()
        try {
            val assigned = ModelAssignmentEntity(ModelRole.ST_MULTI_DIRECTOR, 43)
            database.aiProviderDao().upsertAssignment(assigned)

            assertEquals(assigned, database.aiProviderDao().getAssignment(ModelRole.ST_MULTI_DIRECTOR))
            assertTrue(database.aiProviderDao().observeAssignments().first().contains(assigned))
        } finally {
            database.close()
        }
    }

    @Test
    fun `image prompt role assignment survives Room write and read`() = runTest {
        val database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(),
            MoReadDatabase::class.java
        ).build()
        try {
            val assigned = ModelAssignmentEntity(ModelRole.IMAGE_PROMPT, 42)
            database.aiProviderDao().upsertAssignment(assigned)

            assertEquals(assigned, database.aiProviderDao().getAssignment(ModelRole.IMAGE_PROMPT))
            assertTrue(database.aiProviderDao().observeAssignments().first().contains(assigned))
        } finally {
            database.close()
        }
    }
}
