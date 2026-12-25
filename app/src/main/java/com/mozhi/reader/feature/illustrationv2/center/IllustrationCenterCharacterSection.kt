package com.mozhi.reader.feature.illustrationv2.center

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.feature.characters.CharacterPackExportDialog
import com.mozhi.reader.feature.characters.CharacterPackImportDialog
import com.mozhi.reader.feature.characters.UnifiedCharacterCard
import com.mozhi.reader.feature.characters.UnifiedCharacterCardRow
import com.mozhi.reader.feature.characters.UnifiedCharacterDetailSheet
import com.mozhi.reader.feature.characters.UnifiedCharacterHeader
import com.mozhi.reader.feature.characters.UnifiedCharacterHubViewModel
import com.mozhi.reader.feature.listen.PlayGeneratedPreview
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import com.mozhi.reader.feature.reader.characters.appearanceNeedsLock
import java.io.File

@Composable
internal fun IllustrationCenterCharacterSection(
    center: IllustrationCenterState,
    state: ReaderCharacterLibraryState,
    viewModel: ReaderCharacterLibraryViewModel,
    analysisExpandSignal: Int = 0,
    storyLookViewModel: CharacterStoryLookViewModel = hiltViewModel(),
    hubViewModel: UnifiedCharacterHubViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val storyLookState by storyLookViewModel.state.collectAsStateWithLifecycle()
    val hubState by hubViewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(center.bookId, center.chapterIndex) {
        storyLookViewModel.open(center.bookId, center.chapterIndex)
        if (center.hasBook) hubViewModel.open(center.bookId)
    }
    LaunchedEffect(state.characters, state.looks) {
        if (center.hasBook) hubViewModel.refresh()
    }
    PlayGeneratedPreview(hubState.previewPath, hubViewModel::consumePreview)

    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.iv2_center_need_book),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }

    var detailCard by remember { mutableStateOf<UnifiedCharacterCard?>(null) }
    var bindVoiceCard by remember { mutableStateOf<UnifiedCharacterCard?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var outfitEdit by remember { mutableStateOf<CharacterEdit?>(null) }
    var lookEdit by remember { mutableStateOf<LookEdit?>(null) }
    var deletingLookId by remember { mutableStateOf<String?>(null) }
    var deletingCard by remember { mutableStateOf<UnifiedCharacterCard?>(null) }
    var deletingOutfit by remember { mutableStateOf<StudioMaterialEntity?>(null) }
    var analysisSheetOpen by remember { mutableStateOf(false) }
    var storyLookSheetOpen by remember { mutableStateOf(false) }
    var outfitsSheetOpen by remember { mutableStateOf(false) }
    var importDialogOpen by remember { mutableStateOf(false) }
    var minorExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(analysisExpandSignal) {
        if (analysisExpandSignal > 0) analysisSheetOpen = true
    }

    val partition = remember(state.characters, state.roles) {
        partitionCharacterGroups(state.characters, state.roles)
    }
    val cardsByKey = remember(hubState.cards) { hubState.cards.associateBy { it.characterKey } }
    val primaryCards = remember(partition.primary, cardsByKey, hubState.cards) {
        val mapped = partition.primary.mapNotNull { cardsByKey[it.characterKey] }
        if (mapped.isNotEmpty() || hubState.cards.isEmpty()) mapped else hubState.cards.filterNot { it.isNarrator }
    }
    val minorCards = remember(partition.minor, cardsByKey) {
        partition.minor.mapNotNull { cardsByKey[it.characterKey] }
    }
    val pendingCount = state.suggestions.size
    val lockableCount = state.characters.count { appearanceNeedsLock(it) }

    LazyColumn(
        Modifier.fillMaxSize().testTag("center-characters-list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            UnifiedCharacterHeader(
                count = primaryCards.size + minorCards.size,
                pendingAnalysisCount = pendingCount,
                lockableCount = lockableCount,
                outfitCount = state.outfits.size,
                busy = state.busy || hubState.busy,
                onAddNew = { creatingNew = true },
                onExtractChapters = { hubViewModel.extractFromChapters() },
                onAutoFillVoices = { hubViewModel.autoFillFromVoicePool() },
                onImportPack = { importDialogOpen = true },
                onExportPack = { hubViewModel.exportPack() },
                onOpenAnalysis = { analysisSheetOpen = true },
                onOpenStoryLook = { storyLookSheetOpen = true },
                onLockAll = { viewModel.lockAllAppearances() },
                onOpenOutfits = { outfitsSheetOpen = true }
            )
        }

        (state.error ?: hubState.error)?.let { err ->
            item { Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        hubState.notice?.let { msg ->
            item { Text(msg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        }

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

        if (primaryCards.isEmpty() && minorCards.isEmpty()) item {
            Text(
                stringResource(R.string.sw_char_empty_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        }

        items(primaryCards, key = { "character-${it.characterKey}" }) { card ->
            UnifiedCharacterCardRow(
                card = card,
                onClick = { detailCard = card },
                onPreviewVoice = { hubViewModel.previewVoice(card.voiceEngine, card.voiceId) },
                onBindVoice = { bindVoiceCard = card }
            )
        }

        if (minorCards.isNotEmpty()) {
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
                            stringResource(R.string.sw_char_minor_fold, minorCards.size),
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
                items(minorCards, key = { "minor-${it.characterKey}" }) { card ->
                    UnifiedCharacterCardRow(
                        card = card,
                        onClick = { detailCard = card },
                        onPreviewVoice = { hubViewModel.previewVoice(card.voiceEngine, card.voiceId) }
                    )
                }
            }
        }
    }

    bindVoiceCard?.let { card ->
        com.mozhi.reader.feature.characters.UnifiedVoicePickerSheet(
            currentEngine = card.voiceEngine,
            currentVoiceId = card.voiceId,
            aiVoices = hubState.aiVoices,
            systemVoices = hubState.systemVoices,
            onPreview = hubViewModel::previewVoice,
            onSelect = { engine, voiceId ->
                bindVoiceCard = null
                hubViewModel.bindVoice(card, engine, voiceId)
            },
            onDismiss = { bindVoiceCard = null }
        )
    }
    if (creatingNew || detailCard != null) {
        val current = if (creatingNew) null else detailCard
        UnifiedCharacterDetailSheet(
            card = current,
            looks = hubState.looks,
            gallery = hubState.gallery.ifEmpty { center.gallery },
            chapterTitles = center.chapterTitles,
            aiVoices = hubState.aiVoices,
            systemVoices = hubState.systemVoices,
            storyLook = current?.let { storyLookState.patches[it.characterKey] },
            busy = hubState.busy,
            error = hubState.error,
            onDismiss = {
                creatingNew = false
                detailCard = null
            },
            onSave = { draft ->
                hubViewModel.saveCard(draft, center.chapterIndex) {
                    creatingNew = false
                    detailCard = null
                }
            },
            onDelete = current?.takeUnless { it.isNarrator }?.let { card -> { deletingCard = card } },
            onPreviewVoice = hubViewModel::previewVoice,
            onImportReferenceUri = hubViewModel::importReferenceUri,
            onResetStoryLook = current?.let { card -> { storyLookViewModel.clearForCharacter(card.characterKey) } },
            onAddLook = current?.let { card ->
                {
                    val latest = state.looks.filter { it.characterKey == card.characterKey }.maxOfOrNull { it.sinceChapter }
                    val nextChapter = if (latest != null) latest + 2 else (card.sinceChapter + 1).coerceAtLeast(1)
                    lookEdit = LookEdit(card.characterKey, card.name, nextChapter.toString())
                }
            },
            onDeleteLook = { deletingLookId = it }
        )
    }

    if (analysisSheetOpen) CharacterAnalysisBottomSheet(state, viewModel) { analysisSheetOpen = false }
    if (storyLookSheetOpen) CharacterStoryLookBottomSheet(
        state = storyLookState,
        onToggleAuto = storyLookViewModel::setAutoEnabled,
        onUpdateNow = storyLookViewModel::updateNow,
        onClearAll = storyLookViewModel::clearAll,
        onDismiss = { storyLookSheetOpen = false }
    )
    if (outfitsSheetOpen) CharacterOutfitsBottomSheet(
        state = state,
        chapterTitles = center.chapterTitles,
        onAddOutfit = { outfitEdit = CharacterEdit(true, null, "", "", true) },
        onEditOutfit = { outfitEdit = CharacterEdit(true, it.id, it.name, it.description, it.enabled) },
        onToggleOutfit = { outfit, enabled -> viewModel.setOutfitEnabled(outfit.id, enabled) },
        onDeleteOutfit = { deletingOutfit = it },
        onDismiss = { outfitsSheetOpen = false }
    )
    outfitEdit?.let { selected ->
        CharacterEditDialog(
            selected, state.busy, state.error,
            onDismiss = { if (!state.busy) outfitEdit = null },
            onSave = { name, detail, enabled, _ ->
                viewModel.saveOutfit(selected.id, name, detail, enabled)
                outfitEdit = null
            }
        )
    }
    deletingLookId?.let { lookId ->
        AlertDialog(
            onDismissRequest = { deletingLookId = null },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_look)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_look_message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteLook(lookId); hubViewModel.refresh(); deletingLookId = null }) {
                    Text(stringResource(R.string.i18n_cleanup_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingLookId = null }) { Text(stringResource(R.string.i18n_cleanup_cancel)) } }
        )
    }
    deletingOutfit?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingOutfit = null },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_outfit_title, target.name)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_outfit_message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteOutfit(target.id); deletingOutfit = null }) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingOutfit = null }) { Text(stringResource(R.string.i18n_cleanup_cancel)) } }
        )
    }
    deletingCard?.let { card ->
        AlertDialog(
            onDismissRequest = { deletingCard = null },
            title = { Text(stringResource(R.string.sw_detail_delete_title, card.name)) },
            text = { Text(stringResource(R.string.sw_detail_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    hubViewModel.deleteCard(card) { deletingCard = null; detailCard = null }
                }) {
                    Text(stringResource(R.string.sw_action_confirm_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingCard = null }) { Text(stringResource(R.string.sw_action_cancel)) } }
        )
    }
    if (importDialogOpen) {
        CharacterPackImportDialog(onImport = hubViewModel::importPack, onDismiss = { importDialogOpen = false })
    }
    hubState.exportedPackJson?.let { exported ->
        CharacterPackExportDialog(
            jsonText = exported,
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("MoRead Characters", exported))
                hubViewModel.dismissExportPack()
            },
            onDismiss = hubViewModel::dismissExportPack
        )
    }
    lookEdit?.let { selected ->
        LookEditDialog(
            selected, state.busy, state.error,
            existingChapters = state.looks.filter { it.characterKey == selected.characterKey }.map { it.sinceChapter }.toSet(),
            referenceOptions = center.gallery.filter { it.imagePath.isNotBlank() && File(it.imagePath).isFile },
            onDismiss = { if (!state.busy) lookEdit = null },
            onSave = { chapter, natural, tags, refs ->
                viewModel.saveLook(selected.characterKey, selected.name, chapter, natural, tags, refs)
                hubViewModel.refresh()
                lookEdit = null
            }
        )
    }
}
