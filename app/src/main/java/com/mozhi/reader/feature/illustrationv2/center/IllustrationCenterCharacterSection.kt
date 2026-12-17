package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.illustration.vision.DnaCharacter
import com.mozhi.reader.core.illustration.vision.VisionMemoryCategory
import com.mozhi.reader.core.illustration.vision.VisionMemoryEntry
import com.mozhi.reader.feature.illustrationv2.FoldSection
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

private data class LookEdit(val characterKey: String, val name: String, val chapter: String, val existing: LookSpec? = null)

private fun aliasTokens(raw: String?): List<String> =
    raw.orEmpty().split('，', ',', '、', '；', ';').map { it.trim() }.filter { it.isNotEmpty() }

@Composable
internal fun IllustrationCenterCharacterSection(
    center: IllustrationCenterState,
    state: ReaderCharacterLibraryState,
    viewModel: ReaderCharacterLibraryViewModel,
    memory: VisionMemoryState = VisionMemoryState(),
    memoryViewModel: VisionMemoryViewModel? = null,
    analysisExpandSignal: Int = 0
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
    var deletingCharacter by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deletingOutfit by remember { mutableStateOf<StudioMaterialEntity?>(null) }
    var subTab by rememberSaveable { mutableStateOf(0) }
    var memoryCategory by remember { mutableStateOf<VisionMemoryCategory?>(null) }
    var memoryManage by remember { mutableStateOf(false) }
    var selectedMemory by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deletingMemories by remember { mutableStateOf<List<VisionMemoryEntry>>(emptyList()) }
    LaunchedEffect(center.bookId) { memoryViewModel?.open(center.bookId) }
    LaunchedEffect(state.busy, state.error, saving) {
        if (saving && !state.busy) {
            if (state.error == null) edit = null
            saving = false
        }
    }
    val filteredMemory = if (memoryCategory == null) memory.entries
        else memory.entries.filter { it.category == memoryCategory }
    val selectedEntries = memory.entries.filter { it.id in selectedMemory }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.error != null) item {
            Text(state.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("角色" to state.characters.size, "服装" to state.outfits.size, "视觉记忆" to memory.entries.size)
                    .forEachIndexed { index, (label, count) ->
                        FilterChip(selected = subTab == index, onClick = {
                            subTab = index
                            memoryManage = false
                            selectedMemory = emptySet()
                        }, label = { Text("$label $count") },
                            modifier = Modifier.weight(1f).testTag("center-char-tab-$index"))
                    }
            }
        }
        if (subTab == 0) {
        item {
            var confirmAcceptAll by remember { mutableStateOf(false) }
            val analysisSummary = buildString {
                append(if (state.analysis.analyzedThroughChapter >= 0) "已分析至第 ${state.analysis.analyzedThroughChapter + 1} 章" else "尚未分析")
                if (state.pendingCount > 0) append(" · 分析已暂停")
                else if (state.analysis.backlogChapters.isNotEmpty()) append(" · 积压 ${state.analysis.backlogChapters.size} 章")
            }
            FoldSection(title = stringResource(R.string.nai_analysis_title), summary = analysisSummary,
                count = state.pendingCount.takeIf { it > 0 }, initiallyExpanded = false,
                expandSignal = analysisExpandSignal,
                testTag = "character-analysis-section") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.pendingCount > 0) {
                        Text(stringResource(R.string.nai_analysis_paused, state.pendingCount),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    } else {
                        val status = state.analysisNote ?: if (state.analysis.analyzedThroughChapter >= 0)
                            stringResource(R.string.nai_analysis_status, state.analysis.analyzedThroughChapter + 1,
                                state.analysis.backlogChapters.size) else stringResource(R.string.nai_analysis_none)
                        Text(status, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(enabled = state.ready && !state.busy && !state.analyzing,
                            onClick = viewModel::checkAnalysis,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("nai-analysis-check")) {
                            Text(stringResource(R.string.nai_analysis_check), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (state.suggestions.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.iv2_center_characters_inbox, state.suggestions.size),
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f))
                            TextButton(enabled = !state.busy, onClick = { viewModel.reviewAllSuggestions(false) },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                modifier = Modifier.testTag("nai-suggestions-reject-all")) {
                                Text("全部忽略", style = MaterialTheme.typography.labelMedium)
                            }
                            FilledTonalButton(enabled = !state.busy,
                                onClick = { if (state.suggestions.size > 1) confirmAcceptAll = true else viewModel.reviewAllSuggestions(true) },
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.height(32.dp).testTag("nai-suggestions-accept-all")) {
                                Text("全部通过", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        state.suggestions.forEach { suggestion ->
                            SuggestionCard(suggestion, state.busy, viewModel)
                        }
                    }
                }
            }
            if (confirmAcceptAll) AlertDialog(
                onDismissRequest = { confirmAcceptAll = false },
                title = { Text("采纳全部建议？") },
                text = { Text("将采纳 ${state.suggestions.size} 条建议，并继续分析积压章节，可能产生文本模型费用。") },
                confirmButton = {
                    TextButton(onClick = { confirmAcceptAll = false; viewModel.reviewAllSuggestions(true) },
                        modifier = Modifier.testTag("nai-suggestions-accept-all-confirm")) { Text("全部通过") }
                },
                dismissButton = { TextButton(onClick = { confirmAcceptAll = false }) { Text("取消") } }
            )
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
            var menuOpen by remember(character.characterKey) { mutableStateOf(false) }
            val openLook = {
                val latest = state.looks.filter { it.characterKey == character.characterKey }
                    .maxOfOrNull { it.sinceChapter }
                val nextChapter = if (latest != null) latest + 2
                else (character.sinceChapter + 1).coerceAtLeast(1)
                lookEdit = LookEdit(character.characterKey, character.name, nextChapter.toString())
            }
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(character.name, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Box {
                            TextButton(enabled = !state.busy, onClick = { menuOpen = true },
                                modifier = Modifier.testTag("center-character-menu-${character.characterKey}")) {
                                Text("管理 ▾")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.iv2_center_characters_edit)) },
                                    onClick = {
                                        menuOpen = false
                                        edit = CharacterEdit(false, character.characterKey, character.name,
                                            character.appearance, character.appearanceLocked, character.aliases)
                                    })
                                DropdownMenuItem(text = { Text("添加造型") },
                                    onClick = { menuOpen = false; openLook() },
                                    modifier = Modifier.testTag("center-character-add-look-${character.characterKey}"))
                                DropdownMenuItem(
                                    text = { Text("删除角色", color = MaterialTheme.colorScheme.error) },
                                    onClick = { menuOpen = false; deletingCharacter = character.characterKey to character.name },
                                    modifier = Modifier.testTag("center-character-delete-${character.characterKey}"))
                            }
                        }
                    }
                    val aliases = aliasTokens(character.aliases)
                    if (aliases.isNotEmpty()) Text("别名：${aliases.joinToString("、")}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    Text(character.appearance.ifBlank { stringResource(R.string.nai_library_no_appearance) },
                        style = MaterialTheme.typography.bodySmall, maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    val timeline = lookTimeline(state.looks, character.characterKey)
                    if (timeline.isNotEmpty()) {
                        Text("造型时间线", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary)
                        timeline.forEach { point ->
                            val lookSpec = state.looks.firstOrNull { it.id == point.id }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("第 ${point.sinceChapter + 1} 章起 · ${point.natural.ifBlank { "（未填写）" }}" +
                                    if (point.referenceCount > 0) " · 参考图 ${point.referenceCount}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                if (lookSpec != null) TextButton(enabled = !state.busy,
                                    onClick = {
                                        lookEdit = LookEdit(character.characterKey, character.name,
                                            (lookSpec.sinceChapter + 1).toString(), existing = lookSpec)
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                    modifier = Modifier.testTag("character-look-edit-${point.id}")) { Text("编辑") }
                                TextButton(enabled = !state.busy && point.id.isNotBlank(),
                                    onClick = { deletingLookId = point.id },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                    modifier = Modifier.testTag("character-look-delete-${point.id}")) { Text("删除") }
                            }
                        }
                    }
                    Surface(shape = RoundedCornerShape(6.dp),
                        color = if (character.appearanceLocked) MaterialTheme.colorScheme.tertiaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(stringResource(if (character.appearanceLocked && character.confirmed)
                            R.string.nai_library_locked else R.string.nai_library_unlocked),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (character.appearanceLocked) MaterialTheme.colorScheme.onTertiaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
        }
        }
        if (subTab == 1) {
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
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(outfit.name, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Switch(checked = outfit.enabled, enabled = !state.busy,
                            onCheckedChange = { viewModel.setOutfitEnabled(outfit.id, it) },
                            modifier = Modifier.testTag("outfit-enabled-${outfit.id}"))
                    }
                    Text(outfit.description, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(enabled = !state.busy, onClick = {
                            edit = CharacterEdit(true, outfit.id, outfit.name, outfit.description, outfit.enabled)
                        }, contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("outfit-edit-${outfit.id}")) {
                            Text(stringResource(R.string.iv2_center_characters_edit))
                        }
                        TextButton(enabled = !state.busy, onClick = { deletingOutfit = outfit },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("outfit-delete-${outfit.id}")) {
                            Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        }
        if (subTab == 2) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.vision_memory_title), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                memory.extractNote?.let { Text(it, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary) }
                Text(stringResource(R.string.vision_memory_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = memoryViewModel != null && !memory.extracting,
                        onClick = { memoryViewModel?.extractFromRecentChapters() },
                        modifier = Modifier.weight(1f).testTag("vision-memory-extract")) {
                        Text(if (memory.extracting) "提取中…" else "从章节提取记忆", maxLines = 1)
                    }
                    OutlinedButton(enabled = memoryViewModel != null,
                        onClick = { editingMemory = null; memoryDialog = true },
                        modifier = Modifier.weight(1f).testTag("vision-memory-add")) {
                        Text(stringResource(R.string.vision_memory_add), maxLines = 1)
                    }
                }
            }
        }
        memory.error?.let { message -> item {
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = memoryCategory == null, onClick = {
                        memoryCategory = null; selectedMemory = emptySet()
                    }, label = { Text("全部") }, modifier = Modifier.testTag("vision-memory-filter-all"))
                    VisionMemoryCategory.entries.forEach { category ->
                        FilterChip(selected = memoryCategory == category, onClick = {
                            memoryCategory = category; selectedMemory = emptySet()
                        }, label = { Text(categoryLabel(category)) },
                            modifier = Modifier.testTag("vision-memory-filter-${category.name}"))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("共 ${filteredMemory.size} 条", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { memoryManage = !memoryManage; selectedMemory = emptySet() },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.testTag("vision-memory-manage-toggle")) {
                        Text(if (memoryManage) "完成" else "管理")
                    }
                }
                if (memoryManage) {
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("已选 ${selectedMemory.size}", style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f))
                            TextButton(enabled = selectedMemory.isNotEmpty() && memoryViewModel != null,
                                onClick = { memoryViewModel?.setEnabled(selectedEntries, true); selectedMemory = emptySet() },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                modifier = Modifier.testTag("vision-memory-batch-enable")) { Text("启用") }
                            TextButton(enabled = selectedMemory.isNotEmpty() && memoryViewModel != null,
                                onClick = { memoryViewModel?.setEnabled(selectedEntries, false); selectedMemory = emptySet() },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                modifier = Modifier.testTag("vision-memory-batch-disable")) { Text("停用") }
                            TextButton(enabled = selectedMemory.isNotEmpty(),
                                onClick = { deletingMemories = selectedEntries },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                modifier = Modifier.testTag("vision-memory-batch-delete")) {
                                Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
        if (filteredMemory.isEmpty()) item {
            Text(stringResource(R.string.vision_memory_empty), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(filteredMemory, key = { "memory-${it.id}" }) { entry ->
            val card: @Composable () -> Unit = {
                VisionMemoryCard(entry,
                    onToggleLock = { memoryViewModel?.setLocked(entry, !entry.locked) },
                    onToggleEnabled = { memoryViewModel?.setEnabled(entry, !entry.enabled) },
                    onEdit = { editingMemory = entry; memoryDialog = true },
                    onDelete = { deletingMemory = entry })
            }
            if (memoryManage) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = entry.id in selectedMemory,
                        onCheckedChange = {
                            selectedMemory = if (entry.id in selectedMemory) selectedMemory - entry.id
                            else selectedMemory + entry.id
                        },
                        modifier = Modifier.testTag("vision-memory-select-${entry.id}"))
                    Box(Modifier.weight(1f)) { card() }
                }
            } else card()
        }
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
    deletingMemories.takeIf { it.isNotEmpty() }?.let { targets ->
        AlertDialog(onDismissRequest = { deletingMemories = emptyList() },
            title = { Text("删除选中的 ${targets.size} 条视觉记忆？") },
            text = { Text("删除后这些记忆将不再作为世界书规则注入提示词，且无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    memoryViewModel?.delete(targets)
                    deletingMemories = emptyList(); selectedMemory = emptySet()
                }, modifier = Modifier.testTag("vision-memory-batch-delete-confirm")) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMemories = emptyList() }) { Text("取消") }
            })
    }
    deletingOutfit?.let { target ->
        AlertDialog(onDismissRequest = { deletingOutfit = null },
            title = { Text("删除服装「${target.name}」？") },
            text = { Text("删除后该服装不再用于后续生图，且无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteOutfit(target.id); deletingOutfit = null
                }, modifier = Modifier.testTag("outfit-delete-confirm")) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingOutfit = null }) { Text("取消") } })
    }
    deletingCharacter?.let { (key, name) ->
        AlertDialog(onDismissRequest = { deletingCharacter = null },
            title = { Text("删除角色「$name」？") },
            text = { Text("将同时移除该角色的造型时间线；已采用的插图与视觉记忆不受影响，且无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCharacter(key); deletingCharacter = null
                }, modifier = Modifier.testTag("center-character-delete-confirm")) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingCharacter = null }) { Text("取消") } })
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
    var natural by remember(edit) { mutableStateOf(edit.existing?.natural.orEmpty()) }
    var tags by remember(edit) { mutableStateOf(edit.existing?.tags.orEmpty()) }
    var selectedRefs by remember(edit) { mutableStateOf(edit.existing?.referenceIds.orEmpty()) }
    val isEdit = edit.existing != null
    val chapterIndex = chapter.toIntOrNull()
    val ownChapter = edit.existing?.let { it.sinceChapter + 1 }
    val overwrite = chapterIndex != null && chapterIndex != ownChapter && (chapterIndex - 1) in existingChapters
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text((if (isEdit) "编辑造型 · " else "新增造型 · ") + edit.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(chapter, { input -> chapter = input.filter(Char::isDigit).take(5) },
                    enabled = !busy && !isEdit, singleLine = true, label = { Text("起始章节（从 1 开始）") },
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
                        referenceOptions.take(18).forEachIndexed { index, art ->
                            val token = art.id.toString()
                            val chosen = token in selectedRefs
                            Surface(onClick = {
                                selectedRefs = if (chosen) selectedRefs - token
                                else if (selectedRefs.size < 3) selectedRefs + token else selectedRefs
                            }, enabled = !busy && (chosen || selectedRefs.size < 3), shape = RoundedCornerShape(10.dp),
                                color = if (chosen) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = androidx.compose.foundation.BorderStroke(
                                    if (chosen) 2.dp else 1.dp,
                                    if (chosen) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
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
                Text(if (overwrite) "覆盖该章造型" else if (isEdit) "保存修改" else "保存造型")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        })
}

@Composable
private fun SuggestionCard(suggestion: CharacterSuggestion, busy: Boolean,
    viewModel: ReaderCharacterLibraryViewModel) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("nai-suggestion-${suggestion.id}")) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(suggestion.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (suggestion.characterKey == null) Text(stringResource(R.string.nai_suggestion_new_character),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                Text(stringResource(if (suggestion.field == SuggestionFields.APPEARANCE)
                    R.string.nai_suggestion_field_appearance else R.string.nai_suggestion_field_description),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (suggestion.oldValue.isNotBlank()) Text(stringResource(R.string.nai_suggestion_old, suggestion.oldValue),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(suggestion.newValue, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.nai_suggestion_source, suggestion.sourceChapterStart + 1,
                    suggestion.sourceChapterEnd + 1), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(enabled = !busy, onClick = { viewModel.reviewSuggestion(suggestion.id, false) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp).testTag("nai-suggestion-reject-${suggestion.id}")) {
                    Text(stringResource(R.string.nai_suggestion_reject), style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(enabled = !busy, onClick = { viewModel.reviewSuggestion(suggestion.id, true) },
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(32.dp).testTag("nai-suggestion-accept-${suggestion.id}")) {
                    Text(stringResource(R.string.nai_suggestion_accept), style = MaterialTheme.typography.labelMedium)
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
        title = {
            Text(when {
                edit.outfit -> if (edit.id == null) "新增服装" else "编辑服装"
                else -> if (edit.id == null) "新增人物" else "编辑人物"
            })
        },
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
                onClick = { onSave(name, detail, enabled, aliases) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        })
}
