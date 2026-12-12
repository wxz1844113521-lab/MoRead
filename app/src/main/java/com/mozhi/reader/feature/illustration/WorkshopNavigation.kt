package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageBillingTier
import com.mozhi.reader.core.media.usesNovelAiDialect
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.sectionDivider

@Composable
internal fun WorkshopPrimaryTabBar(
    activeTab: DrawingWorkshopTab,
    onSelect: (DrawingWorkshopTab) -> Unit
) {
    val tabs = listOf(
        DrawingWorkshopTab.HOME to stringResource(R.string.image_workflow_home),
        DrawingWorkshopTab.STYLES to stringResource(R.string.image_generation_preset),
        DrawingWorkshopTab.ADVANCED to stringResource(R.string.image_workflow_advanced)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("workshop-primary-tabs"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        tabs.forEach { (tab, label) ->
            val selected = tab == activeTab || (tab == DrawingWorkshopTab.ADVANCED && activeTab !in listOf(DrawingWorkshopTab.HOME, DrawingWorkshopTab.STYLES))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer
                        else fieldContainerColor()
                    )
                    .then(
                        if (selected) Modifier.border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            RoundedCornerShape(10.dp)
                        ) else Modifier
                    )
                    .clickable { onSelect(tab) }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .testTag("workshop-tab-${tab.routeArg}"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun <T> WorkshopSubTabStrip(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { (item, label) ->
            val active = item == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(
                        if (active) MaterialTheme.colorScheme.secondaryContainer
                        else fieldContainerColor()
                    )
                    .clickable { onSelect(item) }
                    .padding(vertical = 7.dp, horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun WorkshopApiStatusBar(
    apiState: com.mozhi.reader.feature.settings.ImageGenSettingsUiState,
    onClick: () -> Unit
) {
    val settings = apiState.settings
    val configured = apiState.isLoaded && (apiState.hasApiKey || settings.provider == ImageApiProvider.SD_WEBUI)
    val dotColor = when {
        !configured -> MaterialTheme.colorScheme.error
        settings.usesNovelAiDialect() && settings.estimatedBillingTier() == ImageBillingTier.PAID_ANLAS ->
            MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val statusText = if (!configured) {
        stringResource(R.string.drawing_workshop_status_unconfigured)
    } else {
        stringResource(
            R.string.drawing_workshop_status_active,
            settings.provider.labelShort(),
            settings.model.ifBlank { settings.effectiveSize }
        )
    }
    Surface(
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("workshop-status-bar")
    ) {
        Column {
            HorizontalDivider(color = sectionDivider())
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun ImageApiProvider.labelShort(): String = stringResource(
    when (this) {
        ImageApiProvider.OPENAI_IMAGES -> R.string.image_gen_provider_openai_images
        ImageApiProvider.OPENAI_CHAT -> R.string.image_gen_provider_openai_chat
        ImageApiProvider.NOVELAI -> R.string.image_gen_provider_novelai
        ImageApiProvider.SD_WEBUI -> R.string.image_gen_provider_sd_webui
        ImageApiProvider.GEMINI -> R.string.image_gen_provider_gemini
        ImageApiProvider.GROK -> R.string.image_gen_provider_grok
        ImageApiProvider.COMFYUI -> R.string.image_gen_provider_comfyui
    }
)
