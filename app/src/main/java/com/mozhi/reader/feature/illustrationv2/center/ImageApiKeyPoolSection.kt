package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.KeyHealthSnapshot
import com.mozhi.reader.ai.media.KeyHealthState
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.requiresApiKey

/**
 * Paper-ink encrypted multi-key pool editor embedded inside [ImageApiSchemeEditor].
 * Supports pasting one key or multiple keys separated by newline/comma/semicolon,
 * displays masked keys with live health status, and allows single-key removal or clearing all.
 */
@Composable
internal fun ImageApiKeyPoolSection(
    provider: ImageApiProvider,
    entries: List<KeyHealthSnapshot>,
    hasFallbackKey: Boolean,
    clearKeyPending: Boolean,
    rawInput: String,
    keyVisible: Boolean,
    onInputChange: (String) -> Unit,
    onToggleVisible: () -> Unit,
    onAddKeys: () -> Unit,
    onRemoveKey: (keyHash: String) -> Unit,
    onRequestClearAll: () -> Unit
) {
    val activeEntries = if (clearKeyPending) emptyList() else entries
    val hasAnySaved = (activeEntries.isNotEmpty() || hasFallbackKey) && !clearKeyPending

    Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (activeEntries.size > 1) {
                    stringResource(R.string.v1398_keypool_title) + " · " +
                        stringResource(R.string.v1398_keypool_count_badge, activeEntries.size)
                } else {
                    stringResource(
                        if (hasAnySaved) R.string.iv2_center_settings_key_saved
                        else R.string.iv2_center_settings_key_missing
                    )
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (hasAnySaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (hasAnySaved) {
                TextButton(
                    onClick = onRequestClearAll,
                    modifier = Modifier.testTag("center-settings-key-delete")
                ) {
                    Text(
                        text = if (activeEntries.size > 1) {
                            stringResource(R.string.v1398_keypool_clear_all)
                        } else {
                            stringResource(R.string.iv2_center_settings_key_delete)
                        },
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (activeEntries.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().testTag("scheme-editor-keypool-list"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                activeEntries.forEachIndexed { index, entry ->
                    KeyPoolMaskedRow(
                        index = index,
                        entry = entry,
                        onRemove = { onRemoveKey(entry.keyHash) }
                    )
                }
            }
        }

        OutlinedTextField(
            value = rawInput,
            onValueChange = onInputChange,
            placeholder = {
                Text(
                    stringResource(R.string.v1398_keypool_input_hint),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            minLines = 1,
            maxLines = 4,
            singleLine = false,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (keyVisible || rawInput.contains('\n')) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                IconButton(
                    onClick = onToggleVisible,
                    modifier = Modifier.testTag("scheme-editor-key-toggle")
                ) {
                    Icon(
                        if (keyVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("center-settings-key")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when {
                    !provider.requiresApiKey() -> stringResource(R.string.image_gen_key_optional)
                    provider == ImageApiProvider.NOVELAI -> stringResource(R.string.v1398_keypool_novelai_hint)
                    else -> ""
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            FilledTonalButton(
                onClick = onAddKeys,
                enabled = rawInput.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("scheme-editor-keypool-add")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(
                    text = stringResource(R.string.v1398_keypool_add_btn),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun KeyPoolMaskedRow(
    index: Int,
    entry: KeyHealthSnapshot,
    onRemove: () -> Unit
) {
    val statusText = when (entry.state) {
        KeyHealthState.READY -> stringResource(R.string.v1398_keypool_status_ready)
        KeyHealthState.COOLDOWN -> stringResource(R.string.v1398_keypool_status_cooldown, entry.remainingCooldownSeconds)
        KeyHealthState.TRIPPED -> if (entry.tripCode != null) {
            stringResource(R.string.v1398_keypool_status_tripped_code, entry.tripCode)
        } else {
            stringResource(R.string.v1398_keypool_status_tripped)
        }
    }
    val statusColor = when (entry.state) {
        KeyHealthState.READY -> MaterialTheme.colorScheme.primary
        KeyHealthState.COOLDOWN -> MaterialTheme.colorScheme.tertiary
        KeyHealthState.TRIPPED -> MaterialTheme.colorScheme.error
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("scheme-editor-keypool-row-${entry.keyHash}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "#${index + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = entry.maskedKey,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                fontWeight = FontWeight.Medium
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(32.dp).testTag("scheme-editor-keypool-remove-${entry.keyHash}")
            ) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.v1398_keypool_remove_desc),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
