package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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

/** Compact snapshot of the currently active illustration recipe shown at the top of panels. */
data class IllustrationRecipeBarState(
    val isStPresetMode: Boolean = false,
    val modeLabel: String = "",
    val styleName: String = "",
    val schemeName: String = "",
    val characterCount: Int = 0,
    val uncensoredModelName: String? = null,
    val showUncensoredChip: Boolean = false,
    val hasStyleWarning: Boolean = false,
    val hasSchemeWarning: Boolean = false,
    val hasUncensoredWarning: Boolean = false
)

/**
 * Shared top "Active Recipe Bar" showing `[Mode] · [Style] · [Scheme] · [Cast: N] · [Uncensored]`.
 * Missing or abnormal entries display a warm-red indicator dot and open in-place repair on tap.
 */
@Composable
fun IllustrationRecipeBar(
    state: IllustrationRecipeBarState,
    modifier: Modifier = Modifier,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accent: Color = MaterialTheme.colorScheme.primary,
    surfaceColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    onClickMode: () -> Unit = {},
    onClickStyle: () -> Unit = {},
    onClickScheme: () -> Unit = {},
    onClickCharacters: () -> Unit = {},
    onClickUncensored: () -> Unit = {}
) {
    val modeText = state.modeLabel.ifBlank {
        stringResource(
            if (state.isStPresetMode) R.string.v139_recipe_mode_st else R.string.v139_recipe_mode_builtin
        )
    }
    val styleText = state.styleName.ifBlank { stringResource(R.string.v139_recipe_style_unset) }
    val schemeText = state.schemeName.ifBlank { stringResource(R.string.v139_recipe_scheme_unset) }
    val castText = stringResource(R.string.v139_recipe_characters_count, state.characterCount)
    val warningColor = Color(0xFFB53B2C)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("illustration-recipe-bar"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RecipeCapsule(
            text = modeText,
            highlight = state.isStPresetMode,
            warning = false,
            ink = ink,
            muted = muted,
            accent = accent,
            warningColor = warningColor,
            surfaceColor = surfaceColor,
            borderColor = borderColor,
            tag = "recipe-chip-mode",
            onClick = onClickMode
        )
        RecipeCapsule(
            text = styleText,
            highlight = false,
            warning = state.hasStyleWarning || state.styleName.isBlank(),
            ink = ink,
            muted = muted,
            accent = accent,
            warningColor = warningColor,
            surfaceColor = surfaceColor,
            borderColor = borderColor,
            tag = "recipe-chip-style",
            onClick = onClickStyle
        )
        RecipeCapsule(
            text = schemeText,
            highlight = false,
            warning = state.hasSchemeWarning || state.schemeName.isBlank(),
            ink = ink,
            muted = muted,
            accent = accent,
            warningColor = warningColor,
            surfaceColor = surfaceColor,
            borderColor = borderColor,
            tag = "recipe-chip-scheme",
            onClick = onClickScheme
        )
        RecipeCapsule(
            text = castText,
            highlight = state.characterCount > 0,
            warning = false,
            ink = ink,
            muted = muted,
            accent = accent,
            warningColor = warningColor,
            surfaceColor = surfaceColor,
            borderColor = borderColor,
            tag = "recipe-chip-cast",
            onClick = onClickCharacters
        )
        if (state.showUncensoredChip || !state.uncensoredModelName.isNullOrBlank()) {
            val uncensoredText = state.uncensoredModelName?.takeIf(String::isNotBlank)
                ?: stringResource(R.string.v139_recipe_uncensored_unset)
            RecipeCapsule(
                text = uncensoredText,
                highlight = !state.uncensoredModelName.isNullOrBlank(),
                warning = state.hasUncensoredWarning || state.uncensoredModelName.isNullOrBlank(),
                ink = ink,
                muted = muted,
                accent = Color(0xFF9C412A),
                warningColor = warningColor,
                surfaceColor = surfaceColor,
                borderColor = borderColor,
                tag = "recipe-chip-uncensored",
                onClick = onClickUncensored
            )
        }
    }
}

@Composable
private fun RecipeCapsule(
    text: String,
    highlight: Boolean,
    warning: Boolean,
    ink: Color,
    muted: Color,
    accent: Color,
    warningColor: Color,
    surfaceColor: Color,
    borderColor: Color,
    tag: String,
    onClick: () -> Unit
) {
    val bg = when {
        warning -> warningColor.copy(alpha = 0.10f)
        highlight -> accent.copy(alpha = 0.12f)
        else -> surfaceColor
    }
    val stroke = when {
        warning -> warningColor.copy(alpha = 0.48f)
        highlight -> accent.copy(alpha = 0.36f)
        else -> borderColor
    }
    val textColor = when {
        warning -> warningColor
        highlight -> accent
        else -> ink.takeIf { text.isNotBlank() } ?: muted
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, stroke),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (warning) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(warningColor)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (highlight || warning) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
