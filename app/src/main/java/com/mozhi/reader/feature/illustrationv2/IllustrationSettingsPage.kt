package com.mozhi.reader.feature.illustrationv2

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import com.mozhi.reader.ui.components.MoReadSection

@Composable
fun IllustrationSettingsPage(settings: GenerationSettingsSummary, rules: IllustrationRulesSummary,
    notices: List<IllustrationNotice>, actions: IllustrationActions, modifier: Modifier = Modifier) {
    MoReadSecondaryPage(title = stringResource(R.string.iv2_generation_settings),
        onBack = actions::onBack, modifier = modifier) {
        item {
            MoReadSection(title = stringResource(R.string.iv2_current_scheme)) {
                SettingsSummary(settings, actions)
                if (!settings.configured) Text(stringResource(R.string.iv2_not_configured),
                    Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            }
        }
        item { IllustrationRules(rules, actions) }
        if (notices.isNotEmpty()) item { IllustrationNotices(notices) }
        item {
            MoReadSection(footer = stringResource(R.string.iv2_settings_note)) {
                Text(stringResource(R.string.iv2_local_preview_note), Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
