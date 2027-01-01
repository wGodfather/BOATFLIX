package com.nuvio.app.core.diagnostics

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopLogClearTest {
    @Test
    fun only_log_files_are_counted_and_deleted() {
        val directory = Files.createTempDirectory("diagnostics-clear").toFile()
        try {
            val logs = File(directory, "logs").apply { mkdirs() }
            File(logs, "app.log").writeText("12345")
            File(logs, "source-verification.log.1").writeText("1234567")
            val kept = listOf(
                File(logs, "notes.txt"),
                File(logs, "app.log.zip"),
                File(logs, "nested/inner.log"),
                File(directory, "nuvio_library.properties"),
                File(directory, "outside.log"),
            )
            kept.forEach { file ->
                file.parentFile.mkdirs()
                file.writeText("keep")
            }

            assertEquals(12L, DesktopDiagnosticsLog.sizeBytes(logs))
            assertTrue(DesktopDiagnosticsLog.clear(logs))

            assertEquals(0L, DesktopDiagnosticsLog.sizeBytes(logs))
            assertEquals(setOf("notes.txt", "app.log.zip", "nested"), logs.list()!!.toSet())
            kept.forEach { file -> assertEquals("keep", file.readText(), file.name) }

            DesktopDiagnosticsLog.append(logs, "app.log", "next")
            assertEquals(listOf("next"), File(logs, "app.log").readLines().map { it.substringAfter(' ') })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun a_missing_folder_has_no_logs() {
        val missing = File(Files.createTempDirectory("diagnostics-clear-missing").toFile(), "logs")
        try {
            assertEquals(0L, DesktopDiagnosticsLog.sizeBytes(missing))
            assertTrue(DesktopDiagnosticsLog.clear(missing))
        } finally {
            missing.parentFile.deleteRecursively()
        }
    }
}
