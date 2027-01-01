package com.nuvio.app.core.diagnostics

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h1200dp-mdpi")
class DiagnosticsClearLogsTest {
    @get:Rule val compose = createComposeRule()

    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun bothLogGenerationsAreDeletedAndNothingElse() {
        val directory = File(temporary.root, "logs")
        val log = DiagnosticsFileLog(directory, maxBytes = 60)
        log.appendNow { "older generation" }
        log.appendNow { "a line long enough to start a new file" }
        val other = File(directory, "keep.txt").apply { writeText("keep") }
        assertEquals(directory.listFiles()!!.filter { it != other }.sumOf { it.length() }, log.sizeBytes())
        assertTrue(File(directory, "app.log.1").isFile)

        assertTrue(log.clear())

        assertEquals(listOf("keep.txt"), directory.list()!!.toList())
        assertEquals(0L, log.sizeBytes())
        log.appendNow { "next" }
        assertTrue(File(directory, "app.log").readText().endsWith(" next\n"))
    }

    @Test
    fun theRowAsksBeforeItDeletes() {
        val exporter = FakeExporter()
        compose.setContent {
            NuvioTheme {
                Column { DiagnosticsClearLogsRow(exporter = exporter, isTablet = false) }
            }
        }
        compose.onNodeWithText("2.0 KB", substring = true).assertIsDisplayed()

        compose.onNodeWithText("Delete logs").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, exporter.cleared) }

        compose.onNodeWithText("Delete logs").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil { exporter.cleared == 1 }
        compose.waitUntil { exporter.sizeReads == 2 }
    }

    private class FakeExporter : DiagnosticsExporter {
        var cleared = 0
        var sizeReads = 0

        override fun chooseTarget(dialogTitle: String): String? = null
        override suspend fun export(target: String): String = target
        override suspend fun logSizeBytes(): Long {
            sizeReads++
            return if (cleared == 0) 2048L else 0L
        }

        override suspend fun clearLogs(): Boolean {
            cleared++
            return true
        }
    }
}
