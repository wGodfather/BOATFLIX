package com.nuvio.app.core.diagnostics

import co.touchlab.kermit.Severity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopAppLogWriterTest {
    private val home = "C:\\Users\\Alice"

    @Test
    fun a_plain_warning_has_level_tag_and_redacted_message() {
        val line = formatAppLogLine(
            severity = Severity.Warn,
            tag = "AddonRepository",
            message = "fetch failed for https://user:pw@addon.example.com/secret/manifest.json?token=abc from 192.168.1.20",
            throwable = null,
            homeDir = home,
        )
        assertEquals("WARN AddonRepository: fetch failed for https://addon.example.com from <ip>", line)
    }

    @Test
    fun a_throwable_keeps_class_redacted_message_a_few_frames_and_the_root_cause() {
        val root = IllegalStateException("cannot open C:\\Users\\Alice\\AppData\\Roaming\\BOATFLIX\\x.db")
        val error = RuntimeException("magnet:?xt=urn:btih:ABCDEF0123456789ABCDEF0123456789ABCDEF01&dn=Movie", root)
        error.stackTrace = Array(12) { index ->
            StackTraceElement("com.nuvio.app.Sample", "step$index", "Sample.kt", index + 1)
        }

        val line = formatAppLogLine(Severity.Error, "Player", "playback failed", error, home)
        val parts = line.split(" | ")

        assertEquals("ERROR Player: playback failed", parts[0])
        assertEquals("java.lang.RuntimeException: magnet:abcdef01…", parts[1])
        assertEquals(5, parts.count { it.startsWith("at ") })
        assertTrue(parts.any { it == "at com.nuvio.app.Sample.step4(Sample.kt:5)" })
        assertFalse(line.contains("step5"))
        assertEquals(
            "caused by java.lang.IllegalStateException: cannot open ~\\AppData\\Roaming\\BOATFLIX\\x.db",
            parts.last(),
        )
        assertFalse(line.contains("Alice"))
        assertFalse(line.contains("Movie"))
    }

    @Test
    fun a_blank_tag_and_a_very_long_message_stay_on_one_bounded_line() {
        val line = formatAppLogLine(Severity.Assert, "", "x".repeat(10_000), null, null)
        assertTrue(line.startsWith("ASSERT -: x"))
        assertEquals(4000, line.length)
    }

    @Test
    fun only_warn_and_above_are_written() {
        val lines = mutableListOf<String>()
        val writer = DesktopAppLogWriter(homeDir = home, sink = { lines += it })

        assertFalse(writer.isLoggable("Tag", Severity.Info))
        assertTrue(writer.isLoggable("Tag", Severity.Warn))
        writer.log(Severity.Debug, "debug", "Tag", null)
        writer.log(Severity.Info, "info", "Tag", null)
        writer.log(Severity.Warn, "warn", "Tag", null)
        writer.log(Severity.Error, "error", "Tag", null)

        assertEquals(listOf("WARN Tag: warn", "ERROR Tag: error"), lines)
    }

    @Test
    fun a_failing_sink_never_throws_and_logging_from_the_sink_does_not_recurse() {
        val throwing = DesktopAppLogWriter(homeDir = null, sink = { error("disk full") })
        throwing.log(Severity.Error, "first", "Tag", null)

        val lines = mutableListOf<String>()
        lateinit var writer: DesktopAppLogWriter
        writer = DesktopAppLogWriter(
            homeDir = null,
            sink = { line ->
                lines += line
                writer.log(Severity.Error, "from inside the sink", "Tag", null)
            },
        )
        writer.log(Severity.Warn, "outer", "Tag", null)
        writer.log(Severity.Warn, "next", "Tag", null)

        assertEquals(listOf("WARN Tag: outer", "WARN Tag: next"), lines)
    }
}
