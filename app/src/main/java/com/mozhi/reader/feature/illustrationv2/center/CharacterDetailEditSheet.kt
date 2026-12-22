package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.lookTimeline
import com.mozhi.reader.ui.components.MoReadBottomSheet

/**
 * Full-featured character detail sheet opened when tapping any minimalist character card.
 * Consolidates Chinese/English appearance editing, outfit stripping, lock toggle, story-look
 * delta viewing/resetting, chapter look timeline, and character deletion.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CharacterDetailEditSheet(
    character: NovelWorkbenchCharacterEntity,
    looks: List<LookSpec>,
    chapterTitles: Map<Int, String>,
    storyLook: StoryLookPatch?,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (name: String, detail: String, locked: Boolean, aliases: String) -> Unit,
    onResetStoryLook: () -> Unit,
    onAddLook: () -> Unit,
    onEditLook: (LookSpec) -> Unit,
    onDeleteLook: (String) -> Unit,
    onDeleteCharacter: () -> Unit
) {
    MoReadBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        CharacterDetailEditContent(
            character = character,
            looks = looks,
            chapterTitles = chapterTitles,
            storyLook = storyLook,
            busy = busy,
            error = error,
            onDismiss = onDismiss,
            onSave = onSave,
            onResetStoryLook = onResetStoryLook,
            onAddLook = onAddLook,
            onEditLook = onEditLook,
            onDeleteLook = onDeleteLook,
            onDeleteCharacter = onDeleteCharacter
        )
    }
}

@Composable
internal fun CharacterDetailEditContent(
    character: NovelWorkbenchCharacterEntity,
    looks: List<LookSpec> = emptyList(),
    chapterTitles: Map<Int, String> = emptyMap(),
    storyLook: StoryLookPatch? = null,
    busy: Boolean = false,
    error: String? = null,
    onDismiss: () -> Unit = {},
    onSave: (name: String, detail: String, locked: Boolean, aliases: String) -> Unit = { _, _, _, _ -> },
    onResetStoryLook: () -> Unit = {},
    onAddLook: () -> Unit = {},
    onEditLook: (LookSpec) -> Unit = {},
    onDeleteLook: (String) -> Unit = {},
    onDeleteCharacter: () -> Unit = {}
) {
    val parsed = remember(character.characterKey, character.appearance) {
        appearancePresentation(character.appearance)
    }
    var name by remember(character.characterKey) { mutableStateOf(character.name) }
    var aliases by remember(character.characterKey) { mutableStateOf(character.aliases) }
    var appearanceMain by remember(character.characterKey) { mutableStateOf(parsed.main) }
    var appearanceTags by remember(character.characterKey) { mutableStateOf(parsed.promptTags) }
    var locked by remember(character.characterKey) {
        mutableStateOf(character.appearanceLocked && character.confirmed)
    }
    var strippedNotice by remember(character.characterKey) { mutableStateOf(false) }
    val timeline = remember(looks, character.characterKey) { lookTimeline(looks, character.characterKey) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("character-detail-edit-sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = character.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, enabled = !busy) {
                Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
            }
        }

        // Lock toggle row
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !busy) { locked = !locked }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.v1394_char_sheet_lock_label), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.v1394_char_sheet_lock_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                Switch(checked = locked, onCheckedChange = { locked = it }, enabled = !busy, modifier = Modifier.testTag("char-detail-lock-switch"))
            }
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            enabled = !busy,
            singleLine = true,
            label = { Text(stringResource(R.string.nai_library_name)) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = aliases,
            onValueChange = { aliases = it },
            enabled = !busy,
            singleLine = true,
            label = { Text(stringResource(R.string.v1394_char_sheet_aliases)) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = appearanceMain,
            onValueChange = { appearanceMain = it; strippedNotice = false },
            enabled = !busy,
            minLines = 2,
            maxLines = 4,
            label = { Text(stringResource(R.string.v139_char_edit_appearance_zh)) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("char-detail-zh")
        )
        OutlinedTextField(
            value = appearanceTags,
            onValueChange = { appearanceTags = it; strippedNotice = false },
            enabled = !busy,
            minLines = 2,
            maxLines = 4,
            label = { Text(stringResource(R.string.v139_char_edit_tags_en)) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("char-detail-en")
        )

        OutlinedButton(
            enabled = !busy,
            onClick = {
                appearanceTags = NsfwPromptSanitizer.stripWardrobeTokens(appearanceTags, tags = true)
                appearanceMain = NsfwPromptSanitizer.stripWardrobeTokens(appearanceMain, tags = false)
                strippedNotice = true
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.testTag("char-detail-strip-outfit")
        ) {
            Icon(Icons.Outlined.AutoFixHigh, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.v139_char_edit_strip_outfit))
        }
        if (strippedNotice) {
            Text(stringResource(R.string.v139_char_edit_strip_done), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }

        // Story look delta card (if active)
        if (storyLook != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.v1394_char_sheet_story_look_title), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        val addText = storyLook.add.joinToString("、") { it.zh.ifBlank { it.en } }
                        val dropText = if (storyLook.drop.isEmpty()) "" else "-" + storyLook.drop.joinToString(", ")
                        val deltaSummary = listOf(storyLook.note.trim(), addText, dropText)
                            .filter(String::isNotBlank)
                            .joinToString(" · ")
                        if (deltaSummary.isNotBlank()) {
                            Text(deltaSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    TextButton(onClick = onResetStoryLook, enabled = !busy) {
                        Text(stringResource(R.string.v1394_char_sheet_story_look_reset))
                    }
                }
            }
        }

        // Chapter looks timeline
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.v1394_char_sheet_looks_title, timeline.size),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onAddLook, enabled = !busy, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(R.string.v1394_char_sheet_add_look), style = MaterialTheme.typography.labelMedium)
            }
        }
        timeline.forEach { point ->
            val lookSpec = looks.firstOrNull { it.id == point.id }
            var lookMenu by remember(point.id) { mutableStateOf(false) }
            val naturalText = point.natural.ifBlank { stringResource(R.string.i18n_cleanup_not_filled) }
            val titled = chapterTitleLabel(chapterTitles[point.sinceChapter])
            val rangeText = if (titled != null) stringResource(R.string.i18n_cleanup_character_look_range_titled, titled, naturalText)
            else stringResource(R.string.i18n_cleanup_character_look_range, point.sinceChapter + 1, naturalText)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(rangeText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box {
                    IconButton(onClick = { lookMenu = true }, enabled = !busy, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.MoreVert, null, Modifier.size(16.dp))
                    }
                    DropdownMenu(expanded = lookMenu, onDismissRequest = { lookMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.i18n_cleanup_edit)) }, enabled = lookSpec != null, onClick = { lookMenu = false; lookSpec?.let(onEditLook) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.i18n_cleanup_delete), color = MaterialTheme.colorScheme.error) }, onClick = { lookMenu = false; onDeleteLook(point.id) })
                    }
                }
            }
        }

        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDeleteCharacter, enabled = !busy, modifier = Modifier.testTag("char-detail-delete")) {
                Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.v1394_char_sheet_delete), color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.weight(1f))
            Button(
                enabled = !busy && name.isNotBlank(),
                onClick = {
                    val combined = listOf(appearanceMain.trim(), appearanceTags.trim())
                        .filter(String::isNotBlank)
                        .joinToString("\n")
                    onSave(name.trim(), combined, locked, aliases.trim())
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.heightIn(min = 44.dp).testTag("char-detail-save")
            ) {
                Text(stringResource(R.string.nai_library_save), fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.heightIn(min = 8.dp))
    }
}
