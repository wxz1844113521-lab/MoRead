package com.mozhi.reader.feature.listen

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.mozhi.reader.ui.theme.LocalMoReadColors
import com.mozhi.reader.ui.theme.isDarkTheme

@Immutable
internal data class ListenPlayerPalette(
    val isDark: Boolean,
    val backdropBase: Color,
    val coverBlurAlpha: Float,
    val scrimTop: Color,
    val scrimMid: Color,
    val scrimBottom: Color,
    val ink: Color,
    val inkMuted: Color,
    val inkSubtle: Color,
    val glassBg: Color,
    val glassBgActive: Color,
    val glassBorder: Color,
    val glassBorderActive: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val trackBg: Color,
    val trackBorder: Color,
    val accentGold: Color,
    val accentGoldText: Color,
    val accentGoldBorder: Color,
    val accentGoldSelectedBg: Color,
    val accentGoldSelectedText: Color,
    val sliderActive: Color,
    val sliderInactive: Color,
    val coverPlaceholderBg: Color,
    val coverPlaceholderBorder: Color,
    val coverPlaceholderTint: Color,
    val primaryButtonBg: Color,
    val primaryButtonContent: Color,
    val secondaryButtonContent: Color,
    val producedBadgeBg: Color,
    val producedBadgeBorder: Color,
    val producedBadgeText: Color,
    val roleFallback: Color
) {
    val scrimColors: List<Color> get() = listOf(scrimTop, scrimMid, scrimBottom)
}

internal fun listenPlayerPalette(dark: Boolean): ListenPlayerPalette = if (dark) {
    ListenPlayerPalette(
        isDark = true,
        backdropBase = Color(0xFF101012),
        coverBlurAlpha = 1f,
        scrimTop = Color.Black.copy(alpha = 0.62f),
        scrimMid = Color.Black.copy(alpha = 0.40f),
        scrimBottom = Color.Black.copy(alpha = 0.78f),
        ink = Color(0xFFF3F1EC),
        inkMuted = Color(0xFFF3F1EC).copy(alpha = 0.62f),
        inkSubtle = Color(0xFFF3F1EC).copy(alpha = 0.56f),
        glassBg = Color.White.copy(alpha = 0.10f),
        glassBgActive = Color.White.copy(alpha = 0.20f),
        glassBorder = Color.White.copy(alpha = 0.18f),
        glassBorderActive = Color.White.copy(alpha = 0.42f),
        cardBg = Color(0xFF1A1918).copy(alpha = 0.82f),
        cardBorder = Color.White.copy(alpha = 0.14f),
        trackBg = Color.White.copy(alpha = 0.08f),
        trackBorder = Color.White.copy(alpha = 0.12f),
        accentGold = Color(0xFFE0C48A),
        accentGoldText = Color(0xFFE8D39E),
        accentGoldBorder = Color(0xFFE0C48A).copy(alpha = 0.42f),
        accentGoldSelectedBg = Color(0xFFE0C48A).copy(alpha = 0.28f),
        accentGoldSelectedText = Color(0xFFF5E6C1),
        sliderActive = Color(0xFFF3F1EC),
        sliderInactive = Color.White.copy(alpha = 0.22f),
        coverPlaceholderBg = Color.White.copy(alpha = 0.06f),
        coverPlaceholderBorder = Color.White.copy(alpha = 0.16f),
        coverPlaceholderTint = Color.White.copy(alpha = 0.50f),
        primaryButtonBg = Color(0xFFF3F1EC),
        primaryButtonContent = Color(0xFF17171A),
        secondaryButtonContent = Color(0xFFF3F1EC).copy(alpha = 0.86f),
        producedBadgeBg = Color(0xFFE0C48A).copy(alpha = 0.18f),
        producedBadgeBorder = Color(0xFFE0C48A).copy(alpha = 0.55f),
        producedBadgeText = Color(0xFFE8D39E),
        roleFallback = Color(0xFFE0C48A)
    )
} else {
    val ink = Color(0xFF1F1C18)
    val gold = Color(0xFF8A652E)
    ListenPlayerPalette(
        isDark = false,
        backdropBase = Color(0xFFF5F1E8),
        coverBlurAlpha = 0.20f,
        scrimTop = Color(0xFFF5F1E8).copy(alpha = 0.78f),
        scrimMid = Color(0xFFF5F1E8).copy(alpha = 0.62f),
        scrimBottom = Color(0xFFF0EAE0).copy(alpha = 0.90f),
        ink = ink,
        inkMuted = Color(0xFF5D564B),
        inkSubtle = Color(0xFF736B5E),
        glassBg = Color(0xFFFFFCF7).copy(alpha = 0.78f),
        glassBgActive = Color(0xFFEDE3D1).copy(alpha = 0.94f),
        glassBorder = ink.copy(alpha = 0.12f),
        glassBorderActive = gold.copy(alpha = 0.45f),
        cardBg = Color(0xFFFFFCF7).copy(alpha = 0.86f),
        cardBorder = ink.copy(alpha = 0.10f),
        trackBg = ink.copy(alpha = 0.06f),
        trackBorder = ink.copy(alpha = 0.08f),
        accentGold = gold,
        accentGoldText = Color(0xFF7A5622),
        accentGoldBorder = gold.copy(alpha = 0.38f),
        accentGoldSelectedBg = gold.copy(alpha = 0.16f),
        accentGoldSelectedText = Color(0xFF5B3E16),
        sliderActive = ink,
        sliderInactive = ink.copy(alpha = 0.14f),
        coverPlaceholderBg = Color(0xFFEBE4D6).copy(alpha = 0.88f),
        coverPlaceholderBorder = ink.copy(alpha = 0.12f),
        coverPlaceholderTint = Color(0xFF6B6254).copy(alpha = 0.68f),
        primaryButtonBg = ink,
        primaryButtonContent = Color(0xFFFAF7F0),
        secondaryButtonContent = Color(0xFF2E2A24).copy(alpha = 0.86f),
        producedBadgeBg = gold.copy(alpha = 0.12f),
        producedBadgeBorder = gold.copy(alpha = 0.38f),
        producedBadgeText = Color(0xFF6B491A),
        roleFallback = Color(0xFF7A5622)
    )
}

@Composable
internal fun rememberListenPlayerPalette(dark: Boolean = isDarkTheme()): ListenPlayerPalette =
    remember(dark) { listenPlayerPalette(dark) }

@Composable
internal fun listenTransportButtonColors(
    palette: ListenPlayerPalette,
    primary: Boolean
): ButtonColors {
    val classic = LocalMoReadColors.current.colorScheme.isClassic
    val scheme = MaterialTheme.colorScheme
    return ButtonDefaults.buttonColors(
        containerColor = when {
            classic && primary -> palette.primaryButtonBg
            classic -> Color.Transparent
            primary -> scheme.primary
            else -> scheme.primaryContainer
        },
        contentColor = when {
            classic && primary -> palette.primaryButtonContent
            classic -> palette.secondaryButtonContent
            primary -> scheme.onPrimary
            else -> scheme.onPrimaryContainer
        }
    )
}
