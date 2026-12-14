package com.mozhi.reader.feature.reader.stage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.visibleLook
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.datastore.StageTheme
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.ui.components.MoReadBottomSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val LocalStageCharacterEdit = staticCompositionLocalOf<(String) -> Unit> { {} }

internal fun stageCharacterFor(label: String, people: List<BookCharacter>): BookCharacter? {
    val exact = people.filter { it.identity == label || it.name == label }
    return if (exact.isNotEmpty()) exact.singleOrNull() else people.filter { label in it.aliases }.singleOrNull()
}

@Composable
internal fun StageCharacterHost(viewModel: StageViewModel, palette: StagePalette, onOpen: () -> Unit,
    onOpenAudiobookRoles: (Long, String) -> Unit = { _, _ -> }, content: @Composable () -> Unit) {
    val people by viewModel.characterPeople.collectAsStateWithLifecycle()
    val roles by viewModel.audiobookRoles.collectAsStateWithLifecycle()
    val voices by viewModel.availableTtsVoices.collectAsStateWithLifecycle()
    val looks by viewModel.characterLooks.collectAsStateWithLifecycle()
    val stage by viewModel.state.collectAsStateWithLifecycle()
    var label by remember { mutableStateOf<String?>(null) }
    var openLook by remember { mutableStateOf<String?>(null) }
    openLook?.let { key ->
        com.mozhi.reader.feature.illustration.ImageStudio(viewModel.bookId,
            com.mozhi.reader.feature.illustration.StudioEntry(
                page = com.mozhi.reader.feature.illustration.StudioPage.LOOK, characterKey = key),
            onDismiss = { openLook = null })
    }
    CompositionLocalProvider(LocalStageCharacterEdit provides { onOpen(); label = it }) { content() }
    label?.let { name ->
        StageCharacterEditor(
            label = name,
            people = people,
            onDismiss = { label = null },
            onSave = viewModel::saveStageCharacter,
            palette = palette,
            looks = looks,
            chapterIndex = stage.chapter?.index,
            roles = roles,
            voices = voices,
            onBindRole = { characterKey, roleId -> viewModel.bindStageVoice(characterKey, roleId) },
            onOpenLook = { openLook = it },
            onOpenAudiobookRoles = { key, name -> onOpenAudiobookRoles(viewModel.bookId, name.ifBlank { key }) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StageCharacterEditor(
    label: String,
    people: List<BookCharacter>,
    onDismiss: () -> Unit,
    onSave: suspend (String?, String, String, String?) -> Unit,
    palette: StagePalette = stagePalette(StageTheme.THEATER, readerPalette(ReaderTheme.DARK, true)),
    look: LookSpec? = null,
    chapterIndex: Int? = null,
    roles: List<AudiobookRoleEntity> = emptyList(),
    voices: List<TtsVoiceEntity> = emptyList(),
    onBindRole: suspend (String, Long?) -> Unit = { _, _ -> },
    looks: List<LookSpec> = emptyList(),
    onOpenLook: (String) -> Unit = {},
    onOpenAudiobookRoles: (String, String) -> Unit = { _, _ -> }
) {
    val matched = remember(label, people) { stageCharacterFor(label, people) }
    var chosen by remember(label) { mutableStateOf(matched) }
    var editing by remember(label) { mutableStateOf(matched != null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var tab by remember(label) { mutableIntStateOf(0) }
    var binding by remember { mutableStateOf(false) }
    var bindingFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    if (!editing) {
        StageCharacterSheet(palette, onDismiss) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.stage_character_choose, label), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.stage_character_choose_hint), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                people.forEach { person ->
                    TextButton(onClick = { chosen = person; editing = true }, modifier = Modifier.fillMaxWidth()) { Text(person.name) }
                }
                Button(onClick = { chosen = null; editing = true }) { Text(stringResource(R.string.stage_character_create)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.stage_character_close)) }
            }
        }
    } else {
        val person = chosen
        val currentLook = person?.identity?.let { key -> chapterIndex?.let { visibleLook(looks, key, it) } } ?: look
        var profileEditing by remember(label, person?.identity) { mutableStateOf(person == null) }
        var name by remember(label, person?.identity) { mutableStateOf(person?.name ?: label) }
        var description by remember(label, person?.identity) {
            mutableStateOf(person?.manualDescription ?: person?.dossier?.bio?.takeIf(String::isNotBlank)
                ?: person?.evidence?.joinToString("\n") { it.fact.text }.orEmpty())
        }
        val duplicate = people.any { it.identity != person?.identity &&
            (it.name.equals(name.trim(), true) || it.identity.equals(name.trim(), true)) }
        val boundRole = person?.let { selected -> roles.singleOrNull { it.characterKey == selected.identity } }
        StageCharacterSheet(palette, { if (!saving && !binding) onDismiss() }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 720.dp).imePadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(stringResource(if (person == null) R.string.stage_character_new_title else R.string.stage_character_edit_title),
                    style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.stage_character_context, label), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                if (person != null) {
                    TabRow(selectedTabIndex = tab, modifier = Modifier.padding(top = 8.dp)) {
                        listOf(R.string.stage_character_tab_profile, R.string.stage_character_tab_look, R.string.stage_character_tab_voice)
                            .forEachIndexed { index, title -> Tab(selected = tab == index, onClick = { tab = index }, text = { Text(stringResource(title)) }) }
                    }
                }
                Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (tab) {
                        0 -> {
                            if (person != null && !profileEditing) {
                                StageCharacterProfile(person, description, { profileEditing = true })
                            } else {
                            OutlinedTextField(name, { name = it.take(80) }, label = { Text(stringResource(R.string.stage_character_name)) },
                                singleLine = true, isError = duplicate, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                supportingText = if (duplicate) ({ Text(stringResource(R.string.stage_character_duplicate)) }) else null,
                                modifier = Modifier.fillMaxWidth().testTag("stage-character-name"))
                            OutlinedTextField(description, { description = it.take(24_000) },
                                label = { Text(stringResource(R.string.stage_character_info)) }, minLines = 5,
                                modifier = Modifier.fillMaxWidth().testTag("stage-character-description"))
                            Text(stringResource(R.string.stage_character_preservation), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        1 -> {
                            Text(stringResource(R.string.stage_character_look_title), style = MaterialTheme.typography.titleMedium)
                            Text(chapterIndex?.let { stringResource(R.string.stage_character_look_chapter, it + 1) }
                                ?: stringResource(R.string.stage_character_look_unavailable), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (currentLook == null) {
                                Text(stringResource(R.string.stage_character_look_empty), style = MaterialTheme.typography.bodyMedium)
                            } else {
                                Text(currentLook.name, style = MaterialTheme.typography.titleSmall)
                                listOf(currentLook.natural, currentLook.tags).filter(String::isNotBlank).forEach {
                                    Text(it, style = MaterialTheme.typography.bodyMedium)
                                }
                                Text(stringResource(R.string.stage_character_look_reference_count, currentLook.referenceIds.size),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(stringResource(R.string.stage_character_look_reuse), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            person?.let { selected -> OutlinedButton(onClick = { onOpenLook(selected.identity) }) {
                                Text(stringResource(R.string.stage_character_open_look))
                            } }
                        }
                        else -> {
                            Text(stringResource(R.string.stage_character_voice_title), style = MaterialTheme.typography.titleMedium)
                            Text(boundRole?.let { role ->
                                val voice = voices.firstOrNull { it.voiceId == role.voiceId }
                                stringResource(R.string.stage_character_voice_current,
                                    role.name, voice?.displayName ?: role.voiceId.ifBlank { stringResource(R.string.stage_character_voice_none) })
                            } ?: stringResource(R.string.stage_character_voice_unbound), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.stage_character_voice_hint), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            roles.filter { it.kind == "CHARACTER" }.forEach { role ->
                                val voice = voices.firstOrNull { it.voiceId == role.voiceId }
                                val selected = role.characterKey == person?.identity
                                OutlinedButton(
                                    enabled = !binding && person != null,
                                    onClick = {
                                        val key = person?.identity ?: return@OutlinedButton
                                        binding = true
                                        bindingFailed = false
                                        scope.launch {
                                            try {
                                                onBindRole(key, if (selected) null else role.id)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                bindingFailed = true
                                            } finally { binding = false }
                                        }
                                    }, modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(if (selected) R.string.stage_character_voice_unbind else R.string.stage_character_voice_bind,
                                        role.name, voice?.displayName ?: role.voiceId.ifBlank { stringResource(R.string.stage_character_voice_none) }))
                                }
                            }
                            if (bindingFailed) Text(stringResource(R.string.stage_character_voice_save_failed), color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = { person?.let { onOpenAudiobookRoles(it.identity, it.name) } }, enabled = person != null) {
                                Text(stringResource(R.string.stage_character_voice_manage))
                            }
                        }
                    }
                }
                if (failed) Text(stringResource(R.string.stage_character_save_failed), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = !saving && !binding, onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                    if (tab == 0) Button(enabled = !saving && name.isNotBlank() && !duplicate, onClick = {
                        saving = true
                        failed = false
                        scope.launch {
                            try {
                                onSave(person?.identity, name.trim(), description.trim(), label.takeIf { person != null && matched == null })
                                onDismiss()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                failed = true
                            } finally {
                                saving = false
                            }
                        }
                    }) { Text(stringResource(R.string.stage_character_save)) }
                }
            }
        }
    }
}

@Composable
private fun StageCharacterProfile(person: BookCharacter, description: String, onEdit: () -> Unit) {
    val dossier = person.dossier
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(person.name, style = MaterialTheme.typography.headlineSmall)
                dossier?.tagline?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                person.aliases.takeIf { it.isNotEmpty() }?.let { aliases ->
                    Text(stringResource(R.string.stage_character_aliases, aliases.joinToString("、")),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                dossier?.gender?.takeIf(String::isNotBlank)?.let { Text(stringResource(R.string.stage_character_gender, it)) }
                dossier?.age?.takeIf(String::isNotBlank)?.let { Text(stringResource(R.string.stage_character_age, it)) }
                dossier?.identity?.takeIf(String::isNotBlank)?.let { Text(stringResource(R.string.stage_character_identity, it)) }
                Text(dossier?.bio?.takeIf(String::isNotBlank)?.let { description.ifBlank { it } }
                    ?: description.ifBlank { stringResource(R.string.stage_character_bio_empty) },
                    style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onEdit, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.stage_character_edit_profile))
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun StageCharacterSheet(palette: StagePalette, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    MoReadBottomSheet(onDismissRequest = onDismiss, containerColor = palette.slip.copy(alpha = 1f), contentColor = palette.ink) {
        StageSurfaceTheme(palette) { content() }
    }
}
