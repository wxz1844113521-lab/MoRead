package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.PixivConnectionCheckResult
import com.mozhi.reader.core.media.PixivAiFilter
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivFetchMode
import com.mozhi.reader.core.media.PixivOrder
import com.mozhi.reader.core.media.PixivRatingMode
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSwitchRow
import com.mozhi.reader.ui.theme.SemanticSlot

/** Paper-ink minimalist configuration section for the Pixiv Companion illustration channel. */
@Composable
internal fun PixivSchemeEditorSection(
    proxyBaseUrl: String,
    onProxyBaseUrlChange: (String) -> Unit,
    apiKeyAlias: String,
    hasSavedCookie: Boolean,
    keyRevision: Int = 0,
    cookieInput: String,
    cookieVisible: Boolean,
    clearCookiePending: Boolean,
    onCookieInputChange: (String) -> Unit,
    onToggleCookieVisible: () -> Unit,
    onClearCookie: () -> Unit,
    hasUnsavedConnectionChanges: Boolean = false,
    viewModel: PixivCompanionViewModel = hiltViewModel()
) {
    val cfg by viewModel.settings.collectAsStateWithLifecycle()
    val checkState by viewModel.checkState.collectAsStateWithLifecycle()
    val maskedSaved = remember(apiKeyAlias, hasSavedCookie, keyRevision, clearCookiePending) {
        if (clearCookiePending || !hasSavedCookie) "" else viewModel.savedMaskedCookie(apiKeyAlias)
    }
    var activePicker by remember { mutableStateOf<PixivPickerKind?>(null) }

    // Connection & Account
    MoReadSection(
        title = stringResource(R.string.pixiv_section_connection),
        icon = Icons.Outlined.CloudDone,
        tone = SemanticSlot.AI
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = proxyBaseUrl,
                onValueChange = onProxyBaseUrlChange,
                label = { Text(stringResource(R.string.pixiv_proxy_url_label), maxLines = 1) },
                supportingText = { Text(stringResource(R.string.pixiv_proxy_url_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("pixiv-proxy-url")
            )
            OutlinedTextField(
                value = cookieInput,
                onValueChange = onCookieInputChange,
                label = { Text(stringResource(R.string.pixiv_cookie_label), maxLines = 1) },
                supportingText = { Text(stringResource(R.string.pixiv_cookie_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = if (cookieVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = onToggleCookieVisible, modifier = Modifier.testTag("pixiv-cookie-toggle")) {
                        Icon(
                            if (cookieVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("pixiv-cookie-input")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (maskedSaved.isNotEmpty()) {
                        stringResource(R.string.pixiv_cookie_saved, maskedSaved)
                    } else {
                        stringResource(R.string.pixiv_cookie_missing)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (maskedSaved.isNotEmpty()) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (maskedSaved.isNotEmpty()) {
                    TextButton(onClick = onClearCookie, modifier = Modifier.testTag("pixiv-cookie-clear")) {
                        Text(stringResource(R.string.pixiv_cookie_clear), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            OutlinedButton(
                onClick = { viewModel.checkConnection(proxyBaseUrl, cookieInput, apiKeyAlias) },
                enabled = !checkState.checking,
                modifier = Modifier.fillMaxWidth().testTag("pixiv-check-connection")
            ) {
                if (checkState.checking) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.pixiv_checking),
                        modifier = Modifier.padding(start = 8.dp)
                    )
                } else {
                    Text(stringResource(R.string.pixiv_check_btn))
                }
            }
            checkState.result?.let { result ->
                Text(
                    text = formatPixivCheckResult(result),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (result.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("pixiv-check-result")
                )
            }
            Text(
                text = stringResource(
                    if (hasUnsavedConnectionChanges) R.string.pixiv_save_hint_unsaved
                    else R.string.pixiv_save_hint
                ),
                style = MaterialTheme.typography.labelSmall,
                color = if (hasUnsavedConnectionChanges) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("pixiv-save-hint")
            )
        }
    }

    // Source & Rating
    MoReadSection(
        title = stringResource(R.string.pixiv_section_source),
        icon = Icons.Outlined.Tune,
        tone = SemanticSlot.AI
    ) {
        MoReadRow(
            title = stringResource(R.string.pixiv_fetch_mode_title),
            subtitle = stringResource(fetchModeLabelRes(cfg.fetchMode)),
            onClick = { activePicker = PixivPickerKind.FETCH_MODE },
            modifier = Modifier.testTag("pixiv-fetch-mode-row")
        )
        MoReadRowDivider(inset = 14.dp)
        MoReadRow(
            title = stringResource(R.string.pixiv_rating_mode_title),
            subtitle = stringResource(ratingModeLabelRes(cfg.mode)),
            onClick = { activePicker = PixivPickerKind.RATING_MODE },
            modifier = Modifier.testTag("pixiv-rating-mode-row")
        )
        MoReadRowDivider(inset = 14.dp)
        MoReadRow(
            title = stringResource(R.string.pixiv_order_title),
            subtitle = stringResource(
                if (cfg.order == PixivOrder.POPULAR_D) R.string.pixiv_order_popular_d_subtitle
                else R.string.pixiv_order_date_d
            ),
            onClick = { activePicker = PixivPickerKind.ORDER },
            modifier = Modifier.testTag("pixiv-order-row")
        )
        MoReadRowDivider(inset = 14.dp)
        MoReadSwitchRow(
            title = stringResource(R.string.pixiv_quality_boost_title),
            subtitle = stringResource(R.string.pixiv_quality_boost_desc),
            checked = cfg.qualityBoost,
            onCheckedChange = { enabled -> viewModel.update { it.copy(qualityBoost = enabled) } },
            modifier = Modifier.testTag("pixiv-quality-boost-switch")
        )
        if (cfg.qualityBoost) {
            MoReadRowDivider(inset = 14.dp)
            MoReadRow(
                title = stringResource(R.string.pixiv_quality_threshold_title),
                subtitle = cfg.qualityThreshold,
                onClick = { activePicker = PixivPickerKind.QUALITY_THRESHOLD },
                modifier = Modifier.testTag("pixiv-quality-threshold-row")
            )
        }
    }

    // Purification & Filters
    MoReadSection(
        title = stringResource(R.string.pixiv_section_filter),
        icon = Icons.Outlined.FilterList,
        tone = SemanticSlot.AI
    ) {
        MoReadRow(
            title = stringResource(R.string.pixiv_ai_filter_title),
            subtitle = stringResource(aiFilterLabelRes(cfg.aiFilter)),
            onClick = { activePicker = PixivPickerKind.AI_FILTER },
            modifier = Modifier.testTag("pixiv-ai-filter-row")
        )
        MoReadRowDivider(inset = 14.dp)
        MoReadSwitchRow(
            title = stringResource(R.string.pixiv_hide_manga_title),
            checked = cfg.hideManga,
            onCheckedChange = { v -> viewModel.update { it.copy(hideManga = v) } },
            modifier = Modifier.testTag("pixiv-hide-manga-switch")
        )
        MoReadRowDivider(inset = 14.dp)
        MoReadSwitchRow(
            title = stringResource(R.string.pixiv_hide_ugoira_title),
            checked = cfg.hideUgoira,
            onCheckedChange = { v -> viewModel.update { it.copy(hideUgoira = v) } },
            modifier = Modifier.testTag("pixiv-hide-ugoira-switch")
        )
        MoReadRowDivider(inset = 14.dp)
        MoReadSwitchRow(
            title = stringResource(R.string.pixiv_scene_purify_title),
            subtitle = stringResource(R.string.pixiv_scene_purify_desc),
            checked = cfg.scenePurify,
            onCheckedChange = { v -> viewModel.update { it.copy(scenePurify = v) } },
            modifier = Modifier.testTag("pixiv-scene-purify-switch")
        )
        MoReadRowDivider(inset = 14.dp)
        MoReadSwitchRow(
            title = stringResource(R.string.pixiv_cg_force_r18_title),
            subtitle = stringResource(R.string.pixiv_cg_force_r18_desc),
            checked = cfg.cgForceR18,
            onCheckedChange = { v -> viewModel.update { it.copy(cgForceR18 = v) } },
            modifier = Modifier.testTag("pixiv-cg-force-r18-switch")
        )
        MoReadRowDivider(inset = 14.dp)
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = cfg.blockedTags,
                onValueChange = { text -> viewModel.update { it.copy(blockedTags = text) } },
                label = { Text(stringResource(R.string.pixiv_blocked_tags_label), maxLines = 1) },
                supportingText = { Text(stringResource(R.string.pixiv_blocked_tags_hint)) },
                singleLine = false,
                minLines = 1,
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("pixiv-blocked-tags")
            )
            Text(
                text = stringResource(R.string.pixiv_pool_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    activePicker?.let { kind ->
        PixivOptionPickerDialog(
            kind = kind,
            settings = cfg,
            onDismiss = { activePicker = null },
            onUpdate = { transform ->
                viewModel.update(transform)
                activePicker = null
            }
        )
    }
}

private enum class PixivPickerKind { FETCH_MODE, RATING_MODE, ORDER, QUALITY_THRESHOLD, AI_FILTER }

@Composable
private fun PixivOptionPickerDialog(
    kind: PixivPickerKind,
    settings: PixivCompanionSettings,
    onDismiss: () -> Unit,
    onUpdate: ((PixivCompanionSettings) -> PixivCompanionSettings) -> Unit
) {
    val titleRes = when (kind) {
        PixivPickerKind.FETCH_MODE -> R.string.pixiv_fetch_mode_title
        PixivPickerKind.RATING_MODE -> R.string.pixiv_rating_mode_title
        PixivPickerKind.ORDER -> R.string.pixiv_order_title
        PixivPickerKind.QUALITY_THRESHOLD -> R.string.pixiv_quality_threshold_title
        PixivPickerKind.AI_FILTER -> R.string.pixiv_ai_filter_title
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (kind) {
                    PixivPickerKind.FETCH_MODE -> PixivFetchMode.entries.forEach { option ->
                        TextButton(
                            onClick = { onUpdate { it.copy(fetchMode = option) } },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(fetchModeLabelRes(option)),
                                color = if (settings.fetchMode == option) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    PixivPickerKind.RATING_MODE -> PixivRatingMode.entries.forEach { option ->
                        TextButton(
                            onClick = { onUpdate { it.copy(mode = option) } },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(ratingModeLabelRes(option)),
                                color = if (settings.mode == option) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    PixivPickerKind.ORDER -> {
                        PixivOrder.entries.forEach { option ->
                            TextButton(
                                onClick = { onUpdate { it.copy(order = option) } },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = stringResource(orderLabelRes(option)),
                                    color = if (settings.order == option) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.pixiv_order_popular_premium_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    PixivPickerKind.QUALITY_THRESHOLD -> PixivCompanionSettings.QUALITY_THRESHOLDS.forEach { tier ->
                        TextButton(
                            onClick = { onUpdate { it.copy(qualityThreshold = tier) } },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = tier,
                                color = if (settings.qualityThreshold == tier) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    PixivPickerKind.AI_FILTER -> PixivAiFilter.entries.forEach { option ->
                        TextButton(
                            onClick = { onUpdate { it.copy(aiFilter = option) } },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(aiFilterLabelRes(option)),
                                color = if (settings.aiFilter == option) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun formatPixivCheckResult(result: PixivConnectionCheckResult): String {
    if (!result.ok) {
        return stringResource(R.string.pixiv_check_failed, result.detail.ifBlank { "error" })
    }
    val isProxy = result.mode == "proxy"
    return when {
        result.loggedIn && isProxy -> stringResource(R.string.pixiv_check_proxy_ok_user, result.userName, result.userId)
        result.loggedIn -> stringResource(R.string.pixiv_check_direct_ok_user, result.userName, result.userId)
        isProxy -> stringResource(R.string.pixiv_check_proxy_ok_guest)
        else -> stringResource(R.string.pixiv_check_direct_ok_guest)
    }
}

private fun fetchModeLabelRes(mode: PixivFetchMode): Int = when (mode) {
    PixivFetchMode.TAG_SEARCH -> R.string.pixiv_fetch_tag_search
    PixivFetchMode.BOOKMARKS -> R.string.pixiv_fetch_bookmarks
    PixivFetchMode.FOLLOWED_ARTISTS -> R.string.pixiv_fetch_followed
    PixivFetchMode.DISCOVERY -> R.string.pixiv_fetch_discovery
}

private fun ratingModeLabelRes(mode: PixivRatingMode): Int = when (mode) {
    PixivRatingMode.SAFE -> R.string.pixiv_rating_safe
    PixivRatingMode.ALL -> R.string.pixiv_rating_all
    PixivRatingMode.R18 -> R.string.pixiv_rating_r18
}

private fun orderLabelRes(order: PixivOrder): Int = when (order) {
    PixivOrder.DATE_D -> R.string.pixiv_order_date_d
    PixivOrder.POPULAR_D -> R.string.pixiv_order_popular_d
}

private fun aiFilterLabelRes(filter: PixivAiFilter): Int = when (filter) {
    PixivAiFilter.ALL -> R.string.pixiv_ai_all
    PixivAiFilter.HIDE_AI -> R.string.pixiv_ai_hide
    PixivAiFilter.ONLY_AI -> R.string.pixiv_ai_only
}
