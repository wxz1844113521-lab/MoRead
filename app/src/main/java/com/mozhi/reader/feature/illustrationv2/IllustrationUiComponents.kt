package com.mozhi.reader.feature.illustrationv2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadSection
import java.io.File

@Composable
internal fun IllustrationNotices(notices: List<IllustrationNotice>) {
    notices.forEach { notice ->
        Surface(
            color = if (notice.blocking) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
        ) { Text(notice.message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall) }
    }
}
@Composable
internal fun IllustrationLink(title: String, detail: String, onClick: () -> Unit) {
    TextButton(onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", style = MaterialTheme.typography.titleLarge)
    }
}
@Composable
internal fun IllustrationRules(summary: IllustrationRulesSummary, actions: IllustrationActions) {
    MoReadSection {
        IllustrationLink(stringResource(R.string.iv2_rules),
            summary.title.ifBlank { stringResource(R.string.iv2_rules_missing) }, actions::onOpenRules)
        if (summary.detail.isNotBlank()) Text(summary.detail,
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
        if (summary.warnings.isNotEmpty()) Column(Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) { IllustrationNotices(summary.warnings) }
    }
}
@Composable
internal fun IllustrationImage(version: IllustrationVersionUi?, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center) {
        if (version?.assetAvailable == true && !version.localImagePath.isNullOrBlank()) {
            AsyncImage(model = File(version.localImagePath), contentDescription = version.label,
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(28.dp))
                Text(stringResource(R.string.iv2_no_image), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
@Composable
internal fun shotStatusText(status: ShotStatus): String = stringResource(when (status) {
    ShotStatus.NOT_STARTED -> R.string.iv2_not_started
    ShotStatus.ANALYZING -> R.string.iv2_analyzing
    ShotStatus.NEEDS_REVIEW -> R.string.iv2_needs_review
    ShotStatus.REVIEWED -> R.string.iv2_reviewed
    ShotStatus.GENERATING -> R.string.iv2_generating
    ShotStatus.CANDIDATE -> R.string.iv2_candidate
    ShotStatus.ADOPTED -> R.string.iv2_adopted
    ShotStatus.FAILED -> R.string.iv2_failed
    ShotStatus.UNKNOWN -> R.string.iv2_unknown
})
@Composable
internal fun IllustrationStatus(shot: IllustrationShotUi) {
    Surface(shape = RoundedCornerShape(6.dp),
        color = if (shot.status == ShotStatus.ADOPTED) MaterialTheme.colorScheme.tertiaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(shotStatusText(shot.status), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall)
    }
}
@Composable
internal fun IllustrationFooter(label: String, enabled: Boolean, tag: String, onClick: () -> Unit,
    supporting: String? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Button(onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) { Text(label) }
        supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
