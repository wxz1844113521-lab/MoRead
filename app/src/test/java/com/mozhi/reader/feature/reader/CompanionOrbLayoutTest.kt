package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CompanionOrbLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val palette = ReaderPalette(
        background = Color.White,
        onBackground = Color.Black,
        muted = Color.Gray,
        glass = Color.White,
        glassStrong = Color.White,
        glassBorder = Color.Gray,
        accent = Color.Black,
        accentContainer = Color.White,
        onAccent = Color.White,
        scrim = Color.Black,
        isDark = false
    )

    @Test
    fun collapsedAndExpandedVisualsStayInsideTheirEdgeSafeArea() {
        assertEquals(30.dp, companionOrbVisualSize(expanded = false, dragging = false))
        assertEquals(42.dp, companionOrbVisualSize(expanded = true, dragging = false))
        assertEquals(6.dp, companionOrbEdgeGap(expanded = false, dragging = false))
        assertEquals(2.dp, companionOrbEdgeGap(expanded = true, dragging = false))
        listOf(false to false, true to false, false to true).forEach { (expanded, dragging) ->
            val visual = companionOrbVisualSize(expanded, dragging)
            val gap = companionOrbEdgeGap(expanded, dragging)
            assertTrue("圆点应完整落在 46dp 命中区域内", visual + gap <= COMPANION_ORB_SIZE)
        }
    }

    @Test
    fun collapsedOrbShowsCompleteIconAndExpandsOnTap() {
        var opened = 0
        compose.setContent {
            MoReadTheme(AppearanceSettings()) {
                Box(Modifier.size(411.dp, 800.dp)) {
                    DraggableCompanionOrb(
                        persona = null,
                        palette = palette,
                        visible = true,
                        onClick = { opened++ }
                    )
                }
            }
        }
        val hit = compose.onNodeWithTag("companion-orb").fetchSemanticsNode().boundsInRoot
        val collapsed = compose.onNodeWithTag("companion-orb-collapsed", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(collapsed.left >= hit.left && collapsed.right <= hit.right)
        assertTrue(collapsed.top >= hit.top && collapsed.bottom <= hit.bottom)
        assertTrue("收起态必须完整留在屏内", collapsed.left >= 0f && collapsed.right <= 411f)

        compose.onNodeWithTag("companion-orb").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("companion-orb-expanded", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("companion-orb").performClick()
        compose.waitForIdle()
        assertEquals(1, opened)
    }
}
