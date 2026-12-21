package com.mozhi.reader.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationSimpleState
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.illustration.automation.toSimpleState
import com.mozhi.reader.feature.illustrationv2.center.IllustrationDiagnosticCard
import com.mozhi.reader.feature.illustrationv2.center.densityLabel
import com.mozhi.reader.feature.illustrationv2.center.modeLabel
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSwitchRow

private val defaultModeChoices = listOf(
    IllustrationAutomationMode.MANUAL,
    IllustrationAutomationMode.SMART_ASSISTED,
    IllustrationAutomationMode.AUTO_ILLUSTRATION,
    IllustrationAutomationMode.IMMERSIVE
)

private val defaultDensityChoices = listOf(
    IllustrationDensity.MINIMAL,
    IllustrationDensity.STANDARD,
    IllustrationDensity.RICH,
    IllustrationDensity.COMIC,
    IllustrationDensity.ADAPTIVE,
    IllustrationDensity.CUSTOM
)

private val defaultPregenChoices = listOf(0, 1, 3, 5, 10)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun NewBookDefaultPolicySheet(
    global: ImageGenGlobalState,
    onSaveDefault: (IllustrationAutomationPolicy) -> Unit,
    onDismiss: () -> Unit
) {
    val saved = global.configuredPolicy
    var mode by remember(saved) { mutableStateOf((saved ?: IllustrationAutomationPolicy()).mode) }
    var density by remember(saved) { mutableStateOf((saved ?: IllustrationAutomationPolicy()).density) }
    var pregen by remember(saved) { mutableStateOf((saved ?: IllustrationAutomationPolicy()).preGenerateChapters) }
    var immersiveAuthorized by remember(saved) {
        mutableStateOf((saved ?: IllustrationAutomationPolicy()).immersiveAuthorized)
    }
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 8.dp).padding(bottom = 16.dp)
                .testTag("image-gen-policy-sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.v134_settings_policy_sheet_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("image-gen-defaults-close")) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.v134_settings_policy_close))
                }
            }
            val simple = IllustrationAutomationPolicy(
                mode = mode,
                density = density,
                preGenerateChapters = pregen,
                immersiveAuthorized = immersiveAuthorized
            ).toSimpleState()
            MoReadSection {
                MoReadSwitchRow(
                    title = stringResource(R.string.v139_quick_auto_title),
                    subtitle = stringResource(
                        if (simple.autoIllustrateWhileReading) R.string.v139_quick_auto_desc_on
                        else R.string.v139_quick_auto_desc_off
                    ),
                    checked = simple.autoIllustrateWhileReading,
                    enabled = !global.saving,
                    onCheckedChange = { enabled ->
                        val next = simple.copy(autoIllustrateWhileReading = enabled)
                            .toPolicy(IllustrationAutomationPolicy(density = density, preGenerateChapters = pregen))
                        mode = next.mode
                        immersiveAuthorized = next.immersiveAuthorized
                    },
                    modifier = Modifier.testTag("image-gen-defaults-simple-auto")
                )
                if (simple.autoIllustrateWhileReading) {
                    MoReadSwitchRow(
                        title = stringResource(R.string.v139_quick_review_before_gen),
                        subtitle = stringResource(R.string.v139_quick_review_before_gen_desc),
                        checked = simple.reviewBeforeGenerating,
                        enabled = !global.saving,
                        onCheckedChange = { review ->
                            val next = simple.copy(reviewBeforeGenerating = review)
                                .toPolicy(IllustrationAutomationPolicy(density = density, preGenerateChapters = pregen))
                            mode = next.mode
                            immersiveAuthorized = next.immersiveAuthorized
                        },
                        modifier = Modifier.testTag("image-gen-defaults-simple-review")
                    )
                }
            }
            MoReadSection {
                MoReadBlock(title = stringResource(R.string.v132_image_gen_defaults_mode)) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        defaultModeChoices.forEach { option ->
                            PolicyPill(
                                text = modeLabel(option),
                                selected = mode == option,
                                enabled = !global.saving,
                                onClick = { mode = option },
                                modifier = Modifier.testTag("image-gen-defaults-mode-${option.name.lowercase()}")
                            )
                        }
                    }
                }
            }
            MoReadSection {
                MoReadBlock(title = stringResource(R.string.v132_image_gen_defaults_density)) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        defaultDensityChoices.forEach { option ->
                            PolicyPill(
                                text = densityLabel(option),
                                selected = density == option,
                                enabled = !global.saving,
                                onClick = { density = option },
                                modifier = Modifier.testTag("image-gen-defaults-density-${option.name.lowercase()}")
                            )
                        }
                    }
                }
            }
            MoReadSection {
                MoReadBlock(title = stringResource(R.string.v134_settings_policy_pregen_title)) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        defaultPregenChoices.forEach { option ->
                            PolicyPill(
                                text = stringResource(R.string.v134_settings_policy_pregen_option, option),
                                selected = pregen == option,
                                enabled = !global.saving,
                                onClick = { pregen = option },
                                modifier = Modifier.testTag("image-gen-defaults-pregen-$option")
                            )
                        }
                    }
                }
            }
            if (mode == IllustrationAutomationMode.IMMERSIVE) {
                MoReadSection {
                    MoReadSwitchRow(
                        title = stringResource(R.string.vision_wizard_immersive_authorize),
                        checked = immersiveAuthorized,
                        enabled = !global.saving,
                        onCheckedChange = { immersiveAuthorized = it },
                        modifier = Modifier.testTag("image-gen-defaults-immersive-auth")
                    )
                }
            }
            Button(
                onClick = {
                    onSaveDefault(
                        IllustrationAutomationPolicy(
                            mode = mode,
                            density = density,
                            // 本页不暴露自定义张数：沿用已保存值，避免改模式时把它悄悄重置成默认 4。
                            customImageCount = saved?.customImageCount ?: 4,
                            preGenerateChapters = pregen,
                            immersiveAuthorized = mode == IllustrationAutomationMode.IMMERSIVE && immersiveAuthorized
                        )
                    )
                },
                enabled = !global.saving && (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().testTag("image-gen-defaults-save")
            ) { Text(stringResource(R.string.v132_image_gen_defaults_save)) }
            global.notice?.let { notice ->
                Text(
                    notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (global.noticeIsError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun PolicyPill(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = CircleShape
    val background = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val foreground = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = foreground, maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiagnosticsSheet(onDismiss: () -> Unit) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 8.dp).padding(bottom = 16.dp)
                .testTag("image-gen-diag-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.v134_settings_diag_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("image-gen-diag-close")) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.iv2_center_close))
                }
            }
            IllustrationDiagnosticCard()
        }
    }
}
