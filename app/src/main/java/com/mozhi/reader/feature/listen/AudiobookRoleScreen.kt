package com.mozhi.reader.feature.listen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.library.AudiobookEnginePolicy
import com.mozhi.reader.feature.characters.CharacterPackExportDialog
import com.mozhi.reader.feature.characters.CharacterPackImportDialog
import com.mozhi.reader.feature.characters.UnifiedCharacterCard
import com.mozhi.reader.feature.characters.UnifiedCharacterCardRow
import com.mozhi.reader.feature.characters.UnifiedCharacterDetailSheet
import com.mozhi.reader.feature.characters.UnifiedCharacterHeader
import com.mozhi.reader.feature.characters.UnifiedCharacterHubViewModel
import com.mozhi.reader.ui.theme.MoReadTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudiobookRoleScreen(
    onBack: () -> Unit,
    onContinue: (Long, Int) -> Unit,
    focusName: String? = null,
    viewModel: AudiobookRoleViewModel = hiltViewModel(),
    hubViewModel: UnifiedCharacterHubViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val roleState by viewModel.uiState.collectAsStateWithLifecycle()
    val hubState by hubViewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel.bookId) {
        if (viewModel.bookId > 0L) hubViewModel.open(viewModel.bookId)
    }

    var detailTarget by remember { mutableStateOf<UnifiedCharacterCard?>(null) }
    var bindVoiceTarget by remember { mutableStateOf<UnifiedCharacterCard?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var deletingCard by remember { mutableStateOf<UnifiedCharacterCard?>(null) }
    var importDialogOpen by remember { mutableStateOf(false) }
    var policyDialogOpen by remember { mutableStateOf(false) }
    var focusHandled by remember(focusName) { mutableStateOf(false) }

    PlayGeneratedPreview(hubState.previewPath, hubViewModel::consumePreview)
    PlayGeneratedPreview(roleState.previewPath, viewModel::consumePreview)

    LaunchedEffect(focusName, hubState.cards) {
        val target = focusName?.trim()?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        if (focusHandled || hubState.cards.isEmpty()) return@LaunchedEffect
        val matched = hubState.cards.firstOrNull { card ->
            card.name == target || card.aliases.split(',', '，', '、').any { it.trim() == target }
        }
        if (matched != null) {
            detailTarget = matched
            focusHandled = true
        }
    }

    val narrators = hubState.cards.filter { it.isNarrator }
    val characters = hubState.cards.filterNot { it.isNarrator }

    AudiobookPage(
        title = stringResource(R.string.sw_book_detail_roles_button),
        subtitle = roleState.book?.title,
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                UnifiedCharacterHeader(
                    count = characters.size,
                    pendingAnalysisCount = 0,
                    lockableCount = 0,
                    outfitCount = 0,
                    busy = hubState.busy,
                    onAddNew = { creatingNew = true },
                    onExtractChapters = { hubViewModel.extractFromChapters() },
                    onAutoFillVoices = { hubViewModel.autoFillFromVoicePool() },
                    onImportPack = { importDialogOpen = true },
                    onExportPack = { hubViewModel.exportPack() },
                    onOpenEnginePolicy = { policyDialogOpen = true }
                )
            }
            hubState.notice?.let { msg ->
                item {
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
            hubState.error?.let { msg ->
                item {
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            if (hubState.cards.isEmpty()) {
                item {
                    AudiobookCard {
                        Text(
                            stringResource(R.string.sw_char_empty_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        AudiobookHint(stringResource(R.string.sw_char_empty_hint))
                    }
                }
            } else {
                if (narrators.isNotEmpty()) {
                    item { AudiobookSectionTitle(stringResource(R.string.sw_char_section_narrator)) }
                    items(narrators, key = { "narrator-${it.characterKey}" }) { card ->
                        UnifiedCharacterCardRow(
                            card = card,
                            onClick = { detailTarget = card },
                            onPreviewVoice = { hubViewModel.previewVoice(card.voiceEngine, card.voiceId) },
                            onBindVoice = { bindVoiceTarget = card }
                        )
                    }
                }
                item {
                    AudiobookSectionTitle(
                        stringResource(R.string.sw_char_section_characters),
                        stringResource(R.string.sw_char_count, characters.size)
                    )
                }
                items(characters, key = { "char-${it.characterKey}" }) { card ->
                    UnifiedCharacterCardRow(
                        card = card,
                        onClick = { detailTarget = card },
                        onPreviewVoice = { hubViewModel.previewVoice(card.voiceEngine, card.voiceId) }
                    )
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onContinue(viewModel.bookId, roleState.book?.lastReadChapterIndex ?: 0) },
                        enabled = !hubState.busy,
                        shape = MoReadTokens.CapsuleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .navigationBarsPadding()
                    ) {
                        Text(stringResource(R.string.sw_char_next_script), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }

    bindVoiceTarget?.let { card ->
        com.mozhi.reader.feature.characters.UnifiedVoicePickerSheet(
            currentEngine = card.voiceEngine,
            currentVoiceId = card.voiceId,
            aiVoices = hubState.aiVoices,
            systemVoices = hubState.systemVoices,
            onPreview = hubViewModel::previewVoice,
            onSelect = { engine, voiceId ->
                bindVoiceTarget = null
                hubViewModel.bindVoice(card, engine, voiceId)
            },
            onDismiss = { bindVoiceTarget = null }
        )
    }
    if (creatingNew || detailTarget != null) {
        val currentCard = if (creatingNew) null else detailTarget
        UnifiedCharacterDetailSheet(
            card = currentCard,
            looks = hubState.looks,
            gallery = hubState.gallery,
            chapterTitles = emptyMap(),
            aiVoices = hubState.aiVoices,
            systemVoices = hubState.systemVoices,
            storyLook = currentCard?.let { hubState.storyLooks[it.characterKey] },
            busy = hubState.busy,
            error = hubState.error,
            onDismiss = {
                creatingNew = false
                detailTarget = null
            },
            onSave = { draft ->
                hubViewModel.saveCard(draft, roleState.book?.lastReadChapterIndex ?: 0) {
                    creatingNew = false
                    detailTarget = null
                }
            },
            onDelete = currentCard?.takeUnless { it.isNarrator }?.let { card ->
                { deletingCard = card }
            },
            onPreviewVoice = hubViewModel::previewVoice,
            onImportReferenceUri = hubViewModel::importReferenceUri,
            onDeleteLook = hubViewModel::deleteLook
        )
    }

    deletingCard?.let { card ->
        AlertDialog(
            onDismissRequest = { deletingCard = null },
            title = { Text(stringResource(R.string.sw_detail_delete_title, card.name)) },
            text = { Text(stringResource(R.string.sw_detail_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    hubViewModel.deleteCard(card) {
                        deletingCard = null
                        detailTarget = null
                    }
                }) {
                    Text(stringResource(R.string.sw_action_confirm_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingCard = null }) {
                    Text(stringResource(R.string.sw_action_cancel))
                }
            }
        )
    }

    if (importDialogOpen) {
        CharacterPackImportDialog(
            onImport = hubViewModel::importPack,
            onDismiss = { importDialogOpen = false }
        )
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

    if (policyDialogOpen) {
        AlertDialog(
            onDismissRequest = { policyDialogOpen = false },
            title = { Text(stringResource(R.string.sw_char_menu_engine_policy)) },
            text = {
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AudiobookEnginePolicy.entries
                        .filter { it != AudiobookEnginePolicy.CUSTOM }
                        .forEach { policy ->
                            TextButton(
                                onClick = {
                                    policyDialogOpen = false
                                    viewModel.applyPolicy(policy)
                                    hubViewModel.refresh()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(policy.label())
                            }
                        }
                }
            },
            confirmButton = {
                TextButton(onClick = { policyDialogOpen = false }) {
                    Text(stringResource(R.string.sw_action_close))
                }
            }
        )
    }
}
