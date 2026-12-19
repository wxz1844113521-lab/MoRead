package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.core.illustrationv2.IllustrationAuditLog
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationDiagnosticCardTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun render(log: IllustrationAuditLog, cacheDir: File) {
        compose.setContent {
            MaterialTheme { Surface { IllustrationDiagnosticCard(auditLog = log, cacheDir = cacheDir) } }
        }
    }

    @Test fun exportActionIsDowngradedToSecondaryWeightAndStillExports() {
        val source = File("src/main/java/com/mozhi/reader/feature/illustrationv2/center/IllustrationDiagnosticCard.kt")
            .readText()
        assertTrue("导出按钮应使用次级按钮样式", source.contains("FilledTonalButton("))
        assertFalse("不应再使用实心主按钮 Button(", Regex("""(?m)^\s*Button\(""").containsMatchIn(source))

        val log = IllustrationAuditLog(File(temporary.root, "audit.jsonl"))
        val cache = temporary.newFolder("cache")
        render(log, cache)

        compose.onNodeWithTag("resilience-diag-export").assertIsDisplayed().performClick()
        compose.onNodeWithTag("resilience-diag-clear").assertIsDisplayed()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("resilience-diag-export-path").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("resilience-diag-export-path").assertIsDisplayed()
    }

    @Test fun clearActionStillRequiresConfirmationAndClearsEntries() {
        val log = IllustrationAuditLog(File(temporary.root, "audit.jsonl"))
        repeat(2) { index ->
            log.record(IllustrationAuditLog.ACTION_DELETE_SESSION, "session-$index", "test", 0)
        }
        render(log, temporary.newFolder("cache"))

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("resilience-diag-count").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(context.getString(R.string.resilience_diag_entry_count, 2)).assertIsDisplayed()
        compose.onNodeWithTag("resilience-diag-clear").performClick()
        compose.onNodeWithText(context.getString(R.string.resilience_diag_clear_confirm_title)).assertIsDisplayed()
        compose.onNodeWithTag("resilience-diag-clear-cancel").performClick()
        compose.onNodeWithTag("resilience-diag-clear-confirm").assertDoesNotExist()

        compose.onNodeWithTag("resilience-diag-clear").performClick()
        compose.onNodeWithTag("resilience-diag-clear-confirm").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("resilience-diag-notice").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("resilience-diag-count").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("resilience-diag-count").assertIsDisplayed()
    }
}