package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.PersonaEntity
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 2A：收起态柔雾半透明玻璃球，点击展开完整角色头像。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CompanionOrbTest {
    @get:Rule val compose = createComposeRule()

    private fun palette(dark: Boolean) = ReaderPalette(
        background = if (dark) Color(0xFF121212) else Color(0xFFF7F2E8),
        onBackground = if (dark) Color(0xFFEDEDED) else Color(0xFF222222),
        muted = Color.Gray,
        glass = Color(0xCCFFFFFF),
        glassStrong = if (dark) Color(0xFF2A2A2A) else Color(0xFFFFFDF8),
        glassBorder = if (dark) Color(0x33FFFFFF) else Color(0x22000000),
        accent = Color.Black,
        accentContainer = Color.White,
        onAccent = Color.White,
        scrim = Color.Black,
        isDark = dark
    )

    @Test fun collapsedOrbUsesSoftFrostedGlassInsteadOfSolidAccent() {
        listOf(false, true).forEach { dark ->
            val p = palette(dark)
            assertEquals(p.glassStrong.copy(alpha = 0.88f), companionOrbCollapsedColor(p))
            assertEquals(p.onBackground.copy(alpha = 0.72f), companionOrbCollapsedTint(p))
            assertNotEquals("收起态不得再用刺眼的实心强调色", p.accent, companionOrbCollapsedColor(p))
            assertEquals(15.dp, COMPANION_ORB_ICON_SIZE)
        }
    }

    @Test fun collapsedTapExpandsToPersonaAvatarAndSecondTapOpensAssistant() {
        var opened = 0
        val persona = PersonaEntity(
            id = 1L, name = "阿墨", personality = "温柔", isRoleplay = true, createdAt = 1L
        )
        compose.setContent {
            MoReadTheme(AppearanceSettings()) {
                Box(Modifier.size(360.dp, 720.dp)) {
                    DraggableCompanionOrb(
                        persona = persona,
                        palette = palette(false),
                        visible = true,
                        onClick = { opened++ }
                    )
                }
            }
        }
        compose.onNodeWithTag("companion-orb-collapsed", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("companion-orb").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("companion-orb-expanded", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("阿", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("companion-orb").performClick()
        compose.waitForIdle()
        assertEquals(1, opened)
    }
}