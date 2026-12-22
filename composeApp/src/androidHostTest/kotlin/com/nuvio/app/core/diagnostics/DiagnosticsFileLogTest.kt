package com.nuvio.app.core.diagnostics

import co.touchlab.kermit.Severity
import java.io.File
import java.util.zip.ZipFile
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DiagnosticsFileLogTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun `the log never holds more than two files of the maximum size`() {
        val directory = File(temporary.root, "logs")
        val log = DiagnosticsFileLog(directory, maxBytes = 300)

        repeat(100) { index -> log.appendNow { "line $index" } }

        assertEquals(setOf("app.log", "app.log.1"), directory.list()!!.toSet())
        directory.listFiles()!!.forEach { file -> assertTrue(file.length() <= 300, "${file.name}: ${file.length()}") }
        assertTrue(File(directory, "app.log").readLines().last().endsWith(" line 99"))
        assertFalse(directory.listFiles()!!.any { file -> file.readLines().any { it.endsWith(" line 0") } })
    }

    @Test
    fun `logging never throws`() {
        // A file where the directory should be: nothing can be written.
        val log = DiagnosticsFileLog(File(temporary.newFile("blocked"), "logs"))
        log.append { error("cannot build the line") }
        log.append { "line" }
        log.appendNow { "line" }
    }

    @Test
    fun `a crash is on disk with the lines before it when the previous handler runs`() {
        val directory = File(temporary.root, "logs")
        val log = DiagnosticsFileLog(directory)
        val crash = IllegalStateException("boom", RuntimeException("https://user:pw@example.com/x?token=abc"))
        var linesSeen = emptyList<String>()
        var passedOn: Throwable? = null
        val handler = AndroidCrashLogHandler(log) { _, error ->
            linesSeen = File(directory, "app.log").readLines()
            passedOn = error
        }

        log.append { "last playback line" }
        handler.uncaughtException(Thread({}, "player"), crash)

        assertSame(crash, passedOn)
        assertTrue(linesSeen.any { it.endsWith(" last playback line") })
        val line = linesSeen.single { it.contains(" CRASH ") }
        assertTrue(line.contains("CRASH thread=player: java.lang.IllegalStateException: boom | at "))
        assertTrue(line.contains("Caused by: java.lang.RuntimeException: https://example.com | "))
    }

    @Test
    fun `the archive holds the device info and both log generations`() {
        val log = DiagnosticsFileLog(File(temporary.root, "logs"), maxBytes = 60)
        log.appendNow { "older generation" }
        log.append { formatAndroidLogLine(Severity.Warn, "NuvioPlayerDiag", "no picture from ExoPlayer", null) }

        val zip = writeAndroidDiagnosticsZip(
            directory = File(temporary.root, "cache/diagnostics"),
            fileName = "boatflix-diagnostics.zip",
            info = listOf("app.version" to "1.0(1)", "device" to "Test Tablet"),
            log = log,
        )

        val contents = ZipFile(zip).use { file ->
            file.entries().toList().associate { it.name to file.getInputStream(it).readBytes().toString(Charsets.UTF_8) }
        }
        assertEquals(setOf("info.txt", "logs/app.log", "logs/app.log.1"), contents.keys)
        assertEquals("app.version: 1.0(1)\ndevice: Test Tablet\n", contents.getValue("info.txt"))
        assertTrue(contents.getValue("logs/app.log.1").endsWith(" older generation\n"))
        assertTrue(contents.getValue("logs/app.log").endsWith(" WARN NuvioPlayerDiag: no picture from ExoPlayer\n"))
    }

    @Test
    fun `an unused log still gives an archive with the device info`() {
        val zip = writeAndroidDiagnosticsZip(
            directory = temporary.newFolder("cache"),
            fileName = "empty.zip",
            info = listOf("device" to "Test Tablet"),
            log = DiagnosticsFileLog(File(temporary.root, "no-logs")),
        )
        assertEquals(listOf("info.txt"), ZipFile(zip).use { file -> file.entries().toList().map { it.name } })
    }
}
