package com.mozhi.reader.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ui.theme.isDarkTheme
import com.mozhi.reader.ui.theme.sectionHairline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val COLLAPSED_ISSUE_LIMIT = 2

/** Resolves local image channel capabilities for observability without sending any network request. */
internal suspend fun resolveAuditCapabilitiesSafely(
    resolver: suspend () -> ImageCapabilities
): ImageCapabilities? = withContext(Dispatchers.IO) {
    try {
        resolver()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

/**
 * Compact paper-ink live audit strip for style preset editing.
 * Stays quiet as a single hairline row when healthy, and highlights up to 2 highest-priority
 * suggestions (expandable to show all) when risks or channel notes apply.
 */
@Composable
internal fun StylePresetAuditBanner(
    fixedPositive: String,
    negative: String = "",
    capabilities: ImageCapabilities? = null,
    hasStyleRefs: Boolean = false,
    modifier: Modifier = Modifier
) {
    val report = remember(fixedPositive, negative, capabilities, hasStyleRefs) {
        auditStylePrompt(
            fixedPositive = fixedPositive,
            negative = negative,
            capabilities = capabilities,
            hasStyleRefs = hasStyleRefs
        )
    }
    StylePresetAuditBannerContent(report = report, modifier = modifier)
}

@Composable
internal fun StylePresetAuditBannerContent(
    report: StylePresetAuditReport,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val dark = isDarkTheme()
    val hasWarnings = report.hasWarnings
    val actionable = report.actionableIssues
    val showWarningTone = hasWarnings
    val warnAccent = if (dark) Color(0xFFFCD34D) else Color(0xFF92400E)
    val warnBg = if (dark) Color(0xFFF59E0B).copy(alpha = 0.11f) else Color(0xFFB45309).copy(alpha = 0.07f)
    val warnBorder = if (dark) Color(0xFFF59E0B).copy(alpha = 0.34f) else Color(0xFFB45309).copy(alpha = 0.28f)
    val okAccent = MaterialTheme.colorScheme.onSurfaceVariant
    val bgColor = when {
        showWarningTone -> warnBg
        actionable.isNotEmpty() -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = if (dark) 0.5f else 0.75f)
        else -> Color.Transparent
    }
    val borderColor = if (showWarningTone) warnBorder else sectionHairline()
    val meterColor = if (report.budgetRatio > STYLE_PREFIX_WARN_RATIO) warnAccent else MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    val capBadgeText = report.capabilityIssue?.let { capabilityShortLabel(it.code) }
    val visibleIssues = if (expanded) report.issues else actionable.take(COLLAPSED_ISSUE_LIMIT)
    val hiddenCount = (if (expanded) 0 else report.issues.size - visibleIssues.size).coerceAtLeast(0)
    val canExpand = actionable.size > COLLAPSED_ISSUE_LIMIT || (expanded && report.issues.size > COLLAPSED_ISSUE_LIMIT)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(0.7.dp, borderColor),
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("style-audit-banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = if (actionable.isEmpty()) 6.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (canExpand) Modifier.clickable { expanded = !expanded }
                        else Modifier
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = when {
                        showWarningTone -> Icons.Outlined.ErrorOutline
                        actionable.isNotEmpty() -> Icons.Outlined.Info
                        else -> Icons.Outlined.CheckCircle
                    },
                    contentDescription = null,
                    tint = if (showWarningTone) warnAccent else okAccent.copy(alpha = 0.8f),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = stringResource(
                        R.string.v142_audit_budget_meter,
                        report.prefixCharCount,
                        report.budgetChars,
                        report.budgetPercent
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = if (showWarningTone) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (showWarningTone) warnAccent else okAccent,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("style-audit-meter")
                )
                if (capBadgeText != null) {
                    Text(
                        text = capBadgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = okAccent.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("style-audit-cap-badge")
                    )
                } else if (actionable.isEmpty()) {
                    Text(
                        text = stringResource(R.string.v142_audit_status_healthy),
                        style = MaterialTheme.typography.labelSmall,
                        color = okAccent.copy(alpha = 0.75f),
                        maxLines = 1
                    )
                }
                if (canExpand) {
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = if (showWarningTone) warnAccent else okAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (report.prefixCharCount > 0 || showWarningTone) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(report.budgetRatio.coerceIn(0f, 1f))
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(meterColor)
                    )
                }
            }

            AnimatedVisibility(visible = visibleIssues.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    visibleIssues.forEach { issue ->
                        val itemColor = if (issue.severity == StyleAuditSeverity.WARNING) warnAccent else okAccent
                        Text(
                            text = formatAuditIssue(issue),
                            style = MaterialTheme.typography.labelSmall,
                            color = itemColor.copy(alpha = if (issue.severity == StyleAuditSeverity.WARNING) 0.96f else 0.88f),
                            modifier = Modifier.testTag("style-audit-issue-${issue.code.name}")
                        )
                    }
                    if (canExpand && (hiddenCount > 0 || expanded)) {
                        Text(
                            text = if (expanded) {
                                stringResource(R.string.v142_audit_collapse)
                            } else {
                                stringResource(R.string.v142_audit_expand_all, report.issues.size)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (showWarningTone) warnAccent else MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { expanded = !expanded }
                                .padding(top = 1.dp)
                                .testTag("style-audit-toggle")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun capabilityShortLabel(code: StyleAuditCode): String? = when (code) {
    StyleAuditCode.CHARACTER_LOCK_SUPPORTED -> stringResource(R.string.v142_audit_cap_char_lock_short)
    StyleAuditCode.CHANNEL_VIBE_ONLY -> stringResource(R.string.v142_audit_cap_vibe_only_short)
    StyleAuditCode.CHANNEL_NO_REFERENCES -> stringResource(R.string.v142_audit_cap_no_refs_short)
    else -> null
}

@Composable
private fun formatAuditIssue(issue: StyleAuditIssue): String = when (issue.code) {
    StyleAuditCode.PREFIX_TOO_LONG ->
        stringResource(R.string.v142_audit_issue_prefix_too_long, issue.count)
    StyleAuditCode.UNBALANCED_SYNTAX ->
        stringResource(R.string.v142_audit_issue_unbalanced_syntax, issue.detail)
    StyleAuditCode.DUPLICATE_TAGS ->
        stringResource(R.string.v142_audit_issue_duplicate_tags, issue.count, issue.detail)
    StyleAuditCode.EXCLUSIVE_STYLE_YIELD ->
        stringResource(R.string.v142_audit_issue_exclusive_style_yield)
    StyleAuditCode.CHARACTER_LOCK_SUPPORTED ->
        stringResource(R.string.v142_audit_cap_char_lock)
    StyleAuditCode.CHANNEL_VIBE_ONLY ->
        stringResource(R.string.v142_audit_cap_vibe_only)
    StyleAuditCode.CHANNEL_NO_REFERENCES ->
        stringResource(R.string.v142_audit_cap_no_refs)
}
