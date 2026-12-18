package com.mozhi.reader.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot

/**
 * 设置首页「智能服务」分组：文本模型、伴读与独立生图设置入口。
 * 单独成文件，让 SettingsScreen 保持在治理基线以内，也方便后续再加生图相关入口。
 */
@Composable
internal fun AiServicesSettingsSection(
    servicesSubtitle: String,
    onOpenAiServices: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenImageGenSettings: () -> Unit
) {
    MoReadSection(
        title = stringResource(R.string.settings_section_ai),
        icon = Icons.Outlined.AutoAwesome,
        tone = SemanticSlot.AI
    ) {
        MoReadRow(
            icon = Icons.Outlined.Hub,
            title = stringResource(R.string.settings_ai_services),
            subtitle = servicesSubtitle,
            onClick = onOpenAiServices
        )
        MoReadRowDivider()
        MoReadRow(
            icon = Icons.Outlined.Psychology,
            title = stringResource(R.string.settings_ai_companion_title),
            subtitle = stringResource(R.string.settings_companion_summary),
            onClick = onOpenAi
        )
        MoReadRowDivider()
        // 生图与文本模型分开配置：这里直达独立生图设置页，不再绕进智绘中心。
        MoReadRow(
            icon = Icons.Outlined.AutoAwesome,
            title = stringResource(R.string.v132_image_gen_settings_title),
            subtitle = stringResource(R.string.v132_image_gen_settings_summary),
            onClick = onOpenImageGenSettings
        )
    }
}