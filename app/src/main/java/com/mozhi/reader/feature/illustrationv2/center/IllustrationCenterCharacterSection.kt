package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.illustration.vision.DnaCharacter
import com.mozhi.reader.core.illustration.vision.VisionMemoryCategory
import com.mozhi.reader.core.illustration.vision.VisionMemoryEntry
import com.mozhi.reader.core.illustration.vision.detectCharacterDnaConflicts
import com.mozhi.reader.core.illustration.vision.suggestAliasMerges
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import com.mozhi.reader.feature.reader.characters.appearanceNeedsLock
import java.io.File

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
    var roleFilter by rememberSaveable { mutableStateOf(0) }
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.error != null) item {
            Text(state.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(stringResource(R.string.i18n_cleanup_tab_characters) to state.characters.size, stringResource(R.string.i18n_cleanup_tab_outfits) to state.outfits.size, stringResource(R.string.i18n_cleanup_tab_visual_memory) to memory.entries.size)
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
            val protagonistCount = state.characters.count { state.roles[it.name.trim()] == CharacterRole.PROTAGONIST }
            val supportingCount = state.characters.count { state.roles[it.name.trim()] == CharacterRole.SUPPORTING }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    stringResource(R.string.iv2_center_character_role_all, state.characters.size) to 0,
                    stringResource(R.string.iv2_center_character_role_protagonist, protagonistCount) to 1,
                    stringResource(R.string.iv2_center_character_role_supporting, supportingCount) to 2
                ).forEach { (label, index) ->
                    FilterChip(selected = roleFilter == index, onClick = { roleFilter = index },
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier.weight(1f).testTag("character-role-filter-$index"))
                }
                TextButton(enabled = state.ready && !state.busy && !state.classifyingRoles,
                    onClick = viewModel::classifyRoles,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.height(32.dp).testTag("character-role-classify")) {
                    Text(stringResource(if (state.classifyingRoles) R.string.iv2_center_character_role_classifying
                        else R.string.iv2_center_character_role_classify),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        item {
            var confirmAcceptAll by remember { mutableStateOf(false) }
            var lockAcceptedAppearance by remember { mutableStateOf(true) }
            val analysisSummary = buildString {
                append(if (state.analysis.analyzedThroughChapter >= 0) stringResource(R.string.i18n_cleanup_character_analyzed_through, state.analysis.analyzedThroughChapter + 1) else stringResource(R.string.i18n_cleanup_character_not_analyzed))
                if (state.pendingCount > 0) {
                    append(" · ")
                    append(stringResource(R.string.i18n_cleanup_character_analysis_paused))
                } else if (state.analysis.backlogChapters.isNotEmpty()) {
                    append(" · ")
                    append(stringResource(R.string.i18n_cleanup_character_analysis_backlog, state.analysis.backlogChapters.size))
                }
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
                                Text(stringResource(R.string.i18n_cleanup_ignore_all), style = MaterialTheme.typography.labelMedium)
                            }
                            FilledTonalButton(enabled = !state.busy,
                                onClick = {
                                    lockAcceptedAppearance = true
                                    if (state.suggestions.size > 1) confirmAcceptAll = true
                                    else viewModel.reviewAllSuggestions(true)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.height(32.dp).testTag("nai-suggestions-accept-all")) {
                                Text(stringResource(R.string.char_lock_accept_all_confirm),
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        state.suggestions.forEach { suggestion ->
                            SuggestionCard(suggestion, state.busy,
                                onReject = { viewModel.reviewSuggestion(suggestion.id, false) },
                                onAccept = { viewModel.reviewSuggestion(suggestion.id, true) })
                        }
                    }
                }
            }
            if (confirmAcceptAll) AlertDialog(
                onDismissRequest = { confirmAcceptAll = false },
                title = { Text(stringResource(R.string.char_lock_accept_all_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.char_lock_accept_all_message, state.suggestions.size))
                        if (state.suggestions.any { it.field == SuggestionFields.APPEARANCE }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = lockAcceptedAppearance,
                                    onCheckedChange = { lockAcceptedAppearance = it },
                                    enabled = !state.busy,
                                    modifier = Modifier.testTag("nai-suggestions-accept-all-lock"))
                                Text(stringResource(R.string.char_lock_accept_all_lock_option),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmAcceptAll = false
                        viewModel.reviewAllSuggestions(true, lockAcceptedAppearance)
                    }, modifier = Modifier.testTag("nai-suggestions-accept-all-confirm")) {
                        Text(stringResource(R.string.char_lock_accept_all_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmAcceptAll = false }) {
                        Text(stringResource(R.string.char_lock_cancel))
                    }
                })
        }
        item {
            val lockableCount = state.characters.count { appearanceNeedsLock(it) }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.nai_library_appearance), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                if (lockableCount > 0) {
                    OutlinedButton(enabled = state.ready && !state.busy,
                        onClick = { viewModel.lockAllAppearances() },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.height(32.dp).testTag("center-characters-lock-all")) {
                        Text(stringResource(R.string.char_lock_lock_all, lockableCount),
                            style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                OutlinedButton(enabled = state.ready && !state.busy,
                    onClick = { edit = CharacterEdit(false, null, "", "", true) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp).testTag("center-add-character")) {
                    Text(stringResource(R.string.iv2_center_characters_add),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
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
                    Text(stringResource(R.string.i18n_cleanup_character_dna_consistency), style = MaterialTheme.typography.titleSmall)
                    conflicts.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error) }
                    merges.forEach { suggestion ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.i18n_cleanup_character_merge_alias, suggestion.alias, suggestion.canonicalName),
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(enabled = !state.busy,
                                onClick = { viewModel.addAlias(suggestion.canonicalKey, suggestion.alias) },
                                modifier = Modifier.testTag("character-alias-merge-${suggestion.canonicalKey}-${suggestion.alias}")) {
                                Text(stringResource(R.string.i18n_cleanup_merge))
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
        val visibleCharacters = when (roleFilter) {
            1 -> state.characters.filter { state.roles[it.name.trim()] == CharacterRole.PROTAGONIST }
            2 -> state.characters.filter { state.roles[it.name.trim()] == CharacterRole.SUPPORTING }
            else -> state.characters
        }
        if (state.characters.isNotEmpty() && visibleCharacters.isEmpty()) item {
            Text(stringResource(R.string.iv2_center_character_role_empty), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(visibleCharacters, key = { "character-${it.characterKey}" }) { character ->
            CharacterCard(
                character = character,
                role = state.roles[character.name.trim()],
                chapterTitles = center.chapterTitles,
                looks = state.looks,
                busy = state.busy,
                onEdit = {
                    edit = CharacterEdit(false, character.characterKey, character.name,
                        character.appearance, character.appearanceLocked, character.aliases)
                },
                onAddLook = {
                    val latest = state.looks.filter { it.characterKey == character.characterKey }
                        .maxOfOrNull { it.sinceChapter }
                    val nextChapter = if (latest != null) latest + 2
                    else (character.sinceChapter + 1).coerceAtLeast(1)
                    lookEdit = LookEdit(character.characterKey, character.name, nextChapter.toString())
                },
                onDelete = { deletingCharacter = character.characterKey to character.name },
                onToggleLock = {
                    val locked = character.appearanceLocked && character.confirmed
                    if (character.appearance.isBlank()) {
                        edit = CharacterEdit(false, character.characterKey, character.name,
                            character.appearance, character.appearanceLocked, character.aliases)
                    } else {
                        viewModel.setAppearanceLocked(character.characterKey, !locked)
                    }
                },
                onEditLook = { lookSpec ->
                    lookEdit = LookEdit(character.characterKey, character.name,
                        (lookSpec.sinceChapter + 1).toString(), existing = lookSpec)
                },
                onDeleteLook = { deletingLookId = it }
            )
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
            OutfitCard(outfit, state.busy,
                onToggleEnabled = { viewModel.setOutfitEnabled(outfit.id, it) },
                onEdit = {
                    edit = CharacterEdit(true, outfit.id, outfit.name, outfit.description, outfit.enabled)
                },
                onDelete = { deletingOutfit = outfit })
        }
        }
        if (subTab == 2) {
            illustrationCenterMemoryItems(
                memory = memory,
                memoryViewModel = memoryViewModel,
                memoryCategory = memoryCategory,
                onCategoryChange = { memoryCategory = it; selectedMemory = emptySet() },
                memoryManage = memoryManage,
                onManageToggle = { memoryManage = it; selectedMemory = emptySet() },
                selectedMemory = selectedMemory,
                onSelectedMemoryChange = { selectedMemory = it },
                onAddMemory = { editingMemory = null; memoryDialog = true },
                onEditMemory = { editingMemory = it; if (it != null) memoryDialog = true },
                onDeleteMemory = { deletingMemory = it },
                onDeleteMemories = { deletingMemories = it }
            )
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
            title = { Text(stringResource(R.string.i18n_cleanup_delete_look)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_look_message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteLook(lookId); deletingLookId = null },
                    modifier = Modifier.testTag("character-look-delete-confirm")) {
                    Text(stringResource(R.string.i18n_cleanup_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingLookId = null }) { Text(stringResource(R.string.i18n_cleanup_cancel)) } })
    }
    deletingMemories.takeIf { it.isNotEmpty() }?.let { targets ->
        AlertDialog(onDismissRequest = { deletingMemories = emptyList() },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_selected_memories_title, targets.size)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_selected_memories_message)) },
            confirmButton = {
                TextButton(onClick = {
                    memoryViewModel?.delete(targets)
                    deletingMemories = emptyList(); selectedMemory = emptySet()
                }, modifier = Modifier.testTag("vision-memory-batch-delete-confirm")) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMemories = emptyList() }) { Text(stringResource(R.string.i18n_cleanup_cancel)) }
            })
    }
    deletingOutfit?.let { target ->
        AlertDialog(onDismissRequest = { deletingOutfit = null },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_outfit_title, target.name)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_outfit_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteOutfit(target.id); deletingOutfit = null
                }, modifier = Modifier.testTag("outfit-delete-confirm")) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingOutfit = null }) { Text(stringResource(R.string.i18n_cleanup_cancel)) } })
    }
    deletingCharacter?.let { (key, name) ->
        AlertDialog(onDismissRequest = { deletingCharacter = null },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_character_title, name)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_character_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCharacter(key); deletingCharacter = null
                }, modifier = Modifier.testTag("center-character-delete-confirm")) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingCharacter = null }) { Text(stringResource(R.string.i18n_cleanup_cancel)) } })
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