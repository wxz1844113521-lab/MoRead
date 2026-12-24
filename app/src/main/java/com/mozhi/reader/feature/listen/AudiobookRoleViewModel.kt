package com.mozhi.reader.feature.listen

import com.mozhi.reader.R
import com.mozhi.reader.ui.bookIdOrNull
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.audiobook.AudiobookRoleExtractor
import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.knowledge.BookCharactersRepository
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookEnginePolicy
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.AudiobookRoleKind
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.speech.TtsVoiceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.SystemTtsVoiceInfo
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.VoicePoolAutoCaster
import com.mozhi.reader.core.speech.withSystemVoiceId
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AudiobookRoleUiState(
    val book: BookEntity? = null,
    val roles: List<AudiobookRoleEntity> = emptyList(),
    val voices: List<TtsVoiceEntity> = emptyList(),
    val isWorking: Boolean = false,
    val message: String? = null,
    val previewPath: String? = null,
    val systemVoices: List<SystemTtsVoiceInfo> = emptyList()
)

@HiltViewModel
class AudiobookRoleViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    libraryRepository: LibraryRepository,
    private val audiobookRepository: AudiobookRepository,
    private val roleExtractor: AudiobookRoleExtractor,
    private val characters: BookCharactersRepository,
    private val mediaService: AiMediaGenerationService,
    private val systemTtsSpeaker: SystemTtsSpeaker,
    private val settingsStore: TtsSettingsStore,
    private val voicePoolAutoCaster: VoicePoolAutoCaster,
    voiceRepository: TtsVoiceRepository
) : ViewModel() {
    val bookId = savedStateHandle.bookIdOrNull() ?: 0L
    private val localVoices = MutableStateFlow<List<SystemTtsVoiceInfo>>(emptyList())
    private val working = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    private val previewPath = MutableStateFlow<String?>(null)
    private val _voiceSuggestion = MutableStateFlow<AudiobookRoleEntity?>(null)
    val voiceSuggestion = _voiceSuggestion.asStateFlow()

    val uiState = combine(
        libraryRepository.observeBook(bookId),
        audiobookRepository.observeRoles(bookId),
        combine(voiceRepository.voices, localVoices) { cloud, local -> cloud to local },
        combine(working, message, previewPath) { busy, notice, preview -> Triple(busy, notice, preview) }
    ) { book, roles, voices, transient ->
        AudiobookRoleUiState(book, roles, voices.first, transient.first, transient.second, transient.third, voices.second)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudiobookRoleUiState())

    init {
        refreshVoices()
        viewModelScope.launch {
            runCatching { syncRosterFromCharacters() }
                .onFailure { message.value = it.message ?: "同步人物名册失败" }
        }
    }

    fun refreshVoices() {
        viewModelScope.launch {
            try {
                localVoices.value = systemTtsSpeaker.voices(settingsStore.current().systemEnginePackage)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (settingsStore.current().engineMode == com.mozhi.reader.core.speech.TtsEngineMode.SYSTEM)
                    message.value = error.message ?: "读取本地音色失败"
            }
        }
    }

    fun extract(useAi: Boolean) {
        if (working.value) return
        viewModelScope.launch {
            working.value = true
            message.value = "正在读取人物资料…"
            runCatching {
                val synced = syncRosterFromCharacters()
                if (synced > 0) {
                    synced
                } else {
                    message.value = if (useAi) "AI 正在识别角色…" else "正在按对白规则识别…"
                    val result = roleExtractor.extract(
                        bookId,
                        useAi,
                        existingRoles = audiobookRepository.getRoles(bookId)
                    )
                    audiobookRepository.replaceRoles(bookId, result.roles)
                    message.value = if (result.usedAi) "AI 角色提案已生成" else "规则角色提案已生成"
                    0
                }
            }.onSuccess { synced ->
                if (synced > 0) {
                    message.value =
                        "已同步人物资料的 $synced 个角色；下一步可单独分配音色"
                }
            }.onFailure { message.value = it.message ?: "角色识别失败" }
            working.value = false
        }
    }

    fun autoFillFromVoicePool() {
        if (working.value) return
        viewModelScope.launch {
            working.value = true
            runCatching { voicePoolAutoCaster.fillMissingForBook(bookId) }
                .onSuccess { result ->
                    message.value = when {
                        result.poolEmpty -> context.getString(R.string.theater_role_auto_fill_empty_pool)
                        result.filledCount == 0 -> context.getString(R.string.theater_role_auto_fill_none)
                        else -> context.getString(R.string.theater_role_auto_fill_done, result.filledCount)
                    }
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    message.value = it.message ?: context.getString(R.string.theater_role_auto_fill_empty_pool)
                }
            working.value = false
        }
    }

    fun assignVoices() {
        if (working.value) return
        viewModelScope.launch {
            working.value = true
            message.value = "AI 正在选择角色音色…"
            try {
                val roles = audiobookRepository.getRoles(bookId)
                val assigned = roleExtractor.assignVoices(roles)
                audiobookRepository.updateCasting(assigned)
                val missing = roles.size - assigned.size
                message.value = if (missing == 0) {
                    "已分配音色，分镜保留；受影响的音频需重新制作"
                } else {
                    "已分配 ${assigned.size} 个音色，$missing 个未匹配并保留原设置"
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = error.message ?: "音色分配失败"
            } finally { working.value = false }
        }
    }

    /** 只为编辑框中的当前角色请求 AI 选音色，不覆盖其他人的既有设置。 */
    fun assignVoice(role: AudiobookRoleEntity) {
        if (working.value || role.id == 0L) return
        _voiceSuggestion.value = null
        viewModelScope.launch {
            working.value = true
            message.value = "AI 正在为 ${role.name} 选择音色…"
            try {
                val assigned = roleExtractor.assignVoices(listOf(role))
                    .firstOrNull { it.id == role.id }
                    ?: error("AI 没有返回这个角色的音色，原设置已保留")
                audiobookRepository.updateCasting(listOf(assigned))
                _voiceSuggestion.value = assigned
                message.value = "已为 ${role.name} 分配音色；受影响的音频需重新制作"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = error.message ?: "音色分配失败"
            } finally {
                working.value = false
            }
        }
    }

    fun consumeVoiceSuggestion() {
        _voiceSuggestion.value = null
    }

    fun saveRole(role: AudiobookRoleEntity) {
        viewModelScope.launch {
            runCatching {
                if (role.id == 0L) audiobookRepository.addRole(role) else audiobookRepository.updateRole(role)
            }.onFailure { message.value = it.message ?: "角色保存失败" }
        }
    }

    fun addRole() {
        viewModelScope.launch {
            audiobookRepository.addRole(
                AudiobookRoleEntity(
                    bookId = bookId,
                    name = "新角色",
                    kind = AudiobookRoleKind.CHARACTER.name,
                    engine = if (settingsStore.current().engineMode == com.mozhi.reader.core.speech.TtsEngineMode.SYSTEM) AudiobookEngine.SYSTEM.name else AudiobookEngine.AI.name,
                    color = ROLE_COLORS[(uiState.value.roles.size + 1) % ROLE_COLORS.size],
                    sortOrder = uiState.value.roles.size
                )
            )
        }
    }

    /** 从人物资料「绑定音色」进来时，按姓名补一条角色；已有同名/别名角色则不重复创建。 */
    fun ensureCharacter(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val existing = audiobookRepository.getRoles(bookId)
            val matched = existing.firstOrNull { role ->
                role.kind == AudiobookRoleKind.CHARACTER.name &&
                    (role.name == trimmed || role.aliases.split(',', '，').any { it.trim() == trimmed })
            }
            if (matched != null) return@launch
            audiobookRepository.addRole(
                AudiobookRoleEntity(
                    bookId = bookId,
                    name = trimmed,
                    kind = AudiobookRoleKind.CHARACTER.name,
                    engine = if (settingsStore.current().engineMode == com.mozhi.reader.core.speech.TtsEngineMode.SYSTEM) AudiobookEngine.SYSTEM.name else AudiobookEngine.AI.name,
                    color = ROLE_COLORS[(existing.size + 1) % ROLE_COLORS.size],
                    sortOrder = existing.size + 1
                )
            )
        }
    }

    /**
     * 人物页提取结果更完整，因此有可用人物档案时不再另跑一套有声书识别。
     * 同步只更新姓名、别名、性别与排序，稳定 id、音色、音频和分镜由仓库保留。
     */
    private suspend fun syncRosterFromCharacters(): Int {
        val guide = characters.currentGuide(bookId) ?: return 0
        val people = guide.characters.filter { it.name.isNotBlank() }
        if (people.isEmpty()) return 0
        val existing = audiobookRepository.getRoles(bookId)
        val useSystem = settingsStore.current().engineMode ==
            com.mozhi.reader.core.speech.TtsEngineMode.SYSTEM
        val engine = if (useSystem) AudiobookEngine.SYSTEM.name else AudiobookEngine.AI.name
        val proposed = buildList {
            if (existing.none { it.kind == AudiobookRoleKind.NARRATOR.name }) {
                add(
                    AudiobookRoleEntity(
                        bookId = bookId,
                        name = "旁白",
                        kind = AudiobookRoleKind.NARRATOR.name,
                        engine = engine,
                        color = ROLE_COLORS.first(),
                        sortOrder = 0,
                        source = "RULE"
                    )
                )
            }
            people.forEachIndexed { index, person ->
                add(person.asAudiobookRole(bookId, index + 1, engine))
            }
        }
        audiobookRepository.replaceRoles(
            bookId = bookId,
            roles = proposed,
            overwriteUserMetadata = true,
            pruneMissingCharacters = true
        )
        return people.size
    }

    private fun BookCharacter.asAudiobookRole(
        bookId: Long,
        sortOrder: Int,
        engine: String
    ): AudiobookRoleEntity {
        val description = dossier?.gender.orEmpty()
        return AudiobookRoleEntity(
            bookId = bookId,
            name = name.trim(),
            aliases = aliases
                .map(String::trim)
                .filter { it.isNotBlank() && it != name.trim() }
                .distinct()
                .joinToString(","),
            kind = AudiobookRoleKind.CHARACTER.name,
            gender = when {
                "女" in description -> "FEMALE"
                "男" in description -> "MALE"
                else -> "UNSPECIFIED"
            },
            engine = engine,
            color = ROLE_COLORS[sortOrder % ROLE_COLORS.size],
            sortOrder = sortOrder,
            source = "RULE"
        )
    }

    fun deleteRole(role: AudiobookRoleEntity) {
        if (role.kind == AudiobookRoleKind.NARRATOR.name) return
        viewModelScope.launch { audiobookRepository.deleteRole(role.id) }
    }

    fun applyPolicy(policy: AudiobookEnginePolicy) {
        viewModelScope.launch {
            audiobookRepository.applyEnginePolicy(bookId, policy)
            message.value = "已应用${policy.label()}"
        }
    }

    fun preview(role: AudiobookRoleEntity) {
        if (working.value) return
        val voiceId = role.voiceId
        if (role.engine == AudiobookEngine.AI.name && voiceId.isBlank()) {
            message.value = "请先为角色选择 AI 音色"
            return
        }
        viewModelScope.launch {
            working.value = true
            runCatching {
                if (role.engine == AudiobookEngine.SYSTEM.name) {
                    check(systemTtsSpeaker.speak(PREVIEW_TEXT, settingsStore.current().withSystemVoiceId(voiceId))) {
                        "本地音色不可用，请刷新音色或重新选择引擎"
                    }
                    null
                } else mediaService.synthesizeSpeech(bookId, PREVIEW_TEXT, voiceId = voiceId).path
            }.onSuccess { previewPath.value = it }
                .onFailure { if (it is CancellationException) throw it; message.value = it.message ?: "试听生成失败" }
            working.value = false
        }
    }

    override fun onCleared() { systemTtsSpeaker.stop() }

    fun consumePreview() { previewPath.value = null }
    fun clearMessage() { message.value = null }

    private companion object {
        const val PREVIEW_TEXT = "山风掠过檐角，故事从这一刻开始。"
        val ROLE_COLORS = listOf("#607D8B", "#5C6BC0", "#26A69A", "#EC407A", "#AB47BC", "#FF7043")
    }
}

fun AudiobookEnginePolicy.label(): String = when (this) {
    AudiobookEnginePolicy.ALL_SYSTEM -> "全部系统 TTS"
    AudiobookEnginePolicy.NARRATOR_SYSTEM_CHARACTERS_AI -> "旁白系统 · 角色 AI"
    AudiobookEnginePolicy.ALL_AI -> "全部 AI"
    AudiobookEnginePolicy.CUSTOM -> "自定义"
}
