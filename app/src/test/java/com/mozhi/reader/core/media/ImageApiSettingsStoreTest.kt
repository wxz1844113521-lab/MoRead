package com.mozhi.reader.core.media

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class ImageApiSettingsStoreTest {

    @Test fun sfwRestrictionSurvivesPresetCopiesProviderSwitchesAndStoredSnapshots() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "sfw-restriction.preferences_pb")
            store.update { it.copy(baseUrl = "https://fixture.test/v1", model = "fixture", sfwOnly = true) }
            val saved = store.saveNamedPreset("safe")
            assertTrue(store.current().sfwOnly)
            assertTrue(store.settingsForPreset(saved.id)!!.sfwOnly)
            assertTrue(store.profilesByProvider.first().getValue(ImageApiProvider.OPENAI_IMAGES).sfwOnly)
            store.switchProvider(ImageApiProvider.GEMINI)
            assertFalse(store.current().sfwOnly)
            store.switchProvider(ImageApiProvider.OPENAI_IMAGES)
            assertTrue(store.current().sfwOnly)
            val copied = store.saveNamedPreset("safe-copy", settings = store.current())
            assertTrue(copied.profile.sfwOnly)
            store.update { it.copy(sfwOnly = false) }
            store.applyPreset(saved.id)
            assertTrue(store.current().sfwOnly)
            assertTrue(store.snapshot.first().presets.first { it.id == saved.id }.profile.sfwOnly)
        } finally { scope.cancel() }
    }

    @Test fun routingSurvivesPersistenceAndDeletingLastPresetKeepsClosedRule() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "routing.preferences_pb")
            val p = store.saveNamedPreset("safe", settings = ImageApiSettings(baseUrl = "https://example.test/v1", model = "fixture"))
            store.updateGenerationDispatchSettings { it.copy(routing = ImageRoutingSettings(
                mapOf(ImagePurpose.BACKGROUND to ImagePurposeRule(true, setOf(p.id))), setOf(p.id))) }
            assertTrue(store.generationDispatchSettings.first().routing.permits(p.id, ImagePurpose.BACKGROUND, true, true))
            store.deletePreset(p.id)
            val saved = store.currentGenerationDispatchSettings().routing
            assertTrue(saved.purposes.getValue(ImagePurpose.BACKGROUND).enabled)
            assertTrue(saved.purposes.getValue(ImagePurpose.BACKGROUND).presetIds.isEmpty())
            assertTrue(saved.nsfwPresetIds.isEmpty())
        } finally { scope.cancel() }
    }

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun switchingProviderPreservesPreviousConfigAndPresetsRoundTrip() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = createStore(scope, "image_api_test.preferences_pb")

        store.update {
            it.copy(
                provider = ImageApiProvider.NOVELAI,
                baseUrl = "https://relay.example.com",
                model = "nai-diffusion-4-5-full",
                size = "832x1216",
                positivePrompt = "masterpiece",
                systemPrompt = "Use soft watercolor lighting.",
                userMessagePrefix = "1girl, best quality",
                steps = 23,
                freeTierOnly = true
            )
        }
        val savedPreset = store.saveNamedPreset("NAI 免费方案")

        store.switchProvider(ImageApiProvider.OPENAI_IMAGES)
        val afterOpenAi = store.current()
        assertEquals(ImageApiProvider.OPENAI_IMAGES, afterOpenAi.provider)
        assertEquals("gpt-image-1", afterOpenAi.model)
        store.update { it.copy(baseUrl = "https://openai.custom.test/v1") }

        store.switchProvider(ImageApiProvider.NOVELAI)
        val restoredNai = store.current()
        assertEquals(ImageApiProvider.NOVELAI, restoredNai.provider)
        assertEquals("https://relay.example.com", restoredNai.baseUrl)
        assertEquals("nai-diffusion-4-5-full", restoredNai.model)
        assertEquals("masterpiece", restoredNai.positivePrompt)
        assertEquals("Use soft watercolor lighting.", restoredNai.systemPrompt)
        assertEquals("1girl, best quality", restoredNai.userMessagePrefix)
        assertEquals(23, restoredNai.steps)

        store.switchProvider(ImageApiProvider.OPENAI_IMAGES)
        assertEquals("https://openai.custom.test/v1", store.current().baseUrl)
        store.update {
            it.copy(
                systemPrompt = "Keep the focal subject centered.",
                userMessagePrefix = "Editorial illustration."
            )
        }
        store.switchProvider(ImageApiProvider.NOVELAI)
        store.switchProvider(ImageApiProvider.OPENAI_IMAGES)
        assertEquals("Keep the focal subject centered.", store.current().systemPrompt)
        assertEquals("Editorial illustration.", store.current().userMessagePrefix)

        store.applyPreset(savedPreset.id)
        val viaPreset = store.current()
        assertEquals(ImageApiProvider.NOVELAI, viaPreset.provider)
        assertEquals("https://relay.example.com", viaPreset.baseUrl)
        assertEquals("Use soft watercolor lighting.", viaPreset.systemPrompt)
        assertEquals("1girl, best quality", viaPreset.userMessagePrefix)
        assertEquals(1, store.presets.first().size)

        scope.cancel()
    }

    @Test
    fun duplicatePresetNamesCreateDistinctProfilesAndKeepAssistantPrompt() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "duplicate_names.preferences_pb")
            val first = store.saveNamedPreset(
                "NovelAI",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://first.example",
                    model = "nai-diffusion-4-5-full",
                    promptAssistant = "first assistant rules",
                    systemPrompt = "first system rules",
                    userMessagePrefix = "first opening"
                )
            )
            val second = store.saveNamedPreset(
                "NovelAI",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://second.example",
                    model = "nai-diffusion-4-5-full",
                    promptAssistant = "second assistant rules",
                    systemPrompt = "second system rules",
                    userMessagePrefix = "second opening"
                )
            )

            assertNotEquals(first.id, second.id)
            assertEquals("NovelAI (2)", second.name)
            assertEquals(2, store.presets.first().size)
            assertEquals(second.id, store.current().activePresetId)
            assertEquals("https://second.example", store.current().baseUrl)
            assertEquals("second assistant rules", store.current().promptAssistant)
            assertEquals("second system rules", store.current().systemPrompt)
            assertEquals("second opening", store.current().userMessagePrefix)
            store.applyPreset(first.id)
            assertEquals("first system rules", store.current().systemPrompt)
            assertEquals("first opening", store.current().userMessagePrefix)
            store.applyPreset(second.id)
            assertEquals("second system rules", store.current().systemPrompt)
            assertEquals("second opening", store.current().userMessagePrefix)
            assertNotEquals(
                ImageApiSettingsStore.presetApiKeyAlias(first.id),
                ImageApiSettingsStore.presetApiKeyAlias(second.id)
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun deletingActivePresetActivatesNextAndClearsTheLastPreset() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "delete_active.preferences_pb")
            val first = store.saveNamedPreset(
                "第一套",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://first.example",
                    model = "nai-diffusion-4-5-full"
                )
            )
            val next = store.saveNamedPreset(
                "下一套",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.OPENAI_IMAGES,
                    baseUrl = "https://next.example/v1",
                    model = "gpt-image-1"
                )
            )

            store.applyPreset(first.id)
            store.deletePreset(first.id)
            assertEquals(next.id, store.current().activePresetId)
            assertEquals(ImageApiProvider.OPENAI_IMAGES, store.current().provider)
            assertEquals("https://next.example/v1", store.current().baseUrl)

            store.deletePreset(next.id)
            val cleared = store.current()
            assertNull(cleared.activePresetId)
            assertEquals("", cleared.baseUrl)
            assertEquals("", cleared.model)
            assertTrue(!cleared.configured)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun dispatchSettingsPersistAndClampConcurrency() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "dispatch_persist.preferences_pb")

            store.updateGenerationDispatchSettings {
                it.copy(enabled = true, presetIds = setOf("relay-a", "relay-b"), maxConcurrency = 1)
            }
            var saved = store.currentGenerationDispatchSettings()
            assertTrue(saved.enabled)
            assertEquals(setOf("relay-a", "relay-b"), saved.presetIds)
            assertEquals(2, saved.maxConcurrency)

            store.updateGenerationDispatchSettings { it.copy(maxConcurrency = 99) }
            saved = store.currentGenerationDispatchSettings()
            assertEquals(3, saved.maxConcurrency)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun deletingPresetRemovesItFromDispatchWithoutChangingOtherLanes() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "dispatch_delete.preferences_pb")
            val relayA = store.saveNamedPreset(
                "中转 A",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://relay-a.example",
                    model = "nai-diffusion-4-5-full"
                )
            )
            val relayB = store.saveNamedPreset(
                "中转 B",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://relay-b.example",
                    model = "nai-diffusion-4-5-full"
                )
            )
            store.updateGenerationDispatchSettings {
                it.copy(enabled = true, presetIds = setOf(relayA.id, relayB.id), maxConcurrency = 3)
            }

            store.deletePreset(relayA.id)

            val dispatch = store.currentGenerationDispatchSettings()
            assertTrue(dispatch.enabled)
            assertEquals(setOf(relayB.id), dispatch.presetIds)
            assertEquals(3, dispatch.maxConcurrency)
            assertEquals(listOf(relayB.id), store.presets.first().map { it.id })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun eachPresetKeepsItsOwnProviderProfile() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "dispatch_profiles.preferences_pb")
            val relay = store.saveNamedPreset(
                "NovelAI 中转",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://relay.example",
                    model = "nai-diffusion-4-5-full",
                    size = "1216x832",
                    steps = 27
                )
            )
            val openAi = store.saveNamedPreset(
                "OpenAI",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.OPENAI_IMAGES,
                    baseUrl = "https://api.openai.test/v1",
                    model = "gpt-image-1",
                    size = "1536x1024"
                )
            )

            val novelProfile = requireNotNull(store.settingsForPreset(relay.id))
            val openAiProfile = requireNotNull(store.settingsForPreset(openAi.id))
            assertEquals(ImageApiProvider.NOVELAI, novelProfile.provider)
            assertEquals("https://relay.example", novelProfile.baseUrl)
            assertEquals("1216x832", novelProfile.size)
            assertEquals(27, novelProfile.steps)
            assertEquals(ImageApiProvider.OPENAI_IMAGES, openAiProfile.provider)
            assertEquals("https://api.openai.test/v1", openAiProfile.baseUrl)
            assertEquals("1536x1024", openAiProfile.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun credentialMigrationCopiesLegacyKeyToTheActivePresetAlias() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "migrate_key.preferences_pb")
            val active = store.saveNamedPreset(
                "active",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://relay.example",
                    model = "nai-diffusion-4-5-full"
                )
            )
            store.update { it.copy(activePresetId = null) }
            val keys = mockk<ApiKeyStore>()
            every {
                keys.migrateAlias(
                    ImageApiSettingsStore.API_KEY_ALIAS,
                    ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.NOVELAI)
                )
            } returns "legacy-value"
            every {
                keys.copyAlias(
                    ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.NOVELAI),
                    ImageApiSettingsStore.presetApiKeyAlias(active.id)
                )
            } returns "legacy-value"

            store.migrateCredentials(keys)

            assertEquals(active.id, store.current().activePresetId)
            verify(exactly = 1) {
                keys.copyAlias(
                    ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.NOVELAI),
                    ImageApiSettingsStore.presetApiKeyAlias(active.id)
                )
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun presetKeysStayIsolatedAcrossSwitchesAndLegacyProviderKeyBackfillsMissingPreset() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "preset_key_switch.preferences_pb")
            val first = store.saveNamedPreset(
                "NovelAI 2",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://nai.example",
                    model = "nai-diffusion-4-5-full"
                )
            )
            val keys = inMemoryKeyStore(mapOf(ImageApiSettingsStore.API_KEY_ALIAS to "legacy-single-key"))
            store.migrateCredentials(keys)
            assertEquals("legacy-single-key", keys.get(ImageApiSettingsStore.presetApiKeyAlias(first.id)))
            assertEquals("legacy-single-key", keys.get(ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.NOVELAI)))

            store.saveCredential(keys, "first-only-key")
            assertEquals("first-only-key", keys.get(ImageApiSettingsStore.presetApiKeyAlias(first.id)))

            val second = store.saveNamedPreset(
                "NovelAI 3",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://nai-alt.example",
                    model = "nai-diffusion-4-5-full"
                )
            )
            store.migrateCredentials(keys)
            assertEquals("legacy-single-key", keys.get(ImageApiSettingsStore.presetApiKeyAlias(second.id)))
            assertEquals("first-only-key", keys.get(ImageApiSettingsStore.presetApiKeyAlias(first.id)))

            store.applyPreset(first.id)
            assertEquals(first.id, store.current().activePresetId)
            assertEquals(ImageApiSettingsStore.presetApiKeyAlias(first.id), store.current().apiKeyAlias)
            assertEquals("first-only-key", keys.get(store.current().apiKeyAlias))

            store.applyPreset(second.id)
            assertEquals(second.id, store.current().activePresetId)
            assertEquals(ImageApiSettingsStore.presetApiKeyAlias(second.id), store.current().apiKeyAlias)
            assertEquals("legacy-single-key", keys.get(store.current().apiKeyAlias))

            store.saveCredential(keys, "second-only-key")
            store.applyPreset(first.id)
            assertEquals("first-only-key", keys.get(store.current().apiKeyAlias))
            store.applyPreset(second.id)
            assertEquals("second-only-key", keys.get(store.current().apiKeyAlias))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun clearingPresetKeyDoesNotResurrectLegacyProviderKeyOnNextMigration() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "clear_preset_key.preferences_pb")
            val preset = store.saveNamedPreset(
                "NovelAI 2",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://nai.example",
                    model = "nai-diffusion-4-5-full"
                )
            )
            val keys = inMemoryKeyStore(mapOf(ImageApiSettingsStore.API_KEY_ALIAS to "legacy-single-key"))
            store.migrateCredentials(keys)
            assertEquals("legacy-single-key", keys.get(ImageApiSettingsStore.presetApiKeyAlias(preset.id)))

            store.clearCredential(keys)
            assertNull(keys.get(ImageApiSettingsStore.presetApiKeyAlias(preset.id)))
            assertEquals("legacy-single-key", keys.get(ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.NOVELAI)))

            store.migrateCredentials(keys)
            assertNull(keys.get(ImageApiSettingsStore.presetApiKeyAlias(preset.id)))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun draftKeyStaysOnProviderAliasWithoutOverwritingConfiguredPresetKeys() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope, "draft_key_isolation.preferences_pb")
            val preset = store.saveNamedPreset(
                "NovelAI 2",
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    baseUrl = "https://nai.example",
                    model = "nai-diffusion-4-5-full"
                )
            )
            val keys = inMemoryKeyStore()
            store.saveCredential(keys, "preset-only-key")
            assertEquals("preset-only-key", keys.get(ImageApiSettingsStore.presetApiKeyAlias(preset.id)))

            store.update { it.copy(activePresetId = null) }
            store.saveCredential(keys, "draft-provider-key")
            assertEquals("draft-provider-key", keys.get(ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.NOVELAI)))
            assertEquals("preset-only-key", keys.get(ImageApiSettingsStore.presetApiKeyAlias(preset.id)))

            store.applyPreset(preset.id)
            assertEquals("preset-only-key", keys.get(store.current().apiKeyAlias))
        } finally {
            scope.cancel()
        }
    }

    private fun inMemoryKeyStore(initial: Map<String, String> = emptyMap()): ApiKeyStore {
        val values = initial.toMutableMap()
        val keys = mockk<ApiKeyStore>(relaxed = true)
        every { keys.get(any()) } answers { values[firstArg()] }
        every { keys.put(any(), any()) } answers { values[firstArg()] = secondArg() }
        every { keys.remove(any()) } answers { values.remove(firstArg()) }
        every { keys.copyAlias(any(), any()) } answers {
            val oldAlias = firstArg<String>()
            val newAlias = secondArg<String>()
            val existing = values[newAlias]
            if (existing != null) existing else values[oldAlias]?.also { values[newAlias] = it }
        }
        every { keys.migrateAlias(any(), any()) } answers {
            val oldAlias = firstArg<String>()
            val newAlias = secondArg<String>()
            val current = values[newAlias]
            val legacy = values[oldAlias]
            if (legacy != null) {
                if (current == null) values[newAlias] = legacy
                values.remove(oldAlias)
            }
            current ?: legacy
        }
        return keys
    }

    private fun createStore(scope: CoroutineScope, fileName: String): ImageApiSettingsStore {
        val dataStore = PreferenceDataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(tempFolder.root, fileName).absolutePath.toPath() }
            ),
            scope = scope
        )
        return ImageApiSettingsStore(dataStore)
    }
}
