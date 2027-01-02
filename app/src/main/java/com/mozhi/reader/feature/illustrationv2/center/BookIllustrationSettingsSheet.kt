package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreWorldbook
import com.mozhi.reader.ai.lorebook.isEffectivelyEnabled
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.toSimpleState
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSwitchRow
import com.mozhi.reader.ui.theme.SemanticSlot
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 右上角齿轮打开的「本书设置」：只放强绑定这本书的轻量覆盖，
 * 并保留一行直达外部「生图设置」管理全局画风、导演/ST 模板与设定集。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookIllustrationSettingsSheet(
    center: IllustrationCenterState,
    settings: ImageGenSettingsUiState,
    characterState: ReaderCharacterLibraryState,
    onApplyPreset: (String) -> Unit,
    onSetBookAnalysisOverride: (useOverride: Boolean, enabled: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onReconfigure: () -> Unit,
    onSaveAsDefault: () -> Unit,
    bookLoreEntries: List<LoreEntry> = emptyList(),
    bookWorldbooks: List<LoreWorldbook> = emptyList(),
    onOpenBookLore: (() -> Unit)? = null,
    onSavePolicy: ((IllustrationAutomationPolicy) -> Unit)? = null
) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        BookIllustrationSettingsContent(
            center = center,
            settings = settings,
            characterState = characterState,
            onApplyPreset = onApplyPreset,
            onSetBookAnalysisOverride = onSetBookAnalysisOverride,
            onDismiss = onDismiss,
            onOpenGlobalSettings = onOpenGlobalSettings,
            onReconfigure = onReconfigure,
            onSaveAsDefault = onSaveAsDefault,
            bookLoreEntries = bookLoreEntries,
            bookWorldbooks = bookWorldbooks,
            onOpenBookLore = onOpenBookLore,
            onSavePolicy = onSavePolicy
        )
    }
}

@Composable
internal fun BookIllustrationSettingsContent(
    center: IllustrationCenterState,
    settings: ImageGenSettingsUiState,
    characterState: ReaderCharacterLibraryState,
    onApplyPreset: (String) -> Unit,
    onSetBookAnalysisOverride: (useOverride: Boolean, enabled: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onReconfigure: () -> Unit,
    onSaveAsDefault: () -> Unit,
    styleStore: StylePresetStore? = null,
    onStyleChanged: () -> Unit = {},
    bookLoreEntries: List<LoreEntry> = emptyList(),
    bookWorldbooks: List<LoreWorldbook> = emptyList(),
    onOpenBookLore: (() -> Unit)? = null,
    onSavePolicy: ((IllustrationAutomationPolicy) -> Unit)? = null
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(horizontal = 8.dp).padding(bottom = 16.dp)
            .testTag("book-illustration-settings"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.v132_book_settings_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("book-settings-close")) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.iv2_center_close))
            }
        }
        MoReadSection {
            MoReadRow(
                icon = Icons.Outlined.Settings,
                title = stringResource(R.string.v134_book_settings_global_title),
                subtitle = stringResource(R.string.v134_book_settings_global_summary),
                onClick = onOpenGlobalSettings,
                modifier = Modifier.testTag("book-settings-open-global")
            )
        }
        if (onOpenBookLore != null) {
            val wbMap = remember(bookWorldbooks, center.bookId) {
                bookWorldbooks.filter { it.scope == LoreScope.BOOK && it.bookId == center.bookId }
                    .associateBy { it.id }
            }
            val total = bookLoreEntries.count { it.scope == LoreScope.BOOK && it.bookId == center.bookId }
            val enabled = bookLoreEntries.count {
                it.scope == LoreScope.BOOK && it.bookId == center.bookId && it.isEffectivelyEnabled(wbMap)
            }
            MoReadSection(tone = SemanticSlot.KNOWLEDGE) {
                MoReadRow(
                    icon = Icons.Outlined.MenuBook,
                    title = stringResource(R.string.v135_book_lore_title),
                    subtitle = stringResource(R.string.v135_book_lore_settings_subtitle, enabled, total),
                    onClick = onOpenBookLore,
                    modifier = Modifier.testTag("book-settings-open-book-lore")
                )
            }
        }
        SchemeQuickSwitchSection(settings, onApplyPreset)
        BookAutomationSection(
            center = center,
            characterState = characterState,
            onSetBookAnalysisOverride = onSetBookAnalysisOverride,
            onReconfigure = onReconfigure,
            onSaveAsDefault = onSaveAsDefault,
            onSavePolicy = onSavePolicy
        )
        BookStyleSection(
            bookId = center.bookId,
            styleStore = styleStore,
            enabled = !center.visionSetupSaving,
            onStyleChanged = onStyleChanged
        )
        FoldSection(
            title = stringResource(R.string.v132_settings_advanced_group_title),
            summary = stringResource(R.string.v132_settings_advanced_group_summary),
            initiallyExpanded = false,
            bordered = true,
            testTag = "settings-advanced-fold"
        ) { IllustrationCenterAdvancedPanel(center) }
    }
}

@Composable
private fun SchemeQuickSwitchSection(
    settings: ImageGenSettingsUiState,
    onApplyPreset: (String) -> Unit
) {
    val active = settings.settings
    val activePreset = settings.presets.firstOrNull { it.id == active.activePresetId }
    val summary = listOfNotNull(
        activePreset?.name?.takeIf(String::isNotBlank),
        active.model.takeIf(String::isNotBlank),
        active.effectiveSize.takeIf(String::isNotBlank)
    ).joinToString(" · ").ifBlank { stringResource(R.string.v132_book_settings_scheme_empty) }
    MoReadSection(
        title = stringResource(R.string.v132_book_settings_scheme_title),
        icon = Icons.Outlined.Tune,
        tone = SemanticSlot.AI
    ) {
        MoReadBlock {
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("book-settings-scheme-summary")
            )
            if (settings.presets.isNotEmpty()) {
                val listState = rememberLazyListState()
                val selectedIndex = settings.presets.indexOfFirst { it.id == active.activePresetId }
                LaunchedEffect(selectedIndex, settings.presets.size) {
                    if (selectedIndex >= 0) listState.animateScrollToItem(selectedIndex)
                }
                LazyRow(
                    state = listState,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(settings.presets, key = { it.id }) { preset ->
                        FilterChip(
                            selected = preset.id == active.activePresetId,
                            onClick = { onApplyPreset(preset.id) },
                            label = { Text(preset.name, maxLines = 1) },
                            modifier = Modifier.testTag("book-settings-preset-${preset.id}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BookAutomationSection(
    center: IllustrationCenterState,
    characterState: ReaderCharacterLibraryState,
    onSetBookAnalysisOverride: (useOverride: Boolean, enabled: Boolean) -> Unit,
    onReconfigure: () -> Unit,
    onSaveAsDefault: () -> Unit,
    onSavePolicy: ((IllustrationAutomationPolicy) -> Unit)? = null
) {
    val policy = center.automationPolicy ?: IllustrationAutomationPolicy()
    val simple = policy.toSimpleState()
    val override = characterState.bookOverride
    var useOverride by remember(override) { mutableStateOf(override != null) }
    var bookEnabled by remember(override) {
        mutableStateOf(override?.enabled ?: characterState.settings.enabled)
    }
    MoReadSection(
        title = stringResource(R.string.v132_book_settings_auto_title),
        icon = Icons.Outlined.Tune,
        tone = SemanticSlot.AI
    ) {
        if (onSavePolicy != null) {
            MoReadSwitchRow(
                title = stringResource(R.string.v139_quick_auto_title),
                subtitle = stringResource(
                    if (simple.autoIllustrateWhileReading) R.string.v139_quick_auto_desc_on
                    else R.string.v139_quick_auto_desc_off
                ),
                checked = simple.autoIllustrateWhileReading,
                enabled = !center.visionSetupSaving,
                onCheckedChange = { enabled ->
                    onSavePolicy(simple.copy(autoIllustrateWhileReading = enabled).toPolicy(policy))
                },
                modifier = Modifier.testTag("book-settings-simple-auto")
            )
            if (simple.autoIllustrateWhileReading) {
                MoReadRowDivider()
                MoReadSwitchRow(
                    title = stringResource(R.string.v139_quick_review_before_gen),
                    subtitle = stringResource(R.string.v139_quick_review_before_gen_desc),
                    checked = simple.reviewBeforeGenerating,
                    enabled = !center.visionSetupSaving,
                    onCheckedChange = { review ->
                        onSavePolicy(simple.copy(reviewBeforeGenerating = review).toPolicy(policy))
                    },
                    modifier = Modifier.testTag("book-settings-simple-review")
                )
            }
            MoReadRowDivider()
        }
        MoReadBlock {
            Text(
                stringResource(
                    R.string.v134_book_settings_auto_summary,
                    modeLabel(policy.mode),
                    densityLabel(policy.density),
                    policy.preGenerateChapters
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("book-settings-auto-summary")
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = onReconfigure,
                    enabled = !center.visionSetupSaving,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("book-settings-reconfigure")
                ) {
                    Text(stringResource(R.string.v132_book_settings_reconfigure),
                        style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onSaveAsDefault,
                    enabled = !center.defaultPolicySaving && !center.visionSetupSaving,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("book-settings-save-default")
                ) {
                    Text(stringResource(R.string.v132_book_settings_save_default),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            center.defaultPolicyNotice?.let { notice ->
                Text(
                    notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (center.defaultPolicyNoticeIsError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("book-settings-default-notice")
                )
            }
        }
        MoReadRowDivider()
        MoReadSwitchRow(
            title = stringResource(R.string.v132_book_settings_analysis_book),
            subtitle = stringResource(R.string.v142_book_settings_analysis_book_desc),
            checked = useOverride,
            enabled = !characterState.busy,
            onCheckedChange = { useOverride = it; onSetBookAnalysisOverride(it, bookEnabled) },
            modifier = Modifier.testTag("nai-analysis-book-override")
        )
        if (useOverride) {
            MoReadRowDivider()
            MoReadSwitchRow(
                title = stringResource(R.string.v132_book_settings_analysis_enabled),
                checked = bookEnabled,
                enabled = !characterState.busy,
                onCheckedChange = { bookEnabled = it; onSetBookAnalysisOverride(true, it) },
                modifier = Modifier.testTag("nai-analysis-book-enabled")
            )
        }
    }
}

@Composable
private fun BookStyleSection(
    bookId: Long,
    styleStore: StylePresetStore?,
    enabled: Boolean,
    onStyleChanged: () -> Unit
) {
    val context = LocalContext.current
    val store = remember(context, styleStore) {
        styleStore ?: StylePresetStore(File(context.filesDir, "nai-vision/style-presets-v1.json"))
    }
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val state = remember(store, bookId, revision) {
        runCatching { store.load() }.getOrDefault(StylePresetState())
    }
    val overrideId = state.bookStyleOverrides[bookId]
    val hasOverride = overrideId != null
    val activeStyle = state.activeStyleForBook(bookId)
    val activeName = activeStyle?.let { stylePresetName(it) }
        ?: stringResource(R.string.v134_book_settings_style_none)
    val canEdit = enabled && !busy
    val fallbackId = state.presets.firstOrNull()?.id

    fun mutate(action: () -> Unit) {
        if (!canEdit) return
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { action() } }
            busy = false
            revision += 1
            onStyleChanged()
        }
    }

    MoReadSection(
        title = stringResource(R.string.v134_book_settings_style_title),
        icon = Icons.Outlined.Palette,
        tone = SemanticSlot.KNOWLEDGE
    ) {
        MoReadSwitchRow(
            title = stringResource(R.string.pb_book_style_override_title),
            subtitle = stringResource(
                if (hasOverride) R.string.pb_book_style_override_on
                else R.string.pb_book_style_override_off
            ),
            checked = hasOverride,
            enabled = canEdit,
            onCheckedChange = { enabledOverride ->
                if (enabledOverride && !hasOverride) {
                    val target = activeStyle?.id ?: state.globalStyleId ?: fallbackId
                    if (target != null) mutate { store.setBookStyle(bookId, target) }
                } else if (!enabledOverride && hasOverride) {
                    mutate { store.clearBookStyle(bookId) }
                }
            },
            modifier = Modifier.testTag("book-settings-style-toggle")
        )
        if (hasOverride && state.presets.isNotEmpty()) {
            MoReadRowDivider()
            MoReadBlock {
                Text(
                    stringResource(R.string.v134_book_settings_style_summary, activeName, stringResource(R.string.v134_book_settings_style_book)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("book-settings-style-summary")
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.presets.forEach { preset ->
                        FilterChip(
                            selected = overrideId == preset.id,
                            enabled = canEdit,
                            onClick = { if (overrideId != preset.id) mutate { store.setBookStyle(bookId, preset.id) } },
                            label = { Text(stylePresetName(preset), maxLines = 1) },
                            modifier = Modifier.testTag("book-settings-style-${preset.id}")
                        )
                    }
                }
            }
        }
    }
}