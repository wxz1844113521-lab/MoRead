package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationDensity

/**
 * 智绘设置共用的纸墨卡片外壳。全局生图设置页、本书设置抽屉与诊断卡都走这一层，
 * 保证圆角、描边与标题层级一致。
 */
@Composable
internal fun IllustrationSettingsCard(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                trailing?.invoke()
            }
            content()
        }
    }
}

/** 单行开关：标题占满剩余宽度、开关靠右，供全局页与本书抽屉复用。 */
@Composable
internal fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
            modifier = Modifier.testTag(tag))
    }
}

@Composable
internal fun modeLabel(mode: IllustrationAutomationMode): String = stringResource(when (mode) {
    IllustrationAutomationMode.MANUAL -> R.string.illustration_automation_mode_manual
    IllustrationAutomationMode.SMART_ASSISTED -> R.string.illustration_automation_mode_smart
    IllustrationAutomationMode.AUTO_ILLUSTRATION -> R.string.illustration_automation_mode_auto
    IllustrationAutomationMode.IMMERSIVE -> R.string.illustration_automation_mode_immersive
})

@Composable
internal fun densityLabel(density: IllustrationDensity): String = stringResource(when (density) {
    IllustrationDensity.MINIMAL -> R.string.illustration_automation_density_minimal
    IllustrationDensity.STANDARD -> R.string.illustration_automation_density_standard
    IllustrationDensity.RICH -> R.string.illustration_automation_density_rich
    IllustrationDensity.COMIC -> R.string.illustration_automation_density_comic
    IllustrationDensity.ADAPTIVE -> R.string.illustration_automation_density_adaptive
    IllustrationDensity.CUSTOM -> R.string.illustration_automation_density_custom
})