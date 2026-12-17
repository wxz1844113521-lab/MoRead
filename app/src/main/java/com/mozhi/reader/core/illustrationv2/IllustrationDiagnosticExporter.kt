package com.mozhi.reader.core.illustrationv2

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class IllustrationDiagnosticEntry(
    val timestamp: Long,
    val action: String,
    val targetId: String,
    val sourceTag: String,
    val remainingCount: Int
)

@Serializable
data class IllustrationDiagnosticSummary(
    val generatedAt: Long,
    val totalRetainedEntries: Int,
    val exportedEntries: Int,
    val maxRecentEntries: Int,
    val auditFileBytes: Long,
    val actionCounts: Map<String, Int>,
    val redactionApplied: Boolean = true
)

@Serializable
data class IllustrationDiagnosticPackage(
    val schemaVersion: Int = 1,
    val generatedAt: Long,
    val summary: IllustrationDiagnosticSummary,
    val entries: List<IllustrationDiagnosticEntry>
)

/**
 * 脱敏诊断包导出器：只读取 [IllustrationAuditLog] 的元信息摘要与最近条目，
 * 所有输出字段都先经过 [redactSensitiveText] 强脱敏，避免任何 Key / Bearer 令牌 /
 * Base64 长串或超长用户正文随诊断包泄漏。
 */
class IllustrationDiagnosticExporter(
    private val auditLog: IllustrationAuditLog,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val recentLimit: Int = DEFAULT_RECENT_LIMIT
) {
    private val json = Json { encodeDefaults = true; prettyPrint = true }

    fun recentEntryCount(): Int = auditLog.entries().size

    fun buildPackage(limit: Int = recentLimit): IllustrationDiagnosticPackage =
        buildPackageAt(limit, clock())

    fun exportJson(limit: Int = recentLimit): String =
        json.encodeToString(IllustrationDiagnosticPackage.serializer(), buildPackage(limit))

    fun exportToFile(
        cacheDir: File,
        limit: Int = recentLimit,
        timestamp: Long = clock()
    ): File {
        val directory = File(cacheDir, EXPORT_DIR_NAME)
        require(directory.isDirectory || directory.mkdirs()) { "无法创建诊断导出目录" }
        val target = File(directory, "$FILE_PREFIX$timestamp$FILE_SUFFIX")
        val packageToWrite = buildPackageAt(limit, timestamp)
        AtomicFileStore.writeText(
            target = target,
            text = json.encodeToString(IllustrationDiagnosticPackage.serializer(), packageToWrite),
            backupFile = null
        )
        return target
    }

    private fun buildPackageAt(limit: Int, generatedAt: Long): IllustrationDiagnosticPackage {
        val all = auditLog.entries()
        val safeLimit = limit.coerceAtLeast(0)
        val selected = if (safeLimit == 0) emptyList() else all.takeLast(safeLimit)
        val entries = selected.map { entry ->
            IllustrationDiagnosticEntry(
                timestamp = entry.timestamp,
                action = redactSensitiveText(entry.action),
                targetId = redactSensitiveText(entry.targetId),
                sourceTag = redactSensitiveText(entry.sourceTag),
                remainingCount = entry.remainingCount.coerceAtLeast(0)
            )
        }
        val actionCounts = all.groupingBy { redactSensitiveText(it.action) }.eachCount()
        return IllustrationDiagnosticPackage(
            generatedAt = generatedAt,
            summary = IllustrationDiagnosticSummary(
                generatedAt = generatedAt,
                totalRetainedEntries = all.size,
                exportedEntries = entries.size,
                maxRecentEntries = safeLimit,
                auditFileBytes = auditLog.file.takeIf { it.isFile }?.length() ?: 0L,
                actionCounts = actionCounts.toSortedMap()
            ),
            entries = entries
        )
    }

    companion object {
        const val DEFAULT_RECENT_LIMIT = 50
        const val EXPORT_DIR_NAME = "export"
        const val FILE_PREFIX = "moread-illustration-diag-"
        const val FILE_SUFFIX = ".json"

        /** 与 IllustrationSessionRepository 的审计日志保持同一位置：filesDir/nai-sessions/sessions-audit.jsonl。 */
        fun sessionAuditLogFile(filesDir: File): File =
            File(File(filesDir, "nai-sessions"), "sessions-audit.jsonl")

        fun redactSensitiveText(text: String): String = redact(text)
    }
}

const val DIAGNOSTIC_MAX_TEXT_LENGTH = 160
private const val REDACTED_TEXT = "[REDACTED_TEXT]"
private const val REDACTION_TRUNCATED_SUFFIX = "…[TRUNCATED]"

private val BEARER_PATTERN = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""")
private val SK_KEY_PATTERN = Regex("""(?i)\bsk-[A-Za-z0-9_-]+""")
private val PST_KEY_PATTERN = Regex("""(?i)\bpst-[A-Za-z0-9_-]+""")
private val API_KEY_PATTERN = Regex(
    """(?i)((?:["']?(?:x-)?api[_-]?key["']?)\s*[=:]\s*)("[^"]*"|'[^']*'|[^\s,;&}\]]+)"""
)
private val DATA_URL_PATTERN = Regex("""(?i)data:image/[a-z0-9.+-]+;base64,[A-Za-z0-9+/=]+""")
private val BASE64_PATTERN = Regex("""[A-Za-z0-9+/_-]{40,}={0,2}""")
private val LONG_CJK_PATTERN = Regex(
    """[\u3000-\u303f\u3040-\u30ff\u3400-\u4dbf\u4e00-\u9fff\uac00-\ud7af\uff00-\uffef]{24,}"""
)
private val LONG_PROSE_PATTERN = Regex(
    """\b[A-Za-z][A-Za-z0-9'",.;:!?()\-]*(?:\s+[A-Za-z0-9'",.;:!?()\-]+){9,}"""
)

/** 顶层便捷入口，等价于 [IllustrationDiagnosticExporter.redactSensitiveText]。 */
fun redactSensitiveText(text: String): String = IllustrationDiagnosticExporter.redactSensitiveText(text)

private fun redact(input: String): String {
    if (input.isEmpty()) return input
    var result = input
    result = BEARER_PATTERN.replace(result, "[REDACTED_TOKEN]")
    result = API_KEY_PATTERN.replace(result, "[REDACTED_API_KEY]")
    result = SK_KEY_PATTERN.replace(result, "[REDACTED_KEY]")
    result = PST_KEY_PATTERN.replace(result, "[REDACTED_KEY]")
    result = DATA_URL_PATTERN.replace(result, "[REDACTED_IMAGE]")
    result = BASE64_PATTERN.replace(result, "[REDACTED_BASE64]")
    result = LONG_CJK_PATTERN.replace(result, REDACTED_TEXT)
    result = LONG_PROSE_PATTERN.replace(result, REDACTED_TEXT)
    if (result.length > DIAGNOSTIC_MAX_TEXT_LENGTH) {
        val keep = DIAGNOSTIC_MAX_TEXT_LENGTH - REDACTION_TRUNCATED_SUFFIX.length
        result = result.take(keep.coerceAtLeast(0)) + REDACTION_TRUNCATED_SUFFIX
    }
    return result
}