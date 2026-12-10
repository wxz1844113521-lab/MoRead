package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.usesNovelAiDialect
import com.mozhi.reader.ui.components.CommittedDrafts
import com.mozhi.reader.ui.components.CommittedTextFieldState
import com.mozhi.reader.ui.components.committedDraft
import com.mozhi.reader.ui.components.rememberCommittedTextFieldState

@Composable
internal fun ImageGenPromptSettingsCard(
    settings: ImageApiSettings,
    drafts: CommittedDrafts,
    afterDrafts: (() -> Unit) -> Unit,
    viewModel: ImageGenSettingsViewModel
) {
    val positivePromptDraft = rememberCommittedTextFieldState(
        drafts, "positivePrompt", settings.positivePrompt, trim = false, onCommit = viewModel::setPositivePrompt
    )
    val negativePromptDraft = rememberCommittedTextFieldState(
        drafts, "negativePrompt", settings.negativePrompt, trim = false, onCommit = viewModel::setNegativePrompt
    )
    val promptAssistantDraft = rememberCommittedTextFieldState(
        drafts, "promptAssistant", settings.promptAssistant, trim = false, onCommit = viewModel::setPromptAssistant
    )
    val systemPromptDraft = rememberCommittedTextFieldState(
        drafts, "systemPrompt", settings.systemPrompt, trim = false, onCommit = viewModel::setSystemPrompt
    )
    val userMessagePrefixDraft = rememberCommittedTextFieldState(
        drafts, "userMessagePrefix", settings.userMessagePrefix, trim = false, onCommit = viewModel::setUserMessagePrefix
    )
    var advancedExpanded by remember { mutableStateOf(false) }
    var systemPromptExpanded by remember { mutableStateOf(false) }
    var userPrefixExpanded by remember { mutableStateOf(false) }
    var positivePromptExpanded by remember { mutableStateOf(false) }
    var negativePromptExpanded by remember { mutableStateOf(false) }
    var promptAssistantExpanded by remember { mutableStateOf(false) }

    Surface(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(
                onClick = { advancedExpanded = !advancedExpanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.image_gen_prompt_settings_title))
                    Text(
                        stringResource(R.string.image_gen_prompt_settings_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ExpandIcon(expanded = advancedExpanded)
            }
            if (!advancedExpanded) return@Column

            val novelAiDialect = settings.usesNovelAiDialect()
            val supportsMessagePrompts = novelAiDialect || settings.provider in setOf(
                ImageApiProvider.OPENAI_IMAGES,
                ImageApiProvider.OPENAI_CHAT,
                ImageApiProvider.NOVELAI
            )
            if (supportsMessagePrompts) {
                PromptSettingDisclosure(
                    title = stringResource(R.string.image_gen_system_prompt_title),
                    fieldLabel = stringResource(R.string.image_gen_system_prompt_label),
                    supportingText = stringResource(when {
                        novelAiDialect -> R.string.image_gen_system_prompt_novelai_hint
                        settings.provider == ImageApiProvider.OPENAI_CHAT -> R.string.image_gen_system_prompt_chat_hint
                        else -> R.string.image_gen_system_prompt_images_hint
                    }),
                    state = systemPromptDraft,
                    expanded = systemPromptExpanded,
                    onExpandedChange = { systemPromptExpanded = it },
                    onReset = {
                        afterDrafts {
                            drafts.acceptExternalChanges()
                            viewModel.setSystemPrompt("")
                        }
                    }
                )
                HorizontalDivider()
                PromptSettingDisclosure(
                    title = stringResource(R.string.image_gen_user_prefix_title),
                    fieldLabel = stringResource(R.string.image_gen_user_prefix_label),
                    supportingText = stringResource(
                        if (novelAiDialect) R.string.image_gen_user_prefix_novelai_hint
                        else R.string.image_gen_user_prefix_openai_hint
                    ),
                    state = userMessagePrefixDraft,
                    expanded = userPrefixExpanded,
                    onExpandedChange = { userPrefixExpanded = it },
                    onReset = {
                        afterDrafts {
                            drafts.acceptExternalChanges()
                            viewModel.setUserMessagePrefix("")
                        }
                    }
                )
                HorizontalDivider()
            }
            if (settings.usesNovelAiDialect() || settings.provider == ImageApiProvider.SD_WEBUI) {
                PromptSettingDisclosure(
                    title = stringResource(R.string.image_gen_positive_prompt_label),
                    fieldLabel = stringResource(R.string.image_gen_positive_prompt_label),
                    supportingText = stringResource(R.string.image_gen_positive_prompt_hint),
                    state = positivePromptDraft,
                    expanded = positivePromptExpanded,
                    onExpandedChange = { positivePromptExpanded = it }
                )
                HorizontalDivider()
                PromptSettingDisclosure(
                    title = stringResource(R.string.image_gen_negative_prompt_label),
                    fieldLabel = stringResource(R.string.image_gen_negative_prompt_label),
                    supportingText = stringResource(R.string.image_gen_negative_prompt_hint),
                    state = negativePromptDraft,
                    expanded = negativePromptExpanded,
                    onExpandedChange = { negativePromptExpanded = it }
                )
                HorizontalDivider()
            }
            PromptSettingDisclosure(
                title = stringResource(R.string.image_gen_prompt_assistant_title),
                fieldLabel = stringResource(R.string.image_gen_prompt_assistant_label),
                supportingText = stringResource(R.string.image_gen_prompt_assistant_hint),
                state = promptAssistantDraft,
                expanded = promptAssistantExpanded,
                onExpandedChange = { promptAssistantExpanded = it },
                onReset = {
                    afterDrafts {
                        drafts.acceptExternalChanges()
                        viewModel.setPromptAssistant("")
                    }
                }
            )
        }
    }
}

@Composable
private fun PromptSettingDisclosure(
    title: String,
    fieldLabel: String,
    supportingText: String,
    state: CommittedTextFieldState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onReset: (() -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(
            onClick = { onExpandedChange(!expanded) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title)
                Text(
                    stringResource(
                        if (state.value.text.isBlank()) R.string.image_gen_prompt_field_unset
                        else R.string.image_gen_prompt_field_customized
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ExpandIcon(expanded)
        }
        if (expanded) {
            OutlinedTextField(
                value = state.value,
                onValueChange = state::edit,
                label = { Text(fieldLabel) },
                supportingText = { Text(supportingText) },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth().committedDraft(state)
            )
            if (onReset != null && state.value.text.isNotBlank()) {
                TextButton(onClick = onReset) {
                    Text(stringResource(R.string.image_gen_prompt_field_clear))
                }
            }
        }
    }
}

@Composable
private fun ExpandIcon(expanded: Boolean) {
    Icon(
        Icons.Outlined.ExpandMore,
        contentDescription = null,
        modifier = Modifier.graphicsLayer(rotationZ = if (expanded) 180f else 0f)
    )
}
