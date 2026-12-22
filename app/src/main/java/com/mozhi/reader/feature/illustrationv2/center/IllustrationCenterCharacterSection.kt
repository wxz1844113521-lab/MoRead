package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import com.mozhi.reader.feature.reader.characters.appearanceNeedsLock
import java.io.File

internal data class CharacterListPartition(
    val primary: List<NovelWorkbenchCharacterEntity>,
    val minor: List<NovelWorkbenchCharacterEntity>
)

/**
 * Prioritizes characters with valid appearance descriptions (protagonists first, then locked),
 * folding empty/incomplete shells into the bottom minor section.
 */
internal fun partitionCharacterGroups(
    characters: List<NovelWorkbenchCharacterEntity>,
    roles: Map<String, CharacterRole>
): CharacterListPartition {
    val withAppearance = ArrayList<NovelWorkbenchCharacterEntity>()
    val incomplete = ArrayList<NovelWorkbenchCharacterEntity>()
    characters.forEach { ch ->
        if (ch.appearance.isBlank()) incomplete += ch else withAppearance += ch
    }
    val sortedPrimary = withAppearance.sortedWith(
        compareByDescending<NovelWorkbenchCharacterEntity> { roles[it.name.trim()] == CharacterRole.PROTAGONIST }
            .thenByDescending { it.appearanceLocked && it.confirmed }
            .thenByDescending { it.updatedAt }
    )
    return CharacterListPartition(primary = sortedPrimary, minor = incomplete)
}

@Composable
internal fun IllustrationCenterCharacterSection(
    center: IllustrationCenterState,
    state: ReaderCharacterLibraryState,
    viewModel: ReaderCharacterLibraryViewModel,
    analysisExpandSignal: Int = 0,
    storyLookViewModel: CharacterStoryLookViewModel = hiltViewModel()
) {
    val storyLookState by storyLookViewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(center.bookId, center.chapterIndex) {
        storyLookViewModel.open(center.bookId, center.chapterIndex)
    }
    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.iv2_center_need_book), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    var detailCharacterKey by remember { mutableStateOf<String?>(null) }
    var dialogEdit by remember { mutableStateOf<CharacterEdit?>(null) }
    var saving by remember { mutableStateOf(false) }
    var lookEdit by remember { mutableStateOf<LookEdit?>(null) }
    var deletingLookId by remember { mutableStateOf<String?>(null) }
    var deletingCharacter by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deletingOutfit by remember { mutableStateOf<StudioMaterialEntity?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var analysisSheetOpen by remember { mutableStateOf(false) }
    var storyLookSheetOpen by remember { mutableStateOf(false) }
    var outfitsSheetOpen by remember { mutableStateOf(false) }
    var minorExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(analysisExpandSignal) {
        if (analysisExpandSignal > 0) analysisSheetOpen = true
    }
    LaunchedEffect(state.busy, state.error, saving) {
        if (saving && !state.busy) {
            if (state.error == null) {
                dialogEdit = null
                detailCharacterKey = null
            }
            saving = false
        }
    }

    val partition = remember(state.characters, state.roles) {
        partitionCharacterGroups(state.characters, state.roles)
    }
    val pendingCount = state.suggestions.size
    val lockableCount = state.characters.count { appearanceNeedsLock(it) }

    LazyColumn(
        Modifier.fillMaxSize().testTag("center-characters-list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Minimalist single-row header: title + count on left, + and ··· menu on right
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.v1394_char_header_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.v1394_char_header_count, state.characters.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    enabled = state.ready && !state.busy,
                    onClick = { dialogEdit = CharacterEdit(false, null, "", "", true) },
                    modifier = Modifier.testTag("center-add-character")
                ) {
                    Icon(Icons.Outlined.Add, stringResource(R.string.v1394_char_menu_add))
                }
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.testTag("center-characters-more-menu")
                    ) {
                        Box {
                            Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.v1394_char_more_actions))
                            if (pendingCount > 0) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = 2.dp, y = (-2).dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.error)
                                )
                            }
                        }
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (pendingCount > 0) stringResource(R.string.v1394_char_menu_analysis_count, pendingCount)
                                    else stringResource(R.string.v1394_char_menu_analysis)
                                )
                            },
                            onClick = { menuOpen = false; analysisSheetOpen = true }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.v1394_char_menu_story_look)) },
                            onClick = { menuOpen = false; storyLookSheetOpen = true }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.v1394_char_menu_classify)) },
                            enabled = state.ready && !state.busy && !state.classifyingRoles,
                            onClick = { menuOpen = false; viewModel.classifyRoles() }
                        )
                        if (lockableCount > 0) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.v1394_char_menu_lock_all, lockableCount)) },
                                enabled = state.ready && !state.busy,
                                onClick = { menuOpen = false; viewModel.lockAllAppearances() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.v1394_char_menu_outfits, state.outfits.size)) },
                            onClick = { menuOpen = false; outfitsSheetOpen = true }
                        )
                    }
                }
            }
        }

        if (state.error != null) item {
            Text(state.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        // At most one light clickable notice when suggestions await review
        if (pendingCount > 0) item {
            Surface(
                onClick = { analysisSheetOpen = true },
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth().testTag("center-char-pending-notice")
            ) {
                Text(
                    stringResource(R.string.v1394_char_pending_notice, pendingCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        item { CharacterDnaAlerts(state, viewModel) }

        if (state.characters.isEmpty()) item {
            Text(stringResource(R.string.nai_library_empty_characters), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
        }

        // Primary character cards (valid appearances)
        items(partition.primary, key = { "character-${it.characterKey}" }) { character ->
            MinimalCharacterCard(
                character = character,
                role = state.roles[character.name.trim()],
                storyLook = storyLookState.patches[character.characterKey],
                onClick = { detailCharacterKey = character.characterKey }
            )
        }

        // Folded minor / incomplete characters
        if (partition.minor.isNotEmpty()) {
            item {
                Surface(
                    onClick = { minorExpanded = !minorExpanded },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().testTag("center-char-minor-toggle")
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.v1394_char_minor_fold, partition.minor.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            if (minorExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (minorExpanded) {
                items(partition.minor, key = { "minor-${it.characterKey}" }) { character ->
                    MinimalCharacterCard(
                        character = character,
                        role = state.roles[character.name.trim()],
                        storyLook = storyLookState.patches[character.characterKey],
                        onClick = { detailCharacterKey = character.characterKey }
                    )
                }
            }
        }
    }

    detailCharacterKey?.let { key ->
        val character = state.characters.firstOrNull { it.characterKey == key }
        if (character != null) {
            CharacterDetailEditSheet(
                character = character,
                looks = state.looks,
                chapterTitles = center.chapterTitles,
                storyLook = storyLookState.patches[key],
                busy = state.busy,
                error = state.error,
                onDismiss = { if (!state.busy) detailCharacterKey = null },
                onSave = { name, detail, locked, aliases ->
                    viewModel.saveCharacter(key, name, detail, locked, aliases)
                    saving = true
                },
                onResetStoryLook = { storyLookViewModel.clearForCharacter(key) },
                onAddLook = {
                    val latest = state.looks.filter { it.characterKey == key }.maxOfOrNull { it.sinceChapter }
                    val nextChapter = if (latest != null) latest + 2 else (character.sinceChapter + 1).coerceAtLeast(1)
                    lookEdit = LookEdit(key, character.name, nextChapter.toString())
                },
                onEditLook = { lookSpec ->
                    lookEdit = LookEdit(key, character.name, (lookSpec.sinceChapter + 1).toString(), existing = lookSpec)
                },
                onDeleteLook = { deletingLookId = it },
                onDeleteCharacter = { deletingCharacter = key to character.name }
            )
        }
    }

    if (analysisSheetOpen) {
        CharacterAnalysisBottomSheet(state, viewModel) { analysisSheetOpen = false }
    }
    if (storyLookSheetOpen) {
        CharacterStoryLookBottomSheet(
            state = storyLookState,
            onToggleAuto = storyLookViewModel::setAutoEnabled,
            onUpdateNow = storyLookViewModel::updateNow,
            onClearAll = storyLookViewModel::clearAll,
            onDismiss = { storyLookSheetOpen = false }
        )
    }
    if (outfitsSheetOpen) {
        CharacterOutfitsBottomSheet(
            state = state,
            chapterTitles = center.chapterTitles,
            onAddOutfit = { dialogEdit = CharacterEdit(true, null, "", "", true) },
            onEditOutfit = { dialogEdit = CharacterEdit(true, it.id, it.name, it.description, it.enabled) },
            onToggleOutfit = { outfit, enabled -> viewModel.setOutfitEnabled(outfit.id, enabled) },
            onDeleteOutfit = { deletingOutfit = it },
            onDismiss = { outfitsSheetOpen = false }
        )
    }
    dialogEdit?.let { selected ->
        CharacterEditDialog(selected, state.busy, state.error,
            onDismiss = { if (!state.busy) dialogEdit = null },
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
    deletingOutfit?.let { target ->
        AlertDialog(onDismissRequest = { deletingOutfit = null },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_outfit_title, target.name)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_outfit_message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteOutfit(target.id); deletingOutfit = null },
                    modifier = Modifier.testTag("outfit-delete-confirm")) {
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
                    viewModel.deleteCharacter(key)
                    deletingCharacter = null
                    detailCharacterKey = null
                }, modifier = Modifier.testTag("center-character-delete-confirm")) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingCharacter = null }) { Text(stringResource(R.string.i18n_cleanup_cancel)) } })
    }
    lookEdit?.let { selected ->
        LookEditDialog(selected, state.busy, state.error,
            existingChapters = state.looks.filter { it.characterKey == selected.characterKey }.map { it.sinceChapter }.toSet(),
            referenceOptions = center.gallery.filter { it.imagePath.isNotBlank() && File(it.imagePath).isFile },
            onDismiss = { if (!state.busy) lookEdit = null },
            onSave = { chapter, natural, tags, refs ->
                viewModel.saveLook(selected.characterKey, selected.name, chapter, natural, tags, refs)
                lookEdit = null
                saving = false
            })
    }
}

/**
 * Clean, quiet paper-ink character card: name + optional lead/locked light badge + 2-line
 * appearance summary + optional story-look delta chip. Tapping the card opens the edit sheet.
 */
@Composable
internal fun MinimalCharacterCard(
    character: NovelWorkbenchCharacterEntity,
    role: CharacterRole? = null,
    storyLook: StoryLookPatch? = null,
    onClick: () -> Unit = {}
) {
    val locked = character.appearanceLocked && character.confirmed
    val parsed = appearancePresentation(character.appearance)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("minimal-char-card-${character.characterKey}")
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    character.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (role == CharacterRole.PROTAGONIST) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            stringResource(R.string.iv2_center_character_role_badge_protagonist),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                if (locked) {
                    Icon(
                        Icons.Outlined.Lock,
                        contentDescription = stringResource(R.string.v133_character_lock_state_locked),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
                        modifier = Modifier.size(14.dp).testTag("minimal-char-locked-${character.characterKey}")
                    )
                }
                Spacer(Modifier.weight(1f))
                if (storyLook != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                    ) {
                        Text(
                            stringResource(R.string.v1394_char_story_delta_chip),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            val summary = parsed.main.ifBlank { parsed.promptTags }.ifBlank {
                stringResource(R.string.nai_library_no_appearance)
            }
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (character.appearance.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("minimal-char-summary-${character.characterKey}")
            )
        }
    }
}
