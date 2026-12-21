package com.mozhi.reader.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.settings.ShotLimitChips

@Composable
internal fun ReaderIllustrationShotLimitRow(
    maxShotsPerChapter: Int,
    onMaxShotsPerChapterChange: (Int) -> Unit,
    ink: androidx.compose.ui.graphics.Color,
    muted: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().testTag("reader-illustration-shot-limit-row"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            text = stringResource(R.string.v139_exec_shots_title),
            style = MaterialTheme.typography.labelLarge,
            color = ink
        )
        Text(
            text = stringResource(R.string.v139_quick_shot_limit_hint),
            style = MaterialTheme.typography.labelSmall,
            color = muted
        )
        ShotLimitChips(
            selected = maxShotsPerChapter,
            onSelect = onMaxShotsPerChapterChange,
            tagPrefix = "reader-shot-limit"
        )
    }
}
