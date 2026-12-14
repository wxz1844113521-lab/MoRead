package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.MoReadSpacing

/**
 * Collapsible final payload preview + lossless handoff to the full studio inside the
 * reader-selection Lite Sheet. Collapsed by default to keep the lite panel compact.
 */
@Composable
internal fun LitePanelPreviewAndHandoff(
    state: StudioState,
    onOpenFullStudio: () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val assembled = remember(state.recipe, state.capabilities, state.promptOverride, state.negativeOverride, state.style) {
        val baseRecipe = state.recipe ?: ImageRecipe(
            style = state.sessionStyle ?: state.style,
            shot = ShotSpec(cast = state.selectedCast, action = state.source.take(400)),
            promptOverride = state.promptOverride,
            exactRequest = state.promptEditMode == PromptEditMode.EXACT
        )
        val effective = baseRecipe.copy(
            promptOverride = state.promptOverride.ifBlank { baseRecipe.promptOverride },
            style = if (state.negativeOverride.isNotBlank()) baseRecipe.style.copy(negative = state.negativeOverride) else baseRecipe.style
        )
        RecipeAssembler.assemble(effective, state.capabilities)
    }
    MoReadSection {
        Column(Modifier.padding(MoReadSpacing.l), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.testTag("lite-preview-toggle"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.image_lite_preview_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall
                )
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                Text(
                    stringResource(
                        R.string.image_lite_preview_budget,
                        assembled.prompt.length,
                        assembled.characterPrompts.size,
                        assembled.negative.length
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (assembled.base.isNotBlank()) {
                    Text(
                        stringResource(R.string.image_lite_preview_base, assembled.base),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                assembled.characterPrompts.forEachIndexed { idx, charPrompt ->
                    val coords = assembled.characterCenters.getOrNull(idx)?.firstOrNull()
                    val posText = coords?.let { " (${"%.2f".format(it.x)}, ${"%.2f".format(it.y)})" }.orEmpty()
                    Text(
                        stringResource(R.string.image_lite_preview_character, idx + 1, posText, charPrompt),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (assembled.negative.isNotBlank()) {
                    Text(
                        stringResource(R.string.image_lite_preview_negative, assembled.negative),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(
                onClick = onOpenFullStudio,
                modifier = Modifier.fillMaxWidth().testTag("lite-open-full-studio")
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.image_lite_open_full_studio))
            }
        }
    }
}

@Composable
internal fun InterruptedTaskRecoveryCard(
    checkpoint: ImageStudioTaskCheckpoint,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    MoReadSection {
        Column(
            Modifier.padding(MoReadSpacing.l).testTag("interrupted-task-recovery"),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Text(
                    stringResource(R.string.image_task_interrupted_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                stringResource(R.string.image_task_interrupted_body, checkpoint.chapterIndex + 1),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                MoReadButton(
                    text = stringResource(R.string.image_task_interrupted_restore),
                    onClick = onRestore,
                    modifier = Modifier.weight(1f),
                    style = MoReadButtonStyle.Tonal
                )
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.image_task_interrupted_dismiss))
                }
            }
        }
    }
}
