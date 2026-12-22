package com.nuvio.app.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DesktopCrashLogHandlerTest {
    @Test
    fun the_crash_line_is_written_before_the_previous_handler_runs() {
        val events = mutableListOf<String>()
        val crash = IllegalStateException("open C:\\Users\\Alice\\x.db", RuntimeException("root"))
        var passedOn: Throwable? = null
        val handler = DesktopCrashLogHandler(
            previous = { _, error ->
                events += "previous"
                passedOn = error
            },
            homeDir = "C:\\Users\\Alice",
            sink = { events += it },
        )

        handler.uncaughtException(Thread({}, "worker"), crash)

        assertEquals(2, events.size)
        assertTrue(events[0].startsWith("CRASH thread=worker: java.lang.IllegalStateException: open ~\\x.db | at "))
        assertTrue(events[0].contains(" | Caused by: java.lang.RuntimeException: root"))
        assertFalse(events[0].contains("Alice"))
        assertEquals("previous", events[1])
        assertSame(crash, passedOn)
    }

    @Test
    fun a_failing_log_does_not_keep_the_previous_handler_from_running() {
        var called = false
        DesktopCrashLogHandler(previous = { _, _ -> called = true }, sink = { error("disk full") })
            .uncaughtException(Thread.currentThread(), RuntimeException("crash"))
        assertTrue(called)
    }

    @Test
    fun a_deep_stack_keeps_its_top_frames_and_its_cause() {
        fun frames(prefix: String) =
            Array(200) { index -> StackTraceElement("com.nuvio.app.Sample", "$prefix$index", "Sample.kt", index + 1) }
        val cause = IllegalArgumentException("root").apply { stackTrace = frames("inner") }
        val text = throwableLogText(RuntimeException("top", cause).apply { stackTrace = frames("outer") }, maxFrames = 3)

        assertTrue(text.contains("outer2("))
        assertFalse(text.contains("outer3("))
        assertTrue(text.contains("Caused by: java.lang.IllegalArgumentException: root | at com.nuvio.app.Sample.inner0("))
        assertFalse(text.contains("inner3("))
    }
}
