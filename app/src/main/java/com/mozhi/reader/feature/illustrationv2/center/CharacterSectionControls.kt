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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity

/** Primary 角色 / 服装 switch rendered as a paper-ink segmented indicator with a solid slider. */
@Composable
internal fun CharacterSectionTabs(
    tabs: List<Pair<String, Int>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            tabs.forEachIndexed { index, (label, count) ->
                val selected = selectedIndex == index
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) })
                        .testTag("center-char-tab-$index")
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            count.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f)
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** Secondary 全部 / 主角 / 配角 filter rendered as lightweight text tabs with an underline. */
@Composable
internal fun CharacterRoleFilterTabs(
    filters: List<Pair<String, Int>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    classifyEnabled: Boolean,
    classifying: Boolean,
    onClassify: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        filters.forEachIndexed { index, (label, _) ->
            val selected = selectedIndex == index
            Column(
                Modifier.clickable { onSelect(index) }
                    .testTag("character-role-filter-$index")
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
                Box(
                    Modifier.width(20.dp).height(2.dp)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            RoundedCornerShape(1.dp)
                        )
                        .testTag("character-role-filter-indicator-$index")
                )
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(
            enabled = classifyEnabled,
            onClick = onClassify,
            contentPadding = PaddingValues(horizontal = 6.dp),
            modifier = Modifier.height(32.dp).testTag("character-role-classify")
        ) {
            Text(
                stringResource(
                    if (classifying) R.string.iv2_center_character_role_classifying
                    else R.string.iv2_center_character_role_classify
                ),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

/**
 * Suggestion inbox: deduplicated cards plus guarded bulk actions. "全部通过" is a neutral
 * outlined button that always opens a second confirmation describing the accept-and-lock impact.
 */
@Composable
internal fun CharacterSuggestionInbox(
    suggestions: List<CharacterSuggestion>,
    characters: List<NovelWorkbenchCharacterEntity>,
    busy: Boolean,
    onRejectAll: () -> Unit,
    onAcceptAll: () -> Unit,
    onReject: (CharacterSuggestion) -> Unit,
    onAccept: (CharacterSuggestion) -> Unit
) {
    if (suggestions.isEmpty()) return
    var confirmAcceptAll by remember { mutableStateOf(false) }
    val groups = remember(suggestions) { groupCharacterSuggestions(suggestions) }
    val existingFixedAppearance = remember(suggestions, characters) {
        countExistingFixedAppearanceCharacters(suggestions, characters)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.iv2_center_characters_inbox, suggestions.size),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            enabled = !busy,
            onClick = onRejectAll,
            contentPadding = PaddingValues(horizontal = 6.dp),
            modifier = Modifier.testTag("nai-suggestions-reject-all")
        ) {
            Text(stringResource(R.string.i18n_cleanup_ignore_all), style = MaterialTheme.typography.labelMedium)
        }
        OutlinedButton(
            enabled = !busy,
            onClick = { confirmAcceptAll = true },
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.height(32.dp).testTag("nai-suggestions-accept-all")
        ) {
            Text(
                stringResource(R.string.char_lock_accept_all_confirm),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
        }
    }
    groups.forEach { group ->
        SuggestionCard(
            group = group,
            busy = busy,
            onReject = { onReject(group.primary) },
            onAccept = { onAccept(group.primary) }
        )
    }
    if (confirmAcceptAll) {
        AlertDialog(
            onDismissRequest = { confirmAcceptAll = false },
            title = { Text(stringResource(R.string.v133_accept_all_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.v133_accept_all_confirm_message,
                        suggestions.size,
                        existingFixedAppearance
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAcceptAll = false
                        onAcceptAll()
                    },
                    modifier = Modifier.testTag("nai-suggestions-accept-all-confirm")
                ) {
                    Text(stringResource(R.string.v133_accept_all_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmAcceptAll = false },
                    modifier = Modifier.testTag("nai-suggestions-accept-all-cancel")
                ) {
                    Text(stringResource(R.string.char_lock_cancel))
                }
            }
        )
    }
}