package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.settings.shotLimitLabel
import com.mozhi.reader.ui.components.ShotLimitWheelPickerSheet

@Composable
internal fun ReaderIllustrationShotLimitRow(
    maxShotsPerChapter: Int,
    onMaxShotsPerChapterChange: (Int) -> Unit,
    ink: Color,
    muted: Color,
    modifier: Modifier = Modifier
) {
    var pickerOpen by remember { mutableStateOf(false) }

    Surface(
        onClick = { pickerOpen = true },
        shape = RoundedCornerShape(14.dp),
        color = ink.copy(alpha = 0.045f),
        border = BorderStroke(1.dp, ink.copy(alpha = 0.10f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("reader-illustration-shot-limit-row")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.v139_quick_shot_limit_label),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = ink,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = shotLimitLabel(maxShotsPerChapter),
                style = MaterialTheme.typography.labelLarge,
                color = muted,
                modifier = Modifier.testTag("reader-illustration-shot-limit-value")
            )
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = muted.copy(alpha = 0.75f),
                modifier = Modifier.size(18.dp)
            )
        }
    }

    if (pickerOpen) {
        ShotLimitWheelPickerSheet(
            current = maxShotsPerChapter,
            onDismiss = { pickerOpen = false },
            onConfirm = { picked ->
                pickerOpen = false
                onMaxShotsPerChapterChange(picked)
            }
        )
    }
}
