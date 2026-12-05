package com.nuvio.app.core.diagnostics

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopDiagnosticsLogTest {
    @Test
    fun a_full_log_is_kept_as_one_previous_generation() {
        val directory = Files.createTempDirectory("diagnostics-log-rotation").toFile()
        try {
            val logs = File(directory, "logs")
            DesktopDiagnosticsLog.append(logs, "torrserver.log", "first", maxBytes = 40)
            DesktopDiagnosticsLog.append(logs, "torrserver.log", "second", maxBytes = 40)
            assertFalse(File(logs, "torrserver.log.1").exists())

            DesktopDiagnosticsLog.append(logs, "torrserver.log", "third", maxBytes = 40)
            val previous = File(logs, "torrserver.log.1").readLines()
            assertEquals(listOf("first", "second"), previous.map { it.substringAfter(' ') })
            assertEquals(listOf("third"), File(logs, "torrserver.log").readLines().map { it.substringAfter(' ') })

            DesktopDiagnosticsLog.append(logs, "torrserver.log", "fourth", maxBytes = 40)
            DesktopDiagnosticsLog.append(logs, "torrserver.log", "fifth", maxBytes = 40)
            assertEquals(
                listOf("third", "fourth"),
                File(logs, "torrserver.log.1").readLines().map { it.substringAfter(' ') },
            )
            assertEquals(listOf("fifth"), File(logs, "torrserver.log").readLines().map { it.substringAfter(' ') })
            assertEquals(setOf("torrserver.log", "torrserver.log.1"), logs.list()!!.toSet())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun a_missing_directory_is_created_and_line_breaks_are_flattened() {
        val directory = Files.createTempDirectory("diagnostics-log-new").toFile()
        try {
            val logs = File(directory, "nested/logs")
            DesktopDiagnosticsLog.append(logs, "playback.log", "a\r\nb")
            assertTrue(File(logs, "playback.log").isFile)
            assertEquals(listOf("a  b"), File(logs, "playback.log").readLines().map { it.substringAfter(' ') })
        } finally {
            directory.deleteRecursively()
        }
    }
}
