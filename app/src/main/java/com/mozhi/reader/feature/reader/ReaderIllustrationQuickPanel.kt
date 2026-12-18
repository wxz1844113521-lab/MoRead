package com.mozhi.reader.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationPolicyCard
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.R

@Composable
internal fun ReaderIllustrationQuickPanel(
    chapterTitle: String,
    artEmbedded: Boolean,
    onDismiss: () -> Unit,
    onSelectPassage: () -> Unit,
    onIllustrateChapter: () -> Unit,
    onOpenStudio: () -> Unit,
    onArtEmbeddedChange: () -> Unit,
    policy: IllustrationAutomationPolicy = IllustrationAutomationPolicy(),
    onPolicyChange: (IllustrationAutomationPolicy) -> Unit = {},
    tasks: List<IllustrationAutomationTask> = emptyList(),
    onCancelTask: (IllustrationAutomationTask) -> Unit = {},
    illustrationDisplayMode: IllustrationDisplayMode = IllustrationDisplayMode.NATURAL,
    onIllustrationDisplayModeChange: (IllustrationDisplayMode) -> Unit = {}
) {
    var showPrefetchConfirm by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                    .heightIn(max = maxHeight * 0.92f).testTag("reader-illustration-quick-panel"),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.reader_illustration_panel_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(chapterTitle.ifBlank { stringResource(R.string.reader_illustration_current_chapter) }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = onOpenStudio, modifier = Modifier.testTag("reader-illustration-open-studio")) {
                            Text(stringResource(R.string.i18n_cleanup_illustration_center_entry), style = MaterialTheme.typography.labelLarge)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.testTag("reader-illustration-quick-close")) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onSelectPassage, modifier = Modifier.weight(1.4f).testTag("reader-illustration-select-passage")) {
                            Text(stringResource(R.string.reader_illustration_select_passage), maxLines = 1)
                        }
                        OutlinedButton(onClick = onIllustrateChapter,
                            modifier = Modifier.weight(1f).testTag("reader-illustration-whole-chapter")) {
                            Text(stringResource(R.string.reader_illustration_whole_chapter), maxLines = 1)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().testTag("reader-illustration-display-setting"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.reader_illustration_display_title), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(if (artEmbedded) R.string.reader_illustration_display_on else R.string.reader_illustration_display_off),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = artEmbedded, onCheckedChange = { onArtEmbeddedChange() },
                            modifier = Modifier.testTag("reader-illustration-display-switch"))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.reader_illustration_style_title),
                            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        IllustrationDisplayModeChips(illustrationDisplayMode, onIllustrationDisplayModeChange)
                    }
                    val modeLabel = stringResource(when (policy.mode) {
                        IllustrationAutomationMode.MANUAL -> R.string.illustration_automation_mode_manual
                        IllustrationAutomationMode.SMART_ASSISTED -> R.string.illustration_automation_mode_smart
                        IllustrationAutomationMode.AUTO_ILLUSTRATION -> R.string.illustration_automation_mode_auto
                        IllustrationAutomationMode.IMMERSIVE -> R.string.illustration_automation_mode_immersive
                    })
                    val densityLabel = stringResource(when (policy.density) {
                        IllustrationDensity.MINIMAL -> R.string.illustration_automation_density_minimal
                        IllustrationDensity.STANDARD -> R.string.illustration_automation_density_standard
                        IllustrationDensity.RICH -> R.string.illustration_automation_density_rich
                        IllustrationDensity.COMIC -> R.string.illustration_automation_density_comic
                        IllustrationDensity.ADAPTIVE -> R.string.illustration_automation_density_adaptive
                        IllustrationDensity.CUSTOM -> R.string.illustration_automation_density_custom
                    })
                    val activeTaskCount = tasks.count { it.status.isResumable() }
                    val prefetchEnabled = policy.mode != IllustrationAutomationMode.MANUAL &&
                        (policy.mode != IllustrationAutomationMode.IMMERSIVE || policy.immersiveAuthorized)
                    Row(
                        modifier = Modifier.fillMaxWidth().testTag("reader-illustration-prefetch-quick-row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.reader_illustration_prefetch_quick_title),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                if (prefetchEnabled) {
                                    stringResource(
                                        R.string.reader_illustration_prefetch_quick_summary_on,
                                        modeLabel,
                                        policy.preGenerateChapters,
                                        activeTaskCount
                                    )
                                } else {
                                    stringResource(R.string.reader_illustration_prefetch_quick_summary_off)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = prefetchEnabled,
                            onCheckedChange = { enable ->
                                when {
                                    !enable -> onPolicyChange(
                                        policy.copy(
                                            mode = IllustrationAutomationMode.MANUAL,
                                            immersiveAuthorized = false
                                        )
                                    )
                                    policy.immersiveAuthorized -> onPolicyChange(
                                        policy.copy(
                                            mode = IllustrationAutomationMode.IMMERSIVE,
                                            immersiveAuthorized = true,
                                            preGenerateChapters = policy.preGenerateChapters.coerceAtLeast(1)
                                        )
                                    )
                                    else -> showPrefetchConfirm = true
                                }
                            },
                            modifier = Modifier.testTag("reader-illustration-prefetch-quick-switch")
                        )
                    }
                    val autoRunningLabel = if (policy.mode != IllustrationAutomationMode.MANUAL && activeTaskCount > 0)
                        stringResource(R.string.reader_illustration_auto_running, activeTaskCount) else null
                    FoldSection(
                        title = stringResource(R.string.illustration_automation_title),
                        summary = listOfNotNull(autoRunningLabel, modeLabel, densityLabel,
                            stringResource(R.string.ui_r3_task_count, tasks.size).takeIf { autoRunningLabel == null })
                            .joinToString(" · "),
                        count = tasks.size.takeIf { it > 0 },
                        initiallyExpanded = false,
                        bordered = false,
                        testTag = "reader-illustration-policy-section"
                    ) {
                        IllustrationAutomationPolicyCard(
                            policy = policy,
                            onPolicyChange = onPolicyChange,
                            tasks = tasks,
                            onOpenTasks = onOpenStudio,
                            onCancelTask = onCancelTask,
                            onCancelAllTasks = { list -> list.forEach(onCancelTask) },
                            showTitle = false
                        )
                    }
                }
            }
            if (showPrefetchConfirm) {
                AlertDialog(
                    onDismissRequest = { showPrefetchConfirm = false },
                    title = { Text(stringResource(R.string.reader_illustration_prefetch_confirm_title)) },
                    text = { Text(stringResource(R.string.reader_illustration_prefetch_confirm_message)) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showPrefetchConfirm = false
                                onPolicyChange(
                                    policy.copy(
                                        mode = IllustrationAutomationMode.IMMERSIVE,
                                        immersiveAuthorized = true,
                                        preGenerateChapters = policy.preGenerateChapters.coerceAtLeast(1)
                                    )
                                )
                            },
                            modifier = Modifier.testTag("reader-illustration-prefetch-confirm")
                        ) { Text(stringResource(R.string.reader_illustration_prefetch_confirm_action)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showPrefetchConfirm = false }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                )
            }
        }
    }
}
