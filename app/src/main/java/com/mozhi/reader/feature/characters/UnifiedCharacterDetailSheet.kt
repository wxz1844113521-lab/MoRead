package com.mozhi.reader.feature.characters

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.lookTimeline
import com.mozhi.reader.core.speech.SystemTtsVoiceInfo
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedCharacterDetailSheet(
    card: UnifiedCharacterCard?,
    looks: List<LookSpec>,
    gallery: List<IllustrationEntity>,
    chapterTitles: Map<Int, String>,
    aiVoices: List<TtsVoiceEntity>,
    systemVoices: List<SystemTtsVoiceInfo>,
    storyLook: StoryLookPatch? = null,
    busy: Boolean = false,
    error: String? = null,
    onDismiss: () -> Unit,
    onSave: (UnifiedCharacterDraft) -> Unit,
    onDelete: (() -> Unit)? = null,
    onPreviewVoice: (engine: String, voiceId: String) -> Unit = { _, _ -> },
    onImportReferenceUri: (Uri, onImported: (String) -> Unit) -> Unit = { _, _ -> },
    onResetStoryLook: (() -> Unit)? = null,
    onAddLook: (() -> Unit)? = null,
    onDeleteLook: ((String) -> Unit)? = null,
    wardrobeEntry: CharacterWardrobeEntry? = null,
    wardrobeHandlingSignature: String? = null,
    onSelectWardrobeOutfit: ((characterKey: String, signature: String?) -> Unit)? = null,
    onDrawWardrobeOutfit: ((NovelPendingOutfit) -> Unit)? = null,
    visualAnchorPath: String? = null,
    onLockVisualAnchor: ((String) -> Unit)? = null,
    onClearVisualAnchor: (() -> Unit)? = null,
    onGenerateVisualAnchor: (() -> Unit)? = null
) {
    val wardrobe = rememberLiveWardrobeBinding(card, wardrobeEntry, wardrobeHandlingSignature, onSelectWardrobeOutfit, onDrawWardrobeOutfit)
    val anchor = rememberLiveAnchorBinding(card, visualAnchorPath, onLockVisualAnchor, onClearVisualAnchor)
    MoReadBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        UnifiedCharacterDetailContent(
            card, looks, gallery, chapterTitles, aiVoices, systemVoices, storyLook, busy, error,
            onDismiss, onSave, onDelete, onPreviewVoice, onImportReferenceUri, onResetStoryLook, onAddLook, onDeleteLook,
            wardrobe.entry, wardrobe.handlingSignature, wardrobe.onSelectOutfit, wardrobe.onDrawOutfit,
            anchor.anchorPath, anchor.onLockAnchor, anchor.onClearAnchor, anchor.onGenerateAnchor
        )
    }
    CharacterAnchorGeneratorDialogHost(binding = anchor, card = card)
}

/** Compact paper-ink character detail view with top-right text Save action and embedded wardrobe. */
@Composable
fun UnifiedCharacterDetailContent(
    card: UnifiedCharacterCard?,
    looks: List<LookSpec> = emptyList(),
    gallery: List<IllustrationEntity> = emptyList(),
    chapterTitles: Map<Int, String> = emptyMap(),
    aiVoices: List<TtsVoiceEntity> = emptyList(),
    systemVoices: List<SystemTtsVoiceInfo> = emptyList(),
    storyLook: StoryLookPatch? = null,
    busy: Boolean = false,
    error: String? = null,
    onDismiss: () -> Unit = {},
    onSave: (UnifiedCharacterDraft) -> Unit = {},
    onDelete: (() -> Unit)? = null,
    onPreviewVoice: (engine: String, voiceId: String) -> Unit = { _, _ -> },
    onImportReferenceUri: (Uri, onImported: (String) -> Unit) -> Unit = { _, _ -> },
    onResetStoryLook: (() -> Unit)? = null,
    onAddLook: (() -> Unit)? = null,
    onDeleteLook: ((String) -> Unit)? = null,
    wardrobeEntry: CharacterWardrobeEntry? = null,
    wardrobeHandlingSignature: String? = null,
    onSelectWardrobeOutfit: ((characterKey: String, signature: String?) -> Unit)? = null,
    onDrawWardrobeOutfit: ((NovelPendingOutfit) -> Unit)? = null,
    visualAnchorPath: String? = null,
    onLockVisualAnchor: ((String) -> Unit)? = null,
    onClearVisualAnchor: (() -> Unit)? = null,
    onGenerateVisualAnchor: (() -> Unit)? = null
) {
    val isNew = card == null
    val stateKey = card?.characterKey ?: "__new__"
    var name by remember(stateKey) { mutableStateOf(card?.name.orEmpty()) }
    var aliases by remember(stateKey) { mutableStateOf(card?.aliases.orEmpty()) }
    var gender by remember(stateKey) { mutableStateOf(card?.gender ?: CharacterCardMeta.GENDER_UNSPECIFIED) }
    var locked by remember(stateKey) { mutableStateOf(card?.appearanceLocked ?: true) }
    var permanent by remember(stateKey) { mutableStateOf(card?.permanentAppearance.orEmpty()) }
    var outfit by remember(stateKey) { mutableStateOf(card?.defaultOutfit.orEmpty()) }
    var outfitCleared by remember(stateKey) { mutableStateOf(card?.outfitCleared ?: false) }
    var outfitBackup by remember(stateKey) { mutableStateOf<String?>(null) }
    var refIds by remember(stateKey) { mutableStateOf(card?.referenceIds.orEmpty().take(3)) }
    var voiceEngine by remember(stateKey) { mutableStateOf(card?.voiceEngine ?: "AI") }
    var voiceId by remember(stateKey) { mutableStateOf(card?.voiceId.orEmpty()) }

    var genderWheelOpen by remember { mutableStateOf(false) }
    var timelineExpanded by remember(stateKey) { mutableStateOf(false) }
    var voicePickerOpen by remember { mutableStateOf(false) }
    var refSourceDialogOpen by remember { mutableStateOf(false) }
    var refGalleryOpen by remember { mutableStateOf(false) }
    var previewRefPath by remember { mutableStateOf<String?>(null) }
    val albumLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && refIds.size < CharacterCardMeta.MAX_REFERENCE_IMAGES) {
            onImportReferenceUri(uri) { savedPath ->
                refIds = (refIds + savedPath).distinct().take(CharacterCardMeta.MAX_REFERENCE_IMAGES)
            }
        }
    }

    val genderLabelUnspecified = stringResource(R.string.sw_detail_gender_unspecified)
    val genderLabelFemale = stringResource(R.string.sw_detail_gender_female)
    val genderLabelMale = stringResource(R.string.sw_detail_gender_male)
    val genderLabel = when (gender) {
        CharacterCardMeta.GENDER_FEMALE -> genderLabelFemale
        CharacterCardMeta.GENDER_MALE -> genderLabelMale
        else -> genderLabelUnspecified
    }
    val voiceDisplayName = resolveVoiceDisplayName(
        engine = voiceEngine,
        voiceId = voiceId,
        aiVoices = aiVoices,
        systemVoices = systemVoices,
        defaultLabel = stringResource(R.string.sw_char_voice_default),
        unboundLabel = stringResource(R.string.sw_char_voice_unbound)
    )
    val timeline = remember(looks, card?.characterKey) {
        if (card == null) emptyList() else lookTimeline(looks, card.characterKey)
    }

    val submitSave = {
        onSave(
            UnifiedCharacterDraft(
                characterKey = card?.characterKey,
                name = name.trim(),
                aliases = aliases.trim(),
                gender = gender,
                permanentAppearance = permanent.trim(),
                defaultOutfit = if (outfitCleared) "" else outfit.trim(),
                outfitCleared = outfitCleared,
                appearanceLocked = locked,
                referenceIds = refIds,
                voiceEngine = voiceEngine,
                voiceId = voiceId,
                audiobookRoleId = card?.audiobookRoleId
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("unified-char-detail-sheet")
    ) {
        // Compact top bar: Close | Title | Text "Save" button (frees bottom viewing space)
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Close, stringResource(R.string.sw_action_close), modifier = Modifier.size(20.dp))
            }
            Text(
                text = stringResource(if (isNew) R.string.sw_detail_new_title else R.string.sw_detail_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            TextButton(
                enabled = !busy && name.isNotBlank(),
                onClick = submitSave,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("unified-detail-save")
            ) {
                Text(
                    stringResource(R.string.sw_action_save),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        // Section 1: Identity & References (compact 3 slots + Name/Gender same row)
        PaperInkCard(title = stringResource(R.string.sw_detail_card_identity)) {
            if (card != null && !card.isNarrator) {
                val anchorCandidate = remember(refIds, gallery, card.primaryImagePath) {
                    refIds.firstNotNullOfOrNull { resolveReferenceImagePath(it, gallery) } ?: card.primaryImagePath
                }
                CharacterAnchorBadgeStrip(
                    anchorPath = visualAnchorPath, candidatePath = anchorCandidate, enabled = !busy,
                    onLock = onLockVisualAnchor, onClear = onClearVisualAnchor,
                    onPreviewImage = { previewRefPath = it }, onGenerate = onGenerateVisualAnchor
                )
            }
            ReferenceSlotRow(
                refIds = refIds,
                gallery = gallery,
                enabled = !busy,
                onAddClick = { refSourceDialogOpen = true },
                onPromote = { idx ->
                    val chosen = refIds.getOrNull(idx) ?: return@ReferenceSlotRow
                    refIds = listOf(chosen) + refIds.filterIndexed { i, _ -> i != idx }
                },
                onView = { path -> previewRefPath = path },
                onRemove = { idx -> refIds = refIds.filterIndexed { i, _ -> i != idx } }
            )
            Text(
                stringResource(R.string.sw_detail_ref_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.sw_detail_name_label)) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1.35f).testTag("unified-detail-name")
                )
                Surface(
                    onClick = { genderWheelOpen = true },
                    enabled = !busy,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.weight(0.95f).padding(top = 6.dp).heightIn(min = 52.dp).testTag("unified-detail-gender-row")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.sw_detail_gender_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            Text(
                                genderLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            Icons.Outlined.UnfoldMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            OutlinedTextField(
                value = aliases,
                onValueChange = { aliases = it },
                enabled = !busy,
                singleLine = true,
                label = { Text(stringResource(R.string.sw_detail_aliases_label)) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("unified-detail-aliases")
            )
            if (card?.isNarrator != true) {
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !busy) { locked = !locked }.padding(vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.sw_detail_lock_label), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text(stringResource(R.string.sw_detail_lock_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(checked = locked, onCheckedChange = { locked = it }, enabled = !busy)
                }
            }
        }

        // Section 2: Permanent Appearance (compact initial height)
        PaperInkCard(title = stringResource(R.string.sw_detail_card_permanent)) {
            OutlinedTextField(
                value = permanent,
                onValueChange = { permanent = it },
                enabled = !busy,
                minLines = 2,
                maxLines = 4,
                placeholder = { Text(stringResource(R.string.sw_detail_permanent_placeholder)) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("unified-detail-permanent")
            )
            Text(
                stringResource(R.string.sw_detail_permanent_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Section 3: Default Outfit (+ Clear/Undo + Collapsed Look Timeline)
        PaperInkCard(
            title = stringResource(R.string.sw_detail_card_outfit),
            trailing = {
                if (outfitCleared && outfitBackup != null) {
                    TextButton(
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp).testTag("unified-detail-outfit-undo"),
                        onClick = { outfit = outfitBackup.orEmpty(); outfitCleared = false }
                    ) { Text(stringResource(R.string.sw_detail_outfit_undo), style = MaterialTheme.typography.labelMedium) }
                } else {
                    TextButton(
                        enabled = !busy && (outfit.isNotBlank() || !outfitCleared),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp).testTag("unified-detail-outfit-clear"),
                        onClick = { outfitBackup = outfit; outfit = ""; outfitCleared = true }
                    ) {
                        Text(stringResource(R.string.sw_detail_outfit_clear), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        ) {
            OutlinedTextField(
                value = outfit,
                onValueChange = { outfit = it; if (it.isNotBlank()) outfitCleared = false },
                enabled = !busy,
                minLines = 1,
                maxLines = 3,
                placeholder = { Text(stringResource(R.string.sw_detail_outfit_placeholder)) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("unified-detail-outfit")
            )
            if (outfitCleared) {
                Text(stringResource(R.string.sw_detail_outfit_cleared_tip), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (storyLook != null && onResetStoryLook != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        storyLook.note.ifBlank { storyLook.add.joinToString("、") { it.zh.ifBlank { it.en } } },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onResetStoryLook, enabled = !busy, modifier = Modifier.height(28.dp)) {
                        Text(stringResource(R.string.sw_detail_story_delta_reset), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            CollapsibleLookTimelineSection(
                timeline = timeline, chapterTitles = chapterTitles, expanded = timelineExpanded,
                busy = busy, canAddLook = card != null,
                onToggle = { timelineExpanded = !timelineExpanded },
                onAddLook = onAddLook, onDeleteLook = onDeleteLook
            )
        }

        // Section 3.5: Book-wide Character Wardrobe (shared with Visual Novel & inline art)
        if (card != null && !card.isNarrator) {
            UnifiedCharacterWardrobeSection(
                entry = wardrobeEntry ?: card.wardrobeEntry,
                handlingSignature = wardrobeHandlingSignature,
                busy = busy,
                onSelectOutfit = onSelectWardrobeOutfit,
                onDrawOutfit = onDrawWardrobeOutfit,
                onPreviewImage = { path -> previewRefPath = path }
            )
        }

        // Section 4: Exclusive Voice (compact single-row entry + inline preview)
        PaperInkCard(title = stringResource(R.string.sw_detail_card_voice), showDivider = false) {
            Surface(
                onClick = { voicePickerOpen = true },
                enabled = !busy,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
                modifier = Modifier.fillMaxWidth().testTag("unified-detail-voice-row")
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        voiceDisplayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onPreviewVoice(voiceEngine, voiceId) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.VolumeUp, stringResource(R.string.sw_char_preview_voice), Modifier.size(18.dp))
                    }
                    Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }

        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
        if (!isNew && onDelete != null && card?.isNarrator != true) {
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.Start) {
                TextButton(onClick = onDelete, enabled = !busy, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.sw_detail_delete), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }

    if (genderWheelOpen) MoReadWheelPickerSheet(
        title = stringResource(R.string.sw_detail_gender_label),
        options = listOf(MoReadWheelOption(GENDER_VALUE_UNSPECIFIED, genderLabelUnspecified), MoReadWheelOption(GENDER_VALUE_FEMALE, genderLabelFemale), MoReadWheelOption(GENDER_VALUE_MALE, genderLabelMale)),
        selectedValue = genderCodeToInt(gender), onDismiss = { genderWheelOpen = false },
        onConfirm = { gender = genderIntToCode(it); genderWheelOpen = false }
    )
    if (voicePickerOpen) UnifiedVoicePickerSheet(voiceEngine, voiceId, aiVoices, systemVoices, onPreviewVoice, onSelect = { engine, id -> voiceEngine = engine; voiceId = id }, onDismiss = { voicePickerOpen = false })
    if (refSourceDialogOpen) ReferenceSourceChoiceDialog(
        onFromGallery = { refSourceDialogOpen = false; refGalleryOpen = true },
        onFromAlbum = { refSourceDialogOpen = false; albumLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onDismiss = { refSourceDialogOpen = false }
    )
    if (refGalleryOpen) ReferenceGalleryPickerDialog(gallery, refIds, onPick = { refIds = (refIds + it).distinct().take(CharacterCardMeta.MAX_REFERENCE_IMAGES) }, onDismiss = { refGalleryOpen = false })
    previewRefPath?.let { path -> ReferenceFullPreviewDialog(path) { previewRefPath = null } }
}
