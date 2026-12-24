package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

@Composable
internal fun DraftConfirmQuickTweakRow(
    enabled: Boolean,
    ink: Color,
    surface: Color,
    hairline: Color,
    onQuickTweak: (String) -> Unit
) {
    val tweaks = listOf(
        R.string.sw2_draft_tweak_tense to R.string.sw2_draft_tweak_hint_tense,
        R.string.sw2_draft_tweak_lighting to R.string.sw2_draft_tweak_hint_lighting,
        R.string.sw2_draft_tweak_rain to R.string.sw2_draft_tweak_hint_rain,
        R.string.sw2_draft_tweak_soft to R.string.sw2_draft_tweak_hint_soft
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 6.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tweaks.forEach { (labelRes, hintRes) ->
            val hint = stringResource(hintRes)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = surface,
                border = BorderStroke(1.dp, hairline),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = enabled) { onQuickTweak(hint) }
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = ink,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
internal fun DraftConfirmBottomBar(
    isDrafting: Boolean,
    isGenerating: Boolean,
    ink: Color,
    hairline: Color,
    primaryColor: Color,
    primaryOnColor: Color,
    onRedraft: () -> Unit,
    onCancelBusy: () -> Unit,
    onConfirmGenerate: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = if (isDrafting || isGenerating) onCancelBusy else onRedraft,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, hairline),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("draft-confirm-redraft-btn")
        ) {
            if (isDrafting) {
                CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = primaryColor)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sw2_gate_cancel_draft), color = ink)
            } else if (isGenerating) {
                Text(stringResource(R.string.sw2_gate_cancel_gen), color = ink)
            } else {
                Icon(Icons.Outlined.Refresh, null, tint = ink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.sw2_draft_redraft), color = ink)
            }
        }
        Button(
            onClick = if (isGenerating) onCancelBusy else onConfirmGenerate,
            enabled = !isDrafting,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = primaryColor, contentColor = primaryOnColor),
            modifier = Modifier.weight(1.35f).heightIn(min = 48.dp).testTag("draft-confirm-generate-btn")
        ) {
            if (isGenerating) {
                CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = primaryOnColor)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sw2_draft_generating))
            } else {
                Text(stringResource(R.string.sw2_draft_confirm_generate), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun MinimalFoldRow(
    label: String,
    preview: String,
    expanded: Boolean,
    ink: Color,
    muted: Color,
    hairline: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, hairline.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = ink)
            Text(preview, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null, tint = muted, modifier = Modifier.size(16.dp)
            )
        }
    }
}
