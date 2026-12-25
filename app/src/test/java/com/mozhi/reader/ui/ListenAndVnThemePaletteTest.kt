package com.mozhi.reader.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.mozhi.reader.feature.listen.listenPlayerPalette
import com.mozhi.reader.feature.reader.novelvn.VnCeladonInk
import com.mozhi.reader.feature.reader.novelvn.VnSage
import com.mozhi.reader.feature.reader.novelvn.vnSpeakerAccent
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenAndVnThemePaletteTest {

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    @Test
    fun listenPlayerPalettesSeparateDayPaperAndNightInk() {
        val light = listenPlayerPalette(dark = false)
        val dark = listenPlayerPalette(dark = true)

        assertTrue("Light backdrop should be bright Xuan paper", light.backdropBase.luminance() > 0.85f)
        assertTrue("Dark backdrop should be deep ink", dark.backdropBase.luminance() < 0.05f)
        assertTrue("Light mode should soften cover blur glow", light.coverBlurAlpha < 0.3f)
        assertTrue("Dark mode should keep full cover blur backdrop", dark.coverBlurAlpha == 1f)

        assertTrue("Light ink contrast >= 7:1", contrast(light.ink, light.backdropBase) >= 7f)
        assertTrue("Light muted contrast >= 4.5:1", contrast(light.inkMuted, light.backdropBase) >= 4.5f)
        assertTrue("Light play button contrast >= 7:1", contrast(light.primaryButtonContent, light.primaryButtonBg) >= 7f)
        assertTrue("Dark ink contrast >= 7:1", contrast(dark.ink, dark.backdropBase) >= 7f)
        assertTrue("Dark play button contrast >= 7:1", contrast(dark.primaryButtonContent, dark.primaryButtonBg) >= 7f)
    }

    @Test
    fun vnSpeakerAndControlAccentsStayReadableInBothThemes() {
        val paper = Color(0xFFF5F1E8)
        val night = Color(0xFF0D161B)
        assertTrue("Day celadon accent readable on Xuan paper", contrast(VnCeladonInk, paper) >= 4.5f)
        assertTrue("Night sage accent readable on ink scrim", contrast(VnSage, night) >= 4.5f)

        val daySpeaker = vnSpeakerAccent("林晚", dark = false)
        val nightSpeaker = vnSpeakerAccent("林晚", dark = true)
        assertNotEquals(daySpeaker, nightSpeaker)
        assertTrue("Day speaker readable on Xuan paper", contrast(daySpeaker, paper) >= 4.5f)
        assertTrue("Night speaker readable on ink scrim", contrast(nightSpeaker, night) >= 4.5f)
    }
}
