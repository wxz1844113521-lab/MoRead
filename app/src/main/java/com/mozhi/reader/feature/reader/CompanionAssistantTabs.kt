package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.PersonaEntity
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterScreen
import com.mozhi.reader.ui.components.safeTopPadding

internal const val COMPANION_ASSISTANT_TAB_COMPANION = "companion"
internal const val COMPANION_ASSISTANT_TAB_ILLUSTRATION = "illustration"

/** 归一化阅读助手分栏参数；未知值一律落回伴读，旧生图分区参数视为生图。 */
internal fun companionAssistantTab(raw: String?): String = when (raw?.trim()?.lowercase()) {
    "illustration", "image", "images", "studio", "gen",
    "create", "gallery", "characters", "lore", "worldbook" -> COMPANION_ASSISTANT_TAB_ILLUSTRATION
    else -> COMPANION_ASSISTANT_TAB_COMPANION
}

/** 阅读助手顶部：角色/会话顶栏 + 伴读｜生图 分段切换。 */
@Composable
internal fun CompanionAssistantTopBar(
    embedded: Boolean,
    persona: PersonaEntity?,
    personas: List<PersonaEntity>,
    bookTitle: String,
    personaMenuExpanded: Boolean,
    isStreaming: Boolean,
    palette: ReaderPalette,
    activeTab: String,
    onSelectTab: (String) -> Unit,
    onBack: () -> Unit,
    onOpenPersonaMenu: () -> Unit,
    onDismissPersonaMenu: () -> Unit,
    onSelectPersona: (Long) -> Unit,
    onNewConversation: () -> Unit,
    onShowConversations: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        CompanionChatHeader(
            embedded = embedded,
            persona = persona,
            personas = personas,
            bookTitle = bookTitle,
            personaMenuExpanded = personaMenuExpanded,
            isStreaming = isStreaming,
            palette = palette,
            onBack = onBack,
            onOpenPersonaMenu = onOpenPersonaMenu,
            onDismissPersonaMenu = onDismissPersonaMenu,
            onSelectPersona = onSelectPersona,
            onNewConversation = onNewConversation,
            onShowConversations = onShowConversations
        )
        CompanionAssistantTabs(selected = activeTab, onSelect = onSelectTab, palette = palette)
    }
}

/** 极轻纸墨分段切换：伴读 ｜ 生图。 */
@Composable
internal fun CompanionAssistantTabs(
    selected: String,
    onSelect: (String) -> Unit,
    palette: ReaderPalette,
    modifier: Modifier = Modifier
) {
    val active = companionAssistantTab(selected)
    Box(
        modifier.fillMaxWidth().padding(bottom = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = palette.glassStrong,
            contentColor = palette.onBackground,
            border = BorderStroke(1.dp, palette.glassBorder),
            modifier = Modifier.testTag("companion-assistant-tabs")
        ) {
            Row(
                Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompanionAssistantTabItem(
                    tab = COMPANION_ASSISTANT_TAB_COMPANION,
                    label = stringResource(R.string.v134_assistant_tab_companion),
                    selected = active == COMPANION_ASSISTANT_TAB_COMPANION,
                    palette = palette,
                    onClick = { onSelect(COMPANION_ASSISTANT_TAB_COMPANION) }
                )
                CompanionAssistantTabItem(
                    tab = COMPANION_ASSISTANT_TAB_ILLUSTRATION,
                    label = stringResource(R.string.v134_assistant_tab_illustration),
                    selected = active == COMPANION_ASSISTANT_TAB_ILLUSTRATION,
                    palette = palette,
                    onClick = { onSelect(COMPANION_ASSISTANT_TAB_ILLUSTRATION) }
                )
            }
        }
    }
}

@Composable
private fun CompanionAssistantTabItem(
    tab: String,
    label: String,
    selected: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit
) {
    val background = if (selected) palette.accentContainer else Color.Transparent
    val foreground = if (selected) palette.accent else palette.muted
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 5.dp)
            .testTag("companion-assistant-tab-$tab"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = foreground,
            maxLines = 1
        )
    }
}

/** 阅读助手的「生图」分栏：顶栏之下直接嵌入精简 3-Tab 的书内智绘中心。 */
@Composable
internal fun CompanionIllustrationTab(
    bookId: Long,
    chapterIndex: Int,
    illustrationSection: String,
    incomingIllustration: ReaderIllustrationRequest?,
    onIllustrationConsumed: (ReaderIllustrationRequest) -> Unit,
    onOpenGlobalImageSettings: () -> Unit,
    onBack: () -> Unit,
    palette: ReaderPalette,
    topBar: @Composable () -> Unit
) {
    Column(Modifier.fillMaxSize().background(palette.background)) {
        Box(Modifier.fillMaxWidth().background(palette.background).safeTopPadding()) {
            topBar()
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            IllustrationCenterScreen(
                bookId = bookId,
                chapterIndex = chapterIndex,
                initialSection = illustrationSection,
                incomingSelection = incomingIllustration,
                onSelectionConsumed = onIllustrationConsumed,
                onBack = onBack,
                onOpenGlobalSettings = onOpenGlobalImageSettings,
                embeddedInAssistant = true
            )
        }
    }
}