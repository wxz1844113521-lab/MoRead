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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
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
                CharacterLockButton(
                    locked = locked,
                    busy = busy,
                    characterKey = character.characterKey,
                    onClick = onToggleLock
                )
                Box {
                    IconButton(enabled = !busy, onClick = { menuOpen = true },
                        modifier = Modifier.size(32.dp).testTag("center-character-menu-${character.characterKey}")) {
                        Icon(Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.v133_character_more_actions),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp))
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
            val appearance = appearancePresentation(character.appearance)
            if (character.appearance.isBlank()) {
                Text(stringResource(R.string.nai_library_no_appearance),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                Text(appearance.main, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("character-appearance-${character.characterKey}"))
                if (appearance.promptTags.isNotBlank()) {
                    Text(appearance.promptTags, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("character-appearance-tags-${character.characterKey}"))
                }
            }
            val timeline = lookTimeline(looks, character.characterKey)
            if (timeline.isNotEmpty()) {
                Text(stringResource(R.string.i18n_cleanup_look_timeline), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary)
                timeline.forEach { point ->
                    val lookSpec = looks.firstOrNull { it.id == point.id }
                    CharacterLookRow(
                        point = point,
                        lookSpec = lookSpec,
                        chapterTitles = chapterTitles,
                        busy = busy,
                        onEditLook = onEditLook,
                        onDeleteLook = onDeleteLook
                    )
                }
            }
        }
    }
}

@Composable
private fun CharacterLockButton(
    locked: Boolean,
    busy: Boolean,
    characterKey: String,
    onClick: () -> Unit
) {
    val tag = Modifier.height(32.dp).testTag("center-character-lock-$characterKey")
    if (locked) {
        Button(enabled = !busy, onClick = onClick,
            contentPadding = PaddingValues(horizontal = 10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary
            ),
            modifier = tag) {
            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.v133_character_lock_state_locked),
                style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    } else {
        OutlinedButton(enabled = !busy, onClick = onClick,
            contentPadding = PaddingValues(horizontal = 10.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = tag) {
            Icon(Icons.Outlined.LockOpen, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.char_lock_action_lock),
                style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun CharacterLookRow(
    point: com.mozhi.reader.core.illustration.vision.LookTimelinePoint,
    lookSpec: LookSpec?,
    chapterTitles: Map<Int, String>,
    busy: Boolean,
    onEditLook: (LookSpec) -> Unit,
    onDeleteLook: (String) -> Unit
) {
    var lookMenu by remember(point.id) { mutableStateOf(false) }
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).testTag("character-look-summary-${point.id}"))
        Box {
            IconButton(enabled = !busy, onClick = { lookMenu = true },
                modifier = Modifier.size(28.dp).testTag("character-look-menu-${point.id}")) {
                Icon(Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.v133_character_look_actions),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp))
            }
            DropdownMenu(expanded = lookMenu, onDismissRequest = { lookMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.i18n_cleanup_edit)) },
                    enabled = lookSpec != null,
                    onClick = {
                        lookMenu = false
                        lookSpec?.let(onEditLook)
                    },
                    modifier = Modifier.testTag("character-look-edit-${point.id}")
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.i18n_cleanup_delete), color = MaterialTheme.colorScheme.error) },
                    enabled = point.id.isNotBlank(),
                    onClick = {
                        lookMenu = false
                        onDeleteLook(point.id)
                    },
                    modifier = Modifier.testTag("character-look-delete-${point.id}")
                )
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
    group: CharacterSuggestionGroup,
    busy: Boolean,
    onReject: () -> Unit,
    onAccept: () -> Unit
) {
    val suggestion = group.primary
    val span = suggestionChapterSpan(suggestion.sourceChapterStart, suggestion.sourceChapterEnd)
    val sourceText = if (span.isSingle) stringResource(R.string.v133_suggestion_source_single, span.startChapter)
    else stringResource(R.string.nai_suggestion_source, span.startChapter, span.endChapter)
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("nai-suggestion-${suggestion.id}")) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(suggestion.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (suggestion.characterKey == null) Text(stringResource(R.string.nai_suggestion_new_character),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, maxLines = 1)
                if (group.duplicateCount > 1) {
                    Text(stringResource(R.string.v133_suggestion_duplicate_count, group.duplicateCount),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1, modifier = Modifier.testTag("nai-suggestion-duplicates-${suggestion.id}"))
                }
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
                Text(sourceText, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).testTag("nai-suggestion-source-${suggestion.id}"))
                TextButton(enabled = !busy, onClick = onReject,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp).testTag("nai-suggestion-reject-${suggestion.id}")) {
                    Text(stringResource(R.string.nai_suggestion_reject), style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(enabled = !busy, onClick = onAccept,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(32.dp).testTag("nai-suggestion-accept-${suggestion.id}")) {
                    Icon(Icons.Outlined.Check, contentDescription = null,
                        modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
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