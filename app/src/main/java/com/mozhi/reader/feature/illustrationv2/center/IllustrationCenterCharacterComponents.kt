package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.lookTimeline

@Composable
internal fun CharacterCard(
    character: NovelWorkbenchCharacterEntity,
    looks: List<LookSpec>,
    busy: Boolean,
    onEdit: () -> Unit,
    onAddLook: () -> Unit,
    onDelete: () -> Unit,
    onToggleLock: () -> Unit,
    onEditLook: (LookSpec) -> Unit,
    onDeleteLook: (String) -> Unit,
    role: CharacterRole? = null,
    chapterTitles: Map<Int, String> = emptyMap(),
    storyLook: StoryLookPatch? = null,
    storyLookBusy: Boolean = false,
    onResetStoryLook: (() -> Unit)? = null
) {
    var menuOpen by remember(character.characterKey) { mutableStateOf(false) }
    val locked = character.appearanceLocked && character.confirmed
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(character.name, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (role != null) {
                    Surface(shape = RoundedCornerShape(6.dp),
                        color = if (role == CharacterRole.PROTAGONIST) MaterialTheme.colorScheme.tertiaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(stringResource(if (role == CharacterRole.PROTAGONIST)
                            R.string.iv2_center_character_role_badge_protagonist
                            else R.string.iv2_center_character_role_badge_supporting),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (role == CharacterRole.PROTAGONIST) MaterialTheme.colorScheme.onTertiaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                }
                TextButton(enabled = !busy, onClick = onToggleLock,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp).testTag("center-character-lock-${character.characterKey}")) {
                    Text(
                        stringResource(if (locked) R.string.char_lock_action_locked_tap_unlock
                        else R.string.char_lock_action_lock),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (locked) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.primary
                    )
                }
                Box {
                    TextButton(enabled = !busy, onClick = { menuOpen = true },
                        modifier = Modifier.testTag("center-character-menu-${character.characterKey}")) {
                        Text(stringResource(R.string.i18n_cleanup_manage_menu))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.iv2_center_characters_edit)) },
                            onClick = {
                                menuOpen = false
                                onEdit()
                            })
                        DropdownMenuItem(text = { Text(stringResource(R.string.i18n_cleanup_add_look)) },
                            onClick = {
                                menuOpen = false
                                onAddLook()
                            },
                            modifier = Modifier.testTag("center-character-add-look-${character.characterKey}"))
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.i18n_cleanup_delete_character), color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            },
                            modifier = Modifier.testTag("center-character-delete-${character.characterKey}"))
                    }
                }
            }
            val aliases = aliasTokens(character.aliases)
            if (storyLook != null && onResetStoryLook != null) {
                CharacterStoryLookBadge(
                    characterKey = character.characterKey,
                    patch = storyLook,
                    busy = storyLookBusy || busy,
                    onReset = onResetStoryLook
                )
            }
            if (aliases.isNotEmpty()) Text(stringResource(R.string.i18n_cleanup_aliases_line, aliases.joinToString("、")),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            Text(character.appearance.ifBlank { stringResource(R.string.nai_library_no_appearance) },
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val timeline = lookTimeline(looks, character.characterKey)
            if (timeline.isNotEmpty()) {
                Text(stringResource(R.string.i18n_cleanup_look_timeline), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary)
                timeline.forEach { point ->
                    val lookSpec = looks.firstOrNull { it.id == point.id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val naturalText = point.natural.ifBlank { stringResource(R.string.i18n_cleanup_not_filled) }
                        val referenceText = if (point.referenceCount > 0) " · " +
                            stringResource(R.string.i18n_cleanup_character_look_reference_images, point.referenceCount) else ""
                        val titled = chapterTitleLabel(chapterTitles[point.sinceChapter])
                        val rangeText = if (titled != null) stringResource(R.string.i18n_cleanup_character_look_range_titled,
                            titled, naturalText) + referenceText
                        else stringResource(R.string.i18n_cleanup_character_look_range, point.sinceChapter + 1, naturalText) + referenceText
                        Text(rangeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        if (lookSpec != null) TextButton(enabled = !busy,
                            onClick = { onEditLook(lookSpec) },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("character-look-edit-${point.id}")) { Text(stringResource(R.string.i18n_cleanup_edit)) }
                        TextButton(enabled = !busy && point.id.isNotBlank(),
                            onClick = { onDeleteLook(point.id) },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("character-look-delete-${point.id}")) { Text(stringResource(R.string.i18n_cleanup_delete)) }
                    }
                }
            }
            Surface(shape = RoundedCornerShape(6.dp),
                color = if (locked) MaterialTheme.colorScheme.tertiaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(stringResource(if (locked) R.string.nai_library_locked else R.string.nai_library_unlocked),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (locked) MaterialTheme.colorScheme.onTertiaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}

@Composable
internal fun OutfitCard(
    outfit: StudioMaterialEntity,
    busy: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(outfit.name, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(checked = outfit.enabled, enabled = !busy,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("outfit-enabled-${outfit.id}"))
            }
            Text(outfit.description, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = !busy, onClick = onEdit, contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("outfit-edit-${outfit.id}")) {
                    Text(stringResource(R.string.iv2_center_characters_edit))
                }
                TextButton(enabled = !busy, onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("outfit-delete-${outfit.id}")) {
                    Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
internal fun SuggestionCard(
    suggestion: CharacterSuggestion,
    busy: Boolean,
    onReject: () -> Unit,
    onAccept: () -> Unit
) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("nai-suggestion-${suggestion.id}")) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(suggestion.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (suggestion.characterKey == null) Text(stringResource(R.string.nai_suggestion_new_character),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.weight(1f))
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
                TextButton(enabled = !busy, onClick = onReject,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp).testTag("nai-suggestion-reject-${suggestion.id}")) {
                    Text(stringResource(R.string.nai_suggestion_reject), style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(enabled = !busy, onClick = onAccept,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(32.dp).testTag("nai-suggestion-accept-${suggestion.id}")) {
                    Text(
                        stringResource(if (suggestion.field == SuggestionFields.APPEARANCE)
                            R.string.char_lock_suggestion_accept_and_lock else R.string.nai_suggestion_accept),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}