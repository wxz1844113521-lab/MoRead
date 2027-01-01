package com.mozhi.reader.feature.listen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.speech.TheaterSettings

/**
 * Compact opaque-backed single-row theater controls placed in the listen bottom panel:
 * 1) Delivery style dual toggle (Natural / Theater) — never clears cached old chapters.
 * 2) Local ambient bed entry ("Off" or "Light rain · 25%") opening the wheel picker sheet.
 */
@Composable
fun TheaterListenBottomRows(
    settings: TheaterSettings,
    activeAmbientScene: TheaterAmbientScene,
    onStyleChange: (NarrationStyle) -> Unit,
    onOpenAmbient: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenVoiceTone: (() -> Unit)? = null
) {
    val palette = rememberListenPlayerPalette()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Single-line compact glass toggle for Natural / Theater delivery style.
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.cardBg,
            border = BorderStroke(0.8.dp, palette.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.theater_narration_style_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.ink.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = palette.trackBg,
                    border = BorderStroke(0.8.dp, palette.trackBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        StyleToggleSegment(
                            label = stringResource(R.string.theater_narration_style_natural),
                            selected = settings.narrationStyle == NarrationStyle.NATURAL,
                            palette = palette,
                            onClick = { onStyleChange(NarrationStyle.NATURAL) }
                        )
                        StyleToggleSegment(
                            label = stringResource(R.string.theater_narration_style_theater),
                            selected = settings.narrationStyle == NarrationStyle.THEATER,
                            palette = palette,
                            onClick = { onStyleChange(NarrationStyle.THEATER) }
                        )
                    }
                }
            }
        }

        // Single-line voice tonal polish entry when wired by the host player.
        if (onOpenVoiceTone != null) {
            val voiceText = voiceEnhancementSummary(settings)
            val voiceColored = settings.voiceProfile != com.mozhi.reader.core.speech.VoiceEnhancementProfile.ORIGINAL
            Surface(
                onClick = onOpenVoiceTone,
                shape = RoundedCornerShape(14.dp),
                color = palette.cardBg,
                border = BorderStroke(
                    0.8.dp,
                    if (voiceColored) palette.accentGoldBorder else palette.cardBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = if (voiceColored) palette.accentGoldText else palette.inkMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.dt_voice_row_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.ink.copy(alpha = 0.86f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = voiceText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (voiceColored) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (voiceColored) palette.accentGoldText else palette.inkSubtle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = palette.inkSubtle,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Single-line collapsed ambient bed entry ("Off" or "Light rain · 25%").
        val ambientText = theaterAmbientSummary(settings, activeAmbientScene)
        val ambientOn = activeAmbientScene != TheaterAmbientScene.OFF ||
            settings.ambientScene != TheaterAmbientScene.OFF
        Surface(
            onClick = onOpenAmbient,
            shape = RoundedCornerShape(14.dp),
            color = palette.cardBg,
            border = BorderStroke(
                0.8.dp,
                if (ambientOn) palette.accentGoldBorder else palette.cardBorder
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = null,
                    tint = if (ambientOn) palette.accentGoldText else palette.inkMuted,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.theater_ambient_row_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.ink.copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = ambientText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (ambientOn) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (ambientOn) palette.accentGoldText else palette.inkSubtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = palette.inkSubtle,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun StyleToggleSegment(
    label: String,
    selected: Boolean,
    palette: ListenPlayerPalette,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) palette.accentGoldSelectedBg else Color.Transparent,
        border = if (selected && !palette.isDark) {
            BorderStroke(0.6.dp, palette.accentGoldBorder.copy(alpha = 0.65f))
        } else {
            null
        },
        contentColor = if (selected) palette.accentGoldSelectedText else palette.inkMuted
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}
