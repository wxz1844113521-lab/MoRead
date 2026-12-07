package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationQueueEntity
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.MoReadPill
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.time.format.DateTimeFormatter

/**
 * 统计与日志：把工作台已有的作品、队列记录读成一张运行概览。
 *
 * 这里不新增数据库表，也不在后台记录事件；所有数字都在打开页面时从当前数据现算，
 * 因此清理作品、删除队列后不会残留过期统计。
 */
internal fun LazyListScope.insightsPage(state: StudioState, actions: StudioActions) {
    // 这里在 LazyListScope 构建期同步算一次纯数据，成本与图库数量同级，
    // 不能放进 remember（本函数不是 @Composable）。
    val insights = StudioWorkbench.insights(state.gallery, state.queue, System.currentTimeMillis())
    item("insights-overview") { InsightsOverview(insights) }
    item("insights-trend") { InsightsTrend(insights) }
    item("insights-queue") { InsightsQueue(insights, actions) }
    item("insights-storage") { InsightsStorage(state) }
    if (insights.recent.isNotEmpty()) {
        item("insights-recent-title") {
            Text(
                stringResource(R.string.image_studio_insights_recent),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
            )
        }
        items(insights.recent, key = { "insight-${it.id}" }) { row ->
            RecentQueueRow(row)
        }
    }
}

@Composable
private fun InsightsOverview(insights: GenerationInsights) {
    MoReadSection(
        title = stringResource(R.string.image_studio_insights_overview),
        icon = Icons.Outlined.BarChart,
        footer = stringResource(R.string.image_studio_insights_hint)
    ) {
        Column(
            Modifier.padding(MoReadSpacing.l).testTag("insights-overview"),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                InsightStat(
                    stringResource(R.string.image_studio_insights_total),
                    insights.totalWorks.toString(),
                    Modifier.weight(1f)
                )
                InsightStat(
                    stringResource(R.string.image_studio_insights_favorites),
                    insights.favoriteWorks.toString(),
                    Modifier.weight(1f)
                )
                InsightStat(
                    stringResource(R.string.image_studio_insights_week),
                    insights.weekWorks.toString(),
                    Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                InsightStat(
                    stringResource(R.string.image_studio_insights_today),
                    insights.todayWorks.toString(),
                    Modifier.weight(1f)
                )
                InsightStat(
                    stringResource(R.string.image_studio_insights_success),
                    insights.successRate?.let { rate ->
                        stringResource(
                            R.string.image_studio_insights_rate_value,
                            (rate * 100).toInt()
                        )
                    } ?: stringResource(R.string.image_studio_insights_no_rate),
                    Modifier.weight(1f)
                )
                InsightStat(
                    stringResource(R.string.image_studio_insights_queue_total),
                    insights.queueTotal.toString(),
                    Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun InsightStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InsightsTrend(insights: GenerationInsights) {
    val max = insights.days.maxOfOrNull { it.works } ?: 0
    val formatter = remember { DateTimeFormatter.ofPattern("MM/dd") }
    MoReadSection(
        title = stringResource(R.string.image_studio_insights_trend),
        footer = stringResource(R.string.image_studio_insights_trend_hint)
    ) {
        Column(
            Modifier.padding(MoReadSpacing.l).testTag("insights-trend"),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
        ) {
            if (max == 0) {
                Text(
                    stringResource(R.string.image_studio_insights_trend_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                Modifier.fillMaxWidth().height(96.dp),
                horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.xs),
                verticalAlignment = Alignment.Bottom
            ) {
                insights.days.forEach { day ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Text(
                            day.works.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val fraction = if (max == 0) 0f else day.works.toFloat() / max
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(if (day.works == 0) 3.dp else (8 + fraction * 56).dp)
                                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                .background(
                                    if (day.works == 0) fieldContainerColor()
                                    else MaterialTheme.colorScheme.primary.copy(alpha = .78f)
                                )
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
                insights.days.forEach { day ->
                    Text(
                        day.date.format(formatter),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun InsightsQueue(insights: GenerationInsights, actions: StudioActions) {
    MoReadSection(title = stringResource(R.string.image_studio_insights_queue)) {
        Column(
            Modifier.padding(MoReadSpacing.l).testTag("insights-queue"),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
        ) {
            if (insights.queueTotal == 0) {
                Text(
                    stringResource(R.string.image_studio_insights_queue_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    stringResource(R.string.image_studio_insights_queue_done, insights.queueDone),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stringResource(R.string.image_studio_insights_queue_failed, insights.queueFailed),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stringResource(R.string.image_studio_insights_queue_pending, insights.queuePending),
                    style = MaterialTheme.typography.bodyMedium
                )
                MoReadButton(
                    stringResource(R.string.image_studio_insights_open_queue),
                    { actions.workbenchTab(WorkbenchTab.QUEUE) },
                    Modifier.testTag("insights-open-queue"),
                    style = MoReadButtonStyle.Outlined
                )
            }
        }
    }
}

@Composable
private fun InsightsStorage(state: StudioState) {
    val total = remember(state.gallery) {
        state.gallery.sumOf { item ->
            runCatching { File(item.imagePath).length() }.getOrDefault(0L)
        }
    }
    val formats = remember(state.gallery) { StudioWorkbench.storageByFormat(state.gallery) }
    MoReadSection(title = stringResource(R.string.image_studio_insights_storage)) {
        Column(
            Modifier.padding(MoReadSpacing.l).testTag("insights-storage"),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)
        ) {
            Text(
                stringResource(R.string.image_studio_storage_total, StudioWorkbench.formatBytes(total)),
                style = MaterialTheme.typography.bodyMedium
            )
            if (formats.isEmpty()) {
                Text(
                    stringResource(R.string.image_studio_storage_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    formats.joinToString(" · ") { (format, count) -> "$format $count" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RecentQueueRow(row: IllustrationQueueEntity) {
    val created = remember(row.createdAt) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(row.createdAt))
    }
    MoReadSection(modifier = Modifier.testTag("insight-recent-${row.id}")) {
        Column(Modifier.padding(MoReadSpacing.m), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.image_studio_chapter, row.chapterIndex + 1),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall
                )
                MoReadPill(stringResource(queueStatusLabel(row.status)))
            }
            Text(
                row.sourceText.ifBlank { created },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                created,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (row.error.isNotBlank()) {
                Text(
                    row.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun queueStatusLabel(status: String): Int = when (status) {
    "done" -> R.string.image_studio_queue_done
    "failed" -> R.string.image_studio_queue_failed
    "running" -> R.string.image_studio_queue_running
    else -> R.string.image_studio_queue_pending
}
