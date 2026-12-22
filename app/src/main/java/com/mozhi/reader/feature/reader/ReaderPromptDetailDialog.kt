package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.PromptBreakdown
import com.mozhi.reader.ai.media.PromptBreakdownSupport
import kotlinx.coroutines.CancellationException

/**
 * Categorized prompt inspector dialog: prominently displays model-generated scene & character
 * prompts with asynchronous Chinese translation, while collapsing fixed style/artist prefixes
 * and negative prompts by default.
 */
@Composable
internal fun ReaderPromptDetailDialog(
    rawPrompt: String,
    recipeJson: String? = null,
    extraStylePrefixes: List<String> = emptyList(),
    onTranslate: (suspend (String) -> String)? = null,
    onDismiss: () -> Unit
) {
    val breakdown = remember(rawPrompt, recipeJson, extraStylePrefixes) {
        PromptBreakdownSupport.parse(rawPrompt, recipeJson, extraStylePrefixes)
    }
    val translations = remember(breakdown) { mutableStateMapOf<String, String>() }
    val translating = remember(breakdown) { mutableStateMapOf<String, Boolean>() }
    val failures = remember(breakdown) { mutableStateMapOf<String, Boolean>() }
    var retryTick by remember { mutableIntStateOf(0) }

    val targets = remember(breakdown) {
        buildList {
            if (breakdown.scenePrompt.isNotBlank()) add("scene" to breakdown.scenePrompt)
            breakdown.characterPrompts.forEachIndexed { idx, text -> add("char-$idx" to text) }
        }
    }

    LaunchedEffect(breakdown, retryTick, onTranslate) {
        val translator = onTranslate ?: return@LaunchedEffect
        for ((key, source) in targets) {
            if (!translations[key].isNullOrBlank()) continue
            translating[key] = true
            failures[key] = false
            try {
                val zh = translator(source)
                if (zh.isNotBlank()) translations[key] = zh
                else failures[key] = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failures[key] = true
            } finally {
                translating[key] = false
            }
        }
    }

    ReaderPromptDetailDialogContent(
        breakdown = breakdown,
        translations = translations,
        translatingKeys = translating.filterValues { it }.keys,
        failedKeys = failures.filterValues { it }.keys,
        onRetryTranslation = { retryTick++ },
        onDismiss = onDismiss
    )
}

@Composable
internal fun ReaderPromptDetailDialogContent(
    breakdown: PromptBreakdown,
    translations: Map<String, String> = emptyMap(),
    translatingKeys: Set<String> = emptySet(),
    failedKeys: Set<String> = emptySet(),
    onRetryTranslation: () -> Unit = {},
    onDismiss: () -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current
    var copiedKey by remember { mutableStateOf<String?>(null) }
    var prefixExpanded by remember { mutableStateOf(false) }
    var negativeExpanded by remember { mutableStateOf(false) }

    fun copyText(key: String, text: String) {
        if (text.isBlank()) return
        clipboard.setText(AnnotatedString(text))
        copiedKey = key
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.v1394_prompt_dialog_title), fontWeight = FontWeight.SemiBold)
                val meta = listOf(breakdown.modelLabel, breakdown.sizeLabel, breakdown.seedLabel.takeIf { it.isNotBlank() }?.let { "seed $it" })
                    .filterNotNull()
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("prompt-detail-dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // ① Scene prompt (primary)
                PromptPrimaryCard(
                    label = stringResource(R.string.v1394_prompt_section_scene),
                    text = breakdown.scenePrompt.ifBlank { stringResource(R.string.v1394_prompt_empty) },
                    translation = translations["scene"],
                    isTranslating = "scene" in translatingKeys,
                    failed = "scene" in failedKeys,
                    copied = copiedKey == "scene",
                    tag = "prompt-detail-scene",
                    onCopy = { copyText("scene", breakdown.scenePrompt) },
                    onRetry = onRetryTranslation
                )

                // ①b Character slots (if present)
                if (breakdown.characterPrompts.isNotEmpty()) {
                    Text(
                        stringResource(R.string.v1394_prompt_section_characters),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    breakdown.characterPrompts.forEachIndexed { idx, slotPrompt ->
                        val key = "char-$idx"
                        PromptPrimaryCard(
                            label = stringResource(R.string.v1394_prompt_character_slot, idx + 1),
                            text = slotPrompt,
                            translation = translations[key],
                            isTranslating = key in translatingKeys,
                            failed = key in failedKeys,
                            copied = copiedKey == key,
                            tag = "prompt-detail-char-$idx",
                            onCopy = { copyText(key, slotPrompt) },
                            onRetry = onRetryTranslation
                        )
                    }
                }

                // ② Collapsed fixed style / artist prefix
                if (breakdown.stylePrefix.isNotBlank()) {
                    PromptFoldCard(
                        title = stringResource(R.string.v1394_prompt_section_style_prefix),
                        text = breakdown.stylePrefix,
                        expanded = prefixExpanded,
                        copied = copiedKey == "prefix",
                        tag = "prompt-detail-prefix",
                        onToggle = { prefixExpanded = !prefixExpanded },
                        onCopy = { copyText("prefix", breakdown.stylePrefix) }
                    )
                }

                // ② Collapsed negative prompt
                if (breakdown.negativePrompt.isNotBlank()) {
                    PromptFoldCard(
                        title = stringResource(R.string.v1394_prompt_section_negative),
                        text = breakdown.negativePrompt,
                        expanded = negativeExpanded,
                        copied = copiedKey == "negative",
                        tag = "prompt-detail-negative",
                        onToggle = { negativeExpanded = !negativeExpanded },
                        onCopy = { copyText("negative", breakdown.negativePrompt) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.i18n_cleanup_close))
            }
        }
    )
}

@Composable
private fun PromptPrimaryCard(
    label: String,
    text: String,
    translation: String?,
    isTranslating: Boolean,
    failed: Boolean,
    copied: Boolean,
    tag: String,
    onCopy: () -> Unit,
    onRetry: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().testTag(tag)
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(13.dp))
                    Spacer(Modifier.size(3.dp))
                    Text(stringResource(if (copied) R.string.v1394_prompt_copied else R.string.v1394_prompt_copy), style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            when {
                !translation.isNullOrBlank() -> {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Text(stringResource(R.string.v1394_prompt_translation_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                    Text(translation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("$tag-zh"))
                }
                isTranslating -> {
                    Text(stringResource(R.string.v1394_prompt_translating), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                failed -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.v1394_prompt_translation_failed), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text(stringResource(R.string.v1394_prompt_translation_retry), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptFoldCard(
    title: String,
    text: String,
    expanded: Boolean,
    copied: Boolean,
    tag: String,
    onToggle: () -> Unit,
    onCopy: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag(tag)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(13.dp))
                            Spacer(Modifier.size(3.dp))
                            Text(stringResource(if (copied) R.string.v1394_prompt_copied else R.string.v1394_prompt_copy), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
