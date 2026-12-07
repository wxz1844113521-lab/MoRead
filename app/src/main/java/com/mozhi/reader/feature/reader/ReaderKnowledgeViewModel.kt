package com.mozhi.reader.feature.reader

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.knowledge.*
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.BookCharacterGuideEntity
import com.mozhi.reader.core.database.entity.ChapterKnowledgeEntity
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.AudiobookRoleKind
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class KnowledgeUiState(
    val bookId: Long = 0, val snapshot: KnowledgeSnapshot = KnowledgeSnapshot(), val loading: Boolean = true,
    val characters: BookCharactersSnapshot = BookCharactersSnapshot(),
    val roles: List<AudiobookRoleEntity> = emptyList(),
    val tasks: Map<Int, KnowledgeTaskState> = emptyMap(), val characterTask: KnowledgeTaskState? = null,
    val pending: KnowledgeGenerationPlan? = null, val pendingCharacters: BookCharactersPlan? = null,
    val previewingChapter: Int? = null, val preparingCharacters: Boolean = false, val error: String? = null,
    val lookThumbnails: Map<String, String> = emptyMap()
)

@HiltViewModel
class ReaderKnowledgeViewModel @Inject constructor(
    private val repository: ChapterKnowledgeRepository,
    private val characters: BookCharactersRepository,
    private val runner: KnowledgeGenerationRunner,
    private val personas: com.mozhi.reader.ai.persona.PersonaRepository,
    private val audiobook: AudiobookRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(KnowledgeUiState())
    val state = mutable.asStateFlow()
    private var observation: Job? = null
    private var previewJob: Job? = null
    private val locations = Channel<Pair<Int, Int>>(Channel.BUFFERED)
    val locateEvents = locations.receiveAsFlow()

    fun bind(bookId: Long) {
        if (mutable.value.bookId != bookId) {
            previewJob?.cancel()
            mutable.value = KnowledgeUiState(bookId)
        }
        // Refresh in place. Clearing a visible snapshot collapses lazy items and loses scroll anchors.
        observation?.cancel()
        observation = viewModelScope.launch {
            try {
                combine(repository.observe(bookId), characters.observe(bookId), runner.states,
                    audiobook.observeRoles(bookId)) { outline, people, tasks, roles ->
                    Quad(outline, people, tasks.filterKeys { it.bookId == bookId }, roles)
                }.collect { (outline, people, tasks, roles) -> update(bookId) {
                    it.copy(snapshot = outline, characters = people, loading = false,
                        roles = roles,
                        tasks = tasks.filterKeys { it.chapterIndex != null }.mapKeys { it.key.chapterIndex!! },
                        characterTask = tasks[KnowledgeTaskKey(bookId)])
                } }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { update(bookId) { it.copy(loading = false, error = error.message ?: "无法读取书籍资料") } }
        }
    }

    fun preview(chapterIndex: Int) {
        if (mutable.value.tasks[chapterIndex]?.active == true) return
        prepare(chapterIndex) { book ->
            val plan = repository.preview(book, chapterIndex)
            update(book) { it.copy(pending = plan) }
        }
    }

    fun previewCharacters(progressBounded: Boolean, quick: Boolean = false) {
        if (mutable.value.characterTask?.active == true) return
        prepare(null) { book ->
            val plan = characters.preview(book, progressBounded, quick)
            update(book) { it.copy(pendingCharacters = plan) }
        }
    }

    private fun prepare(chapterIndex: Int?, block: suspend (Long) -> Unit) {
        if (previewJob?.isActive == true) return
        val book = mutable.value.bookId
        update(book) { it.copy(previewingChapter = chapterIndex, preparingCharacters = chapterIndex == null,
            pending = null, pendingCharacters = null, error = null) }
        previewJob = viewModelScope.launch {
            try { block(book) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { update(book) { it.copy(error = error.message ?: "无法准备生成") } }
            finally { update(book) { it.copy(previewingChapter = null, preparingCharacters = false) } }
        }
    }

    /** 只看任务进度、不读书籍资料：阅读页的进度球用它，开销与目录弹层是否打开无关。 */
    fun characterTask(bookId: Long): kotlinx.coroutines.flow.Flow<KnowledgeTaskState?> =
        runner.states.map { it[KnowledgeTaskKey(bookId)] }.distinctUntilChanged()

    fun dismissPreview() { mutable.update { it.copy(pending = null, pendingCharacters = null) } }
    fun generate() { mutable.value.pending?.let(runner::generate); dismissPreview() }
    fun generateCharacters() { mutable.value.pendingCharacters?.let(runner::generateCharacters); dismissPreview() }
    fun cancel(chapterIndex: Int) { runner.stop(mutable.value.bookId, chapterIndex) }
    fun cancelCharacters() { runner.stop(mutable.value.bookId) }

    fun delete(chapterIndex: Int) = localAction { book -> repository.delete(book, chapterIndex) }
    fun deleteCharacters() = localAction { book -> characters.delete(book) }
    fun saveCharacter(originalIdentity: String?, name: String, description: String) = localAction { book ->
        characters.saveCharacter(book, originalIdentity, name, description)
    }
    fun saveCharacterCard(card: ExtractedCharacterCard) = localAction {
        personas.save(com.mozhi.reader.core.database.entity.PersonaEntity(
            name = card.name, personality = card.description,
            subtitle = context.getString(com.mozhi.reader.R.string.characters_extracted_subtitle), isRoleplay = true,
            createdAt = System.currentTimeMillis()
        ))
        mutable.update { it.copy(error = context.getString(com.mozhi.reader.R.string.characters_saved_as_companion)) }
    }
    /** 把人物资料里的姓名、别名与性别推进有声书选角，已有音色和手动修改会保留。 */
    fun syncCharactersToAudiobook() = localAction { book ->
        val people = mutable.value.characters.saved?.guide?.characters.orEmpty()
        if (people.isEmpty()) {
            mutable.update { it.copy(error = context.getString(com.mozhi.reader.R.string.characters_sync_empty)) }
            return@localAction
        }
        audiobook.replaceRoles(book, people.mapIndexed { index, person ->
            AudiobookRoleEntity(
                bookId = book,
                name = person.name,
                aliases = person.aliases.joinToString(","),
                kind = AudiobookRoleKind.CHARACTER.name,
                gender = when {
                    person.dossier?.gender?.contains("\u5973") == true -> "FEMALE"
                    person.dossier?.gender?.contains("\u7537") == true -> "MALE"
                    else -> "UNSPECIFIED"
                },
                sortOrder = index + 1
            )
        }, overwriteUserMetadata = true, pruneMissingCharacters = true)
        mutable.update {
            it.copy(error = context.getString(com.mozhi.reader.R.string.characters_sync_done, people.size))
        }
    }
    fun locate(entry: ChapterKnowledgeEntity, fact: KnowledgeFact) = localAction { locations.send(repository.locate(entry, fact)) }
    fun locateCharacter(entry: BookCharacterGuideEntity, evidence: CharacterEvidence) = localAction { locations.send(characters.locate(entry, evidence)) }
    fun locateAnchor(entry: BookCharacterGuideEntity, anchor: SourceAnchor) = localAction { locations.send(characters.locate(entry, anchor)) }

    private fun localAction(block: suspend (Long) -> Unit) {
        val book = mutable.value.bookId
        viewModelScope.launch {
            try { block(book) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { update(book) { it.copy(error = error.message ?: "操作失败，请重试") } }
        }
    }

    private fun update(bookId: Long, transform: (KnowledgeUiState) -> KnowledgeUiState) {
        mutable.update { if (it.bookId == bookId) transform(it) else it }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
