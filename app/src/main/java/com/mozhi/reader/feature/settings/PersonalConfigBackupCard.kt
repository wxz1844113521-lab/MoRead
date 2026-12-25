package com.mozhi.reader.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.FrostedSurface

data class PersonalConfigStatusUi(
    val message: String,
    val isError: Boolean = false
)

/**
 * Paper-ink top card in BackupSettingsScreen for one-tap personal configuration export,
 * safe sharing, and merge-based import. Secret inclusion defaults strictly to OFF.
 */
@Composable
internal fun PersonalConfigBackupCard(
    enabled: Boolean,
    includeSecrets: Boolean,
    localSummary: PersonalConfigSummary? = null,
    status: PersonalConfigStatusUi? = null,
    onIncludeSecretsChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onImport: () -> Unit,
    onDismissStatus: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    FrostedSurface(
        modifier = modifier.fillMaxWidth().testTag("personal-config-card"),
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 5.dp
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = stringResource(R.string.v140_config_card_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.v140_config_card_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (localSummary != null) {
                    Text(
                        text = stringResource(
                            R.string.v140_config_summary_line,
                            localSummary.styleCount,
                            localSummary.tweakTagCount,
                            localSummary.characterCardCount,
                            localSummary.voiceCount,
                            localSummary.imagePresetCount
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp).testTag("personal-config-summary")
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (includeSecrets) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    1.dp,
                    if (includeSecrets) MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (includeSecrets) Icons.Outlined.WarningAmber else Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = if (includeSecrets) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.v140_config_include_secrets_title),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = stringResource(
                                if (includeSecrets) R.string.v140_config_include_secrets_on_desc
                                else R.string.v140_config_include_secrets_off_desc
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (includeSecrets) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("personal-config-secrets-desc")
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = includeSecrets,
                        onCheckedChange = onIncludeSecretsChange,
                        enabled = enabled,
                        modifier = Modifier.testTag("personal-config-include-secrets-switch")
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    enabled = enabled,
                    onClick = onExport,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                    modifier = Modifier.weight(1f).testTag("personal-config-export")
                ) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        stringResource(R.string.v140_config_export_action),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    enabled = enabled,
                    onClick = onShare,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                    colors = if (includeSecrets) {
                        ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.outlinedButtonColors()
                    },
                    modifier = Modifier.weight(0.85f).testTag("personal-config-share")
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        stringResource(R.string.v140_config_share_action),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    enabled = enabled,
                    onClick = onImport,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                    modifier = Modifier.weight(1f).testTag("personal-config-import")
                ) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        stringResource(R.string.v140_config_import_action),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (status != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (status.isError) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().testTag("personal-config-status")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = status.message,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status.isError) MaterialTheme.colorScheme.onErrorContainer
                            else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onDismissStatus,
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(stringResource(R.string.v140_config_status_dismiss))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PersonalConfigImportDialog(
    summary: PersonalConfigSummary,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val ttsSegment = if (summary.hasTtsPrefs) stringResource(R.string.v140_config_import_tts_included) else ""
    val secretSegment = if (summary.includesSecrets) {
        stringResource(R.string.v140_config_import_secrets_included, summary.secretCount)
    } else {
        stringResource(R.string.v140_config_import_secrets_excluded)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.v140_config_import_dialog_title)) },
        text = {
            Text(
                text = stringResource(
                    R.string.v140_config_import_dialog_body,
                    summary.styleCount,
                    summary.tweakTagCount,
                    summary.characterCardCount,
                    summary.storyLookCount,
                    summary.voiceCount,
                    summary.imagePresetCount,
                    ttsSegment,
                    secretSegment
                ),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("personal-config-import-confirm")) {
                Text(stringResource(R.string.v140_config_import_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.v140_config_cancel))
            }
        }
    )
}

@Composable
internal fun PersonalConfigShareSecretDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.v140_config_share_secret_title)) },
        text = {
            Text(
                text = stringResource(R.string.v140_config_share_secret_body),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("personal-config-share-secret-confirm")) {
                Text(
                    text = stringResource(R.string.v140_config_share_secret_confirm),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.v140_config_cancel))
            }
        }
    )
}
