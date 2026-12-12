package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.ui.components.*
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.moReadMetrics
import java.io.File

/** Low-frequency generation controls remain available behind one disclosure. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenerationAdvanced(state: StudioState, actions: StudioActions) {
    var advanced by rememberSaveable { mutableStateOf(false) }
    MoReadSection {
                    MoReadDisclosureRow(stringResource(R.string.image_studio_advanced),
                        stringResource(R.string.image_studio_panel_advanced_summary, state.count), advanced, { advanced = !advanced }) {
                        val notices = referenceNoticeTexts(state.referencePlan, state.capabilities, state.count)
                        MoReadSwitchRow(stringResource(R.string.image_studio_use_references), state.useReferences,
                            actions.references, subtitle = notices.joinToString("\n").ifBlank { null })
                        Text(stringResource(R.string.image_studio_count), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MoReadSegmented(listOf(1, 2, 4), state.count, actions.count) { it.toString() }
                        // 正向提示词直接绑定草稿：若回填自动结果，用户清空输入会被立刻还原，脏标记也会失真。
                        MoReadTextField(state.promptOverride, actions.prompt, Modifier.testTag("prompt-positive"),
                            label = stringResource(R.string.image_studio_prompt), singleLine = false, minLines = 4)
                        if (state.tagSuggestions.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                                state.tagSuggestions.forEach { entry ->
                                    Column(Modifier.clip(CircleShape).background(fieldContainerColor())
                                        .clickable { actions.insertTag(entry.tag) }
                                        .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
                                        .testTag("tag-suggestion-${entry.tag}")) {
                                        Text(entry.label.ifBlank { entry.tag },
                                            style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                        if (entry.label.isNotBlank()) {
                                            Text(entry.tag, style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(onClick = actions.openLexicon,
                            modifier = Modifier.testTag("prompt-manage-lexicon")) {
                            Icon(Icons.Outlined.Bookmarks, null, Modifier.size(16.dp))
                            Text(stringResource(R.string.image_studio_lexicon_manage),
                                Modifier.padding(start = MoReadSpacing.xs))
                        }
                        MoReadTextField(state.negativeOverride, actions.negative, Modifier.testTag("prompt-negative"),
                            label = stringResource(R.string.image_studio_negative), singleLine = false, minLines = 2)
                        if (state.hasManualPrompt) Hint(stringResource(R.string.image_studio_prompt_edited))
                        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                            MoReadButton(stringResource(R.string.image_studio_regenerate), actions.regeneratePrompt, Modifier.weight(1f),
                                style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Refresh,
                                enabled = !state.busy && state.source.isNotBlank() && state.configured)
                            MoReadButton(stringResource(R.string.image_studio_open_prompts), actions.openPrompts, Modifier.weight(1f),
                                style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Bookmarks)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                            MoReadButton(stringResource(R.string.image_studio_save_prompt), { actions.savePrompt(false) }, Modifier.weight(1f),
                                style = MoReadButtonStyle.Tonal, enabled = !state.busy && state.promptOverride.isNotBlank())
                            MoReadButton(stringResource(R.string.image_studio_favorite_prompt), { actions.savePrompt(true) }, Modifier.weight(1f),
                                style = MoReadButtonStyle.Tonal, enabled = !state.busy && state.promptOverride.isNotBlank())
                        }
                    }
    }
}
