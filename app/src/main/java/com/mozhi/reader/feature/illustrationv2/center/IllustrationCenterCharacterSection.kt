package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.illustration.vision.DnaCharacter
import com.mozhi.reader.core.illustration.vision.VisionMemoryEntry
import com.mozhi.reader.core.illustration.vision.detectCharacterDnaConflicts
import com.mozhi.reader.core.illustration.vision.lookTimeline
import com.mozhi.reader.core.illustration.vision.suggestAliasMerges
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import java.io.File

private data class CharacterEdit(
    val outfit: Boolean,
    val id: String?,
    val name: String,
    val detail: String,
    val enabled: Boolean,
    val aliases: String = ""
)

private data class LookEdit(val characterKey: String, val name: String, val chapter: String)

private fun aliasTokens(raw: String?): List<String> =
    raw.orEmpty().split('，', ',', '、', '；', ';').map { it.trim() }.filter { it.isNotEmpty() }

@Composable
internal fun IllustrationCenterCharacterSection(
    center: IllustrationCenterState,
    state: ReaderCharacterLibraryState,
    viewModel: ReaderCharacterLibraryViewModel,
    memory: VisionMemoryState = VisionMemoryState(),
    memoryViewModel: VisionMemoryViewModel? = null
) {
    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.iv2_center_need_book), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    var edit by remember { mutableStateOf<CharacterEdit?>(null) }
    var saving by remember { mutableStateOf(false) }
    var memoryDialog by remember { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<VisionMemoryEntry?>(null) }
    var deletingMemory by remember { mutableStateOf<VisionMemoryEntry?>(null) }
    var lookEdit by remember { mutableStateOf<LookEdit?>(null) }
    var deletingLookId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(center.bookId) { memoryViewModel?.open(center.bookId) }
    LaunchedEffect(state.busy, state.error, saving) {
        if (saving && !state.busy) {
            if (state.error == null) edit = null
            saving = false
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(stringResource(R.string.iv2_center_characters_title), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            if (state.error != null) Text(state.error, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.nai_analysis_title), style = MaterialTheme.typography.titleSmall)
                    if (state.analysis.analyzedThroughChapter >= 0) Text(
                        stringResource(R.string.nai_analysis_status, state.analysis.analyzedThroughChapter + 1,
                            state.analysis.backlogChapters.size), style = MaterialTheme.typography.bodySmall)
                    else Text(stringResource(R.string.nai_analysis_none), style = MaterialTheme.typography.bodySmall)
                    if (state.pendingCount > 0) Text(stringResource(R.string.nai_analysis_paused, state.pendingCount),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    state.analysisNote?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    TextButton(enabled = state.ready && !state.busy && !state.analyzing,
                        onClick = viewModel::checkAnalysis, modifier = Modifier.testTag("nai-analysis-check")) {
                        Text(stringResource(R.string.nai_analysis_check))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = memoryViewModel != null && !memory.extracting,
                            onClick = { memoryViewModel?.extractFromRecentChapters() },
                            modifier = Modifier.testTag("vision-memory-extract")) {
                            Text(if (memory.extracting) "提取中…" else "从章节提取视觉记忆")
                        }
                        OutlinedButton(enabled = memoryViewModel != null,
                            onClick = { editingMemory = null; memoryDialog = true },
                            modifier = Modifier.testTag("vision-memory-add")) {
                            Text(stringResource(R.string.vision_memory_add))
                        }
                    }
                }
            }
        }
        if (state.suggestions.isNotEmpty()) item {
            Text(stringResource(R.string.iv2_center_characters_inbox, state.suggestions.size),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        items(state.suggestions, key = { "suggestion-${it.id}" }) { suggestion ->
            SuggestionCard(suggestion, state.busy, viewModel)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.nai_library_appearance), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                OutlinedButton(enabled = state.ready && !state.busy,
                    onClick = { edit = CharacterEdit(false, null, "", "", true) },
                    modifier = Modifier.testTag("center-add-character")) {
                    Text(stringResource(R.string.iv2_center_characters_add))
                }
            }
        }
        val dnaCharacters = state.characters.map {
            DnaCharacter(it.characterKey, it.name, aliasTokens(it.aliases))
        }
        val conflicts = detectCharacterDnaConflicts(dnaCharacters)
        val merges = suggestAliasMerges(dnaCharacters).filter { suggestion ->
            val target = state.characters.firstOrNull { it.characterKey == suggestion.canonicalKey }
            val aliasOwner = state.characters.firstOrNull { it.name.trim() == suggestion.alias }
                ?: state.characters.firstOrNull { c -> aliasTokens(c.aliases).contains(suggestion.alias) }
            target != null && aliasOwner != null &&
                !aliasTokens(target.aliases).contains(suggestion.alias) &&
                aliasTokens(target.aliases).size < 12
        }
        if (conflicts.isNotEmpty() || merges.isNotEmpty()) item {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth().testTag("character-dna-suggestions")) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("角色 DNA 一致性", style = MaterialTheme.typography.titleSmall)
                    conflicts.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error) }
                    merges.forEach { suggestion ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("将「${suggestion.alias}」并入「${suggestion.canonicalName}」的别名",
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(enabled = !state.busy,
                                onClick = { viewModel.addAlias(suggestion.canonicalKey, suggestion.alias) },
                                modifier = Modifier.testTag("character-alias-merge-${suggestion.canonicalKey}-${suggestion.alias}")) {
                                Text("合并")
                            }
                        }
                    }
                }
            }
        }
        if (state.characters.isEmpty()) item {
            Text(stringResource(R.string.nai_library_empty_characters), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.characters, key = { "character-${it.characterKey}" }) { character ->
            Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(character.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(enabled = !state.busy, onClick = {
                            edit = CharacterEdit(false, character.characterKey, character.name,
                                character.appearance, character.appearanceLocked, character.aliases)
                        }) { Text(stringResource(R.string.iv2_center_characters_edit)) }
                        TextButton(enabled = !state.busy, onClick = {
                            val latest = state.looks.filter { it.characterKey == character.characterKey }
                                .maxOfOrNull { it.sinceChapter }
                            lookEdit = LookEdit(character.characterKey, character.name,
                                ((latest ?: character.sinceChapter) + 1).coerceAtLeast(1).toString())
                        }, modifier = Modifier.testTag("center-character-add-look-${character.characterKey}")) {
                            Text("造型")
                        }
                    }
                    val aliases = aliasTokens(character.aliases)
                    if (aliases.isNotEmpty()) Text("别名：${aliases.joinToString("、")}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    Text(character.appearance.ifBlank { stringResource(R.string.nai_library_no_appearance) },
                        style = MaterialTheme.typography.bodySmall)
                    val timeline = lookTimeline(state.looks, character.characterKey)
                    if (timeline.isNotEmpty()) {
                        Text("造型时间线", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary)
                        timeline.forEach { point ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("第 ${point.sinceChapter + 1} 章起 · ${point.natural.ifBlank { "（未填写）" }}" +
                                    if (point.referenceCount > 0) " · 参考图 ${point.referenceCount}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                TextButton(enabled = !state.busy && point.id.isNotBlank(),
                                    onClick = { deletingLookId = point.id },
                                    modifier = Modifier.testTag("character-look-delete-${point.id}")) { Text("删除") }
                            }
                        }
                    }
                    Text(stringResource(if (character.appearanceLocked && character.confirmed)
                        R.string.nai_library_locked else R.string.nai_library_unlocked),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (character.appearanceLocked) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.iv2_center_outfits_title), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                OutlinedButton(enabled = state.ready && !state.busy,
                    onClick = { edit = CharacterEdit(true, null, "", "", true) },
                    modifier = Modifier.testTag("center-add-outfit")) {
                    Text(stringResource(R.string.iv2_center_characters_add_outfit))
                }
            }
        }
        if (state.outfits.isEmpty()) item {
            Text(stringResource(R.string.nai_library_empty_outfits), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.outfits, key = { "outfit-${it.id}" }) { outfit ->
            Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(outfit.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(enabled = !state.busy, onClick = {
                            edit = CharacterEdit(true, outfit.id, outfit.name, outfit.description, outfit.enabled)
                        }) { Text(stringResource(R.string.iv2_center_characters_edit)) }
                    }
                    Text(outfit.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Text(stringResource(R.string.vision_memory_title), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            memory.extractNote?.let { Text(it, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary) }
            Text(stringResource(R.string.vision_memory_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        memory.error?.let { message -> item {
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        } }
        if (memory.entries.isEmpty()) item {
            Text(stringResource(R.string.vision_memory_empty), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(memory.entries, key = { "memory-${it.id}" }) { entry ->
            VisionMemoryCard(entry,
                onToggleLock = { memoryViewModel?.setLocked(entry, !entry.locked) },
                onToggleEnabled = { memoryViewModel?.setEnabled(entry, !entry.enabled) },
                onEdit = { editingMemory = entry; memoryDialog = true },
                onDelete = { deletingMemory = entry })
        }
    }
    if (memoryDialog) {
        VisionMemoryEditDialog(editingMemory, center.bookId,
            onDismiss = { memoryDialog = false },
            onSave = { entry -> memoryViewModel?.save(entry); memoryDialog = false })
    }
    deletingMemory?.let { entry ->
        AlertDialog(onDismissRequest = { deletingMemory = null },
            title = { Text(stringResource(R.string.vision_memory_delete_confirm, entry.name)) },
            confirmButton = {
                TextButton(onClick = { memoryViewModel?.delete(entry); deletingMemory = null },
                    modifier = Modifier.testTag("vision-memory-delete-confirm")) {
                    Text(stringResource(R.string.vision_memory_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMemory = null }) { Text(stringResource(R.string.common_close)) }
            })
    }
    edit?.let { selected ->
        CharacterEditDialog(selected, state.busy, state.error,
            onDismiss = { if (!state.busy) edit = null },
            onSave = { name, detail, enabled, aliases ->
                if (selected.outfit) viewModel.saveOutfit(selected.id, name, detail, enabled)
                else viewModel.saveCharacter(selected.id, name, detail, enabled, aliases)
                saving = true
            })
    }
    deletingLookId?.let { lookId ->
        AlertDialog(onDismissRequest = { deletingLookId = null },
            title = { Text("删除这段造型") },
            text = { Text("删除后该章节起的服装/外貌设定将不再用于生图，且无法恢复。") },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteLook(lookId); deletingLookId = null },
                    modifier = Modifier.testTag("character-look-delete-confirm")) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingLookId = null }) { Text("取消") } })
    }
    lookEdit?.let { selected ->
        LookEditDialog(selected, state.busy, state.error,
            existingChapters = state.looks.filter { it.characterKey == selected.characterKey }
                .map { it.sinceChapter }.toSet(),
            referenceOptions = center.gallery.filter { it.imagePath.isNotBlank() && File(it.imagePath).isFile },
            onDismiss = { if (!state.busy) lookEdit = null },
            onSave = { chapter, natural, tags, refs ->
                viewModel.saveLook(selected.characterKey, selected.name, chapter, natural, tags, refs)
                lookEdit = null
                saving = false
            })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookEditDialog(
    edit: LookEdit,
    busy: Boolean,
    error: String?,
    existingChapters: Set<Int>,
    referenceOptions: List<IllustrationEntity>,
    onDismiss: () -> Unit,
    onSave: (Int, String, String, String) -> Unit
) {
    var chapter by remember(edit) { mutableStateOf(edit.chapter) }
    var natural by remember(edit) { mutableStateOf("") }
    var tags by remember(edit) { mutableStateOf("") }
    var selectedRefs by remember(edit) { mutableStateOf(emptyList<String>()) }
    val chapterIndex = chapter.toIntOrNull()
    val overwrite = chapterIndex?.let { (it - 1) in existingChapters } == true
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("${edit.name} · 新增造型") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(chapter, { input -> chapter = input.filter(Char::isDigit).take(5) },
                    enabled = !busy, singleLine = true, label = { Text("起始章节（从 1 开始）") },
                    modifier = Modifier.testTag("character-look-chapter"))
                if (overwrite) {
                    Text("第 $chapterIndex 章起已有造型，保存将覆盖该章之后的旧设定。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(natural, { natural = it }, enabled = !busy, minLines = 3,
                    label = { Text("该阶段的服装 / 外貌描述") },
                    modifier = Modifier.testTag("character-look-natural"))
                OutlinedTextField(tags, { tags = it }, enabled = !busy, singleLine = true,
                    label = { Text("同框独立提示词标签（逗号分隔，可空）") },
                    modifier = Modifier.testTag("character-look-tags"))
                Text("角色参考图（最多 3 张，从图库选择）", style = MaterialTheme.typography.labelLarge)
                if (referenceOptions.isEmpty()) {
                    Text("图库暂无可用插图，先生成并保存插图后可在这里选用。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        referenceOptions.take(18).forEach { art ->
                            val token = art.id.toString()
                            val chosen = token in selectedRefs
                            Surface(onClick = {
                                selectedRefs = if (chosen) selectedRefs - token
                                else if (selectedRefs.size < 3) selectedRefs + token else selectedRefs
                            }, enabled = !busy && (chosen || selectedRefs.size < 3), shape = RoundedCornerShape(10.dp),
                                color = if (chosen) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.testTag("character-look-ref-$token")) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(4.dp)) {
                                    AsyncImage(model = File(art.imagePath), contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(60.dp).clip(RoundedCornerShape(8.dp)))
                                    Text("第 ${(art.chapterIndex ?: 0) + 1} 章" + if (chosen) " ✓" else "",
                                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && chapterIndex != null && chapterIndex >= 1 && natural.isNotBlank(),
                onClick = { onSave(chapterIndex!! - 1, natural, tags, selectedRefs.joinToString(",")) },
                modifier = Modifier.testTag("character-look-save")) {
                Text(if (overwrite) "覆盖该章造型" else stringResource(R.string.nai_library_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        })
}

@Composable
private fun SuggestionCard(suggestion: CharacterSuggestion, busy: Boolean,
    viewModel: ReaderCharacterLibraryViewModel) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(suggestion.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(stringResource(if (suggestion.field == SuggestionFields.APPEARANCE)
                    R.string.nai_suggestion_field_appearance else R.string.nai_suggestion_field_description),
                    style = MaterialTheme.typography.labelMedium)
            }
            if (suggestion.characterKey == null) Text(stringResource(R.string.nai_suggestion_new_character),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            if (suggestion.oldValue.isNotBlank()) Text(stringResource(R.string.nai_suggestion_old, suggestion.oldValue),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.nai_suggestion_new, suggestion.newValue),
                style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.nai_suggestion_source, suggestion.sourceChapterStart + 1,
                suggestion.sourceChapterEnd + 1), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = { viewModel.reviewSuggestion(suggestion.id, true) },
                    modifier = Modifier.testTag("nai-suggestion-accept-${suggestion.id}")) {
                    Text(stringResource(R.string.nai_suggestion_accept))
                }
                TextButton(enabled = !busy, onClick = { viewModel.reviewSuggestion(suggestion.id, false) },
                    modifier = Modifier.testTag("nai-suggestion-reject-${suggestion.id}")) {
                    Text(stringResource(R.string.nai_suggestion_reject))
                }
            }
        }
    }
}

@Composable
private fun CharacterEditDialog(edit: CharacterEdit, busy: Boolean, error: String?, onDismiss: () -> Unit,
    onSave: (String, String, Boolean, String) -> Unit) {
    var name by remember(edit) { mutableStateOf(edit.name) }
    var detail by remember(edit) { mutableStateOf(edit.detail) }
    var enabled by remember(edit) { mutableStateOf(edit.enabled) }
    var aliases by remember(edit) { mutableStateOf(edit.aliases) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(if (edit.outfit) R.string.nai_library_outfits else R.string.nai_library_appearance)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, enabled = !busy,
                    label = { Text(stringResource(R.string.nai_library_name)) }, singleLine = true)
                if (!edit.outfit) OutlinedTextField(aliases, { aliases = it }, enabled = !busy,
                    label = { Text("别名（用逗号分隔）") }, singleLine = true,
                    modifier = Modifier.testTag("character-edit-aliases"))
                OutlinedTextField(detail, { detail = it }, enabled = !busy, minLines = 4,
                    label = { Text(stringResource(if (edit.outfit) R.string.nai_library_outfit_detail else R.string.nai_library_fixed_detail)) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(enabled, { enabled = it }, enabled = !busy)
                    Text(stringResource(if (edit.outfit) R.string.nai_library_enabled else R.string.nai_library_confirm_lock))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && name.isNotBlank() && detail.isNotBlank(),
                onClick = { onSave(name, detail, enabled, aliases) }) { Text(stringResource(R.string.nai_library_save)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        })
}
