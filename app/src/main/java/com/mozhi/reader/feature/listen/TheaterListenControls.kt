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
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Single-line dual toggle for Natural / Theater delivery style.
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1A1918).copy(alpha = 0.88f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.theater_narration_style_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFF3F1EC).copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
                ) {
                    Row(
                        modifier = Modifier.padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        StyleToggleSegment(
                            label = stringResource(R.string.theater_narration_style_natural),
                            selected = settings.narrationStyle == NarrationStyle.NATURAL,
                            onClick = { onStyleChange(NarrationStyle.NATURAL) }
                        )
                        StyleToggleSegment(
                            label = stringResource(R.string.theater_narration_style_theater),
                            selected = settings.narrationStyle == NarrationStyle.THEATER,
                            onClick = { onStyleChange(NarrationStyle.THEATER) }
                        )
                    }
                }
            }
        }
        Text(
            text = stringResource(
                if (settings.narrationStyle == NarrationStyle.NATURAL) {
                    R.string.theater_narration_style_natural_desc
                } else {
                    R.string.theater_narration_style_theater_desc
                }
            ) + " · " + stringResource(R.string.theater_narration_style_hint),
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFF3F1EC).copy(alpha = 0.54f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        // Single-line collapsed ambient bed entry ("Off" or "Light rain · 25%").
        val ambientText = theaterAmbientSummary(settings, activeAmbientScene)
        val ambientOn = activeAmbientScene != TheaterAmbientScene.OFF ||
            settings.ambientScene != TheaterAmbientScene.OFF
        Surface(
            onClick = onOpenAmbient,
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1A1918).copy(alpha = 0.88f),
            border = BorderStroke(
                1.dp,
                if (ambientOn) Color(0xFFE0C48A).copy(alpha = 0.42f)
                else Color.White.copy(alpha = 0.14f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = null,
                    tint = if (ambientOn) Color(0xFFE8D39E) else Color(0xFFF3F1EC).copy(alpha = 0.72f),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.theater_ambient_row_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFF3F1EC).copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = ambientText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (ambientOn) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (ambientOn) Color(0xFFE8D39E) else Color(0xFFF3F1EC).copy(alpha = 0.62f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = Color(0xFFF3F1EC).copy(alpha = 0.56f),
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
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) Color(0xFFE0C48A).copy(alpha = 0.28f) else Color.Transparent,
        contentColor = if (selected) Color(0xFFF5E6C1) else Color(0xFFF3F1EC).copy(alpha = 0.68f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
        )
    }
}
