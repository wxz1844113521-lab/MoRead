package com.mozhi.reader.core.illustrationv2

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IllustrationDiagnosticExporterTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun redactSensitiveTextRemovesKeysTokensBase64AndLongProse() {
        val secrets = listOf(
            "sk-live-1234567890abcdef",
            "pst-abcdef123456",
            "eyJhbGciOiJIUzI1NiJ9.payload.signature",
            "my-secret-value",
            "VGhpcyBpcyBhIHZlcnkgbG9uZyBiYXNlNjQgc3RyaW5nIHRoYXQgbXVzdCBiZSByZWRhY3RlZA"
        )
        val longChinese = "她转过身看向雨中的长街，灯火在水洼里摇晃。".repeat(4)
        val longEnglish = "This is a very long private passage that should never leak into diagnostics. ".repeat(3)
        val raw = "Authorization: Bearer ${secrets[2]} " +
            "key1=sk-live-1234567890abcdef key2=pst-abcdef123456 apiKey=my-secret-value " +
            "blob=VGhpcyBpcyBhIHZlcnkgbG9uZyBiYXNlNjQgc3RyaW5nIHRoYXQgbXVzdCBiZSByZWRhY3RlZA== " +
            "正文：$longChinese $longEnglish"

        val redacted = IllustrationDiagnosticExporter.redactSensitiveText(raw)

        secrets.forEach { secret -> assertFalse("leaked $secret", redacted.contains(secret)) }
        assertFalse(redacted.contains(longChinese.take(24)))
        assertFalse(redacted.contains("This is a very long private passage"))
        assertFalse(redacted.contains("Bearer"))
        assertFalse(redacted.contains("apiKey="))
        assertTrue(redacted.contains("[REDACTED_TOKEN]"))
        assertTrue(redacted.contains("[REDACTED_API_KEY]"))
        assertTrue(redacted.contains("[REDACTED_KEY]"))
        assertTrue(redacted.contains("[REDACTED_BASE64]"))
        assertTrue(redacted.contains("[REDACTED_TEXT]"))
        assertTrue(redacted.length <= DIAGNOSTIC_MAX_TEXT_LENGTH)
        assertEquals(redacted, redactSensitiveText(raw))
    }

    @Test
    fun exportedPackageRedactsSecretsAndIncludesSummaryMetadata() {
        val folder = temporary.newFolder()
        val fixedTime = 1_700_000_000_000L
        val log = IllustrationAuditLog(File(folder, "sessions-audit.jsonl"), clock = { fixedTime })
        assertTrue(log.record("deleteSession", "sk-proj-SECRET1234567890", "Bearer super-secret-token", 3))
        assertTrue(log.record("overwriteStore", "session-target", "apiKey=raw-secret-value&x=1", 2))
        val longText = "雨".repeat(80)
        assertTrue(log.record("deletePreset", longText, "IllustrationSessionRepository.update", 1))

        val exporter = IllustrationDiagnosticExporter(log, clock = { fixedTime })
        val payload = exporter.exportJson(limit = 10)

        assertFalse(payload.contains("sk-proj-SECRET1234567890"))
        assertFalse(payload.contains("super-secret-token"))
        assertFalse(payload.contains("raw-secret-value"))
        assertFalse(payload.contains(longText))
        assertTrue(payload.contains("[REDACTED_KEY]"))
        assertTrue(payload.contains("[REDACTED_TOKEN]"))
        assertTrue(payload.contains("[REDACTED_API_KEY]"))
        assertTrue(payload.contains("[REDACTED_TEXT]"))

        val parsed = Json.parseToJsonElement(payload).jsonObject
        assertEquals("1", parsed["schemaVersion"]!!.jsonPrimitive.content)
        assertEquals(fixedTime.toString(), parsed["generatedAt"]!!.jsonPrimitive.content)
        val summary = parsed["summary"]!!.jsonObject
        assertEquals("3", summary["totalRetainedEntries"]!!.jsonPrimitive.content)
        assertEquals("3", summary["exportedEntries"]!!.jsonPrimitive.content)
        assertEquals("10", summary["maxRecentEntries"]!!.jsonPrimitive.content)
        assertEquals("true", summary["redactionApplied"]!!.jsonPrimitive.content)
        assertEquals(3, parsed["entries"]!!.jsonArray.size)
    }

    @Test
    fun exportToFileWritesTimestampedRedactedJsonUnderCacheExportDirectory() {
        val folder = temporary.newFolder()
        var now = 1_700_000_123_456L
        val log = IllustrationAuditLog(File(folder, "sessions-audit.jsonl"), clock = { now })
        repeat(5) { index ->
            now += 1
            assertTrue(log.record("overwriteStore", "target-$index", "test", index))
        }
        val exporter = IllustrationDiagnosticExporter(log, clock = { now })
        val cacheDir = File(folder, "cache")

        val file = exporter.exportToFile(cacheDir, limit = 3)

        assertEquals("moread-illustration-diag-$now.json", file.name)
        assertEquals(File(File(cacheDir, "export"), file.name), file)
        assertTrue(file.isFile)
        val parsed = Json.parseToJsonElement(file.readText()).jsonObject
        val summary = parsed["summary"]!!.jsonObject
        assertEquals("5", summary["totalRetainedEntries"]!!.jsonPrimitive.content)
        assertEquals("3", summary["exportedEntries"]!!.jsonPrimitive.content)
        assertEquals("3", summary["maxRecentEntries"]!!.jsonPrimitive.content)
        val entries = parsed["entries"]!!.jsonArray
        assertEquals(
            listOf("target-2", "target-3", "target-4"),
            entries.map { it.jsonObject["targetId"]!!.jsonPrimitive.content }
        )
        assertEquals(5, exporter.recentEntryCount())
    }
}