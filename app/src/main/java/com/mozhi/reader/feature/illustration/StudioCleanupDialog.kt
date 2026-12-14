package com.mozhi.reader.feature.illustration

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity

/** 工作台图库清理的确认弹窗：只清理未被正文/CG/历史引用的候选，确认后才执行。 */
@Composable
internal fun WorkbenchCleanupDialog(
    unfavoritedOnly: Boolean,
    unfavorited: List<IllustrationEntity>,
    safeAll: List<IllustrationEntity>,
    unfavoritedBytes: Long,
    safeAllBytes: Long,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit
) {
    val targets = if (unfavoritedOnly) unfavorited else safeAll
    val bytes = if (unfavoritedOnly) unfavoritedBytes else safeAllBytes
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (unfavoritedOnly)
                R.string.image_studio_workbench_cleanup_unfavorited_title
            else R.string.image_studio_workbench_cleanup_all_title))
        },
        text = {
            Text(stringResource(if (unfavoritedOnly)
                R.string.image_studio_workbench_cleanup_unfavorited_hint
            else R.string.image_studio_workbench_cleanup_all_hint,
                targets.size, StudioWorkbench.formatBytes(bytes)))
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(unfavoritedOnly) },
                modifier = Modifier.testTag("workbench-cleanup-confirm")
            ) {
                Text(stringResource(R.string.image_studio_workbench_cleanup_confirm),
                    color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.image_studio_cancel))
            }
        }
    )
}
