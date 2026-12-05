package com.nuvio.app.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProcessExitReasonPolicyTest {
    // Values of android.app.ApplicationExitInfo.REASON_*.
    private val exitSelf = 1
    private val signaled = 2
    private val lowMemory = 3
    private val crash = 4
    private val crashNative = 5
    private val anr = 6
    private val initializationFailure = 7
    private val excessiveResourceUsage = 9
    private val userRequested = 10
    private val userStopped = 11
    private val other = 13

    // Values of ActivityManager.RunningAppProcessInfo.IMPORTANCE_*.
    private val foreground = 100
    private val foregroundService = 125
    private val cached = 400

    @Test
    fun `maps known reasons to names and falls back for unknown values`() {
        assertEquals("LOW_MEMORY", ProcessExitReasonPolicy.reasonName(lowMemory))
        assertEquals("ANR", ProcessExitReasonPolicy.reasonName(anr))
        assertEquals("CRASH_NATIVE", ProcessExitReasonPolicy.reasonName(crashNative))
        assertEquals("USER_REQUESTED", ProcessExitReasonPolicy.reasonName(userRequested))
        assertEquals("UNKNOWN", ProcessExitReasonPolicy.reasonName(0))
        assertEquals("REASON_99", ProcessExitReasonPolicy.reasonName(99))
    }

    @Test
    fun `only abnormal reasons are reported`() {
        listOf(lowMemory, anr, crash, crashNative, excessiveResourceUsage, signaled, initializationFailure)
            .forEach { assertTrue(ProcessExitReasonPolicy.isAbnormal(it), "reason $it") }
        listOf(0, exitSelf, userRequested, userStopped, other, 99)
            .forEach { assertFalse(ProcessExitReasonPolicy.isAbnormal(it), "reason $it") }
    }

    @Test
    fun `new abnormal exit is sent when diagnostics are enabled`() {
        val decision = ProcessExitReasonPolicy.decide(lowMemory, foreground, 2_000L, 1_000L, diagnosticsEnabled = true)
        assertEquals(ProcessExitDecision("LOW_MEMORY", isNew = true, sendToSentry = true), decision)
    }

    @Test
    fun `memory kills are sent only when the app was on screen or playing`() {
        listOf(lowMemory, signaled).forEach { reason ->
            assertTrue(ProcessExitReasonPolicy.decide(reason, foregroundService, 2_000L, 1_000L, true).sendToSentry)
            val background = ProcessExitReasonPolicy.decide(reason, cached, 2_000L, 1_000L, true)
            assertTrue(background.isNew)
            assertFalse(background.sendToSentry, "a background kill for memory is normal")
        }
        assertTrue(ProcessExitReasonPolicy.decide(crashNative, cached, 2_000L, 1_000L, true).sendToSentry)
    }

    @Test
    fun `nothing is sent when diagnostics are disabled`() {
        val decision = ProcessExitReasonPolicy.decide(crash, foreground, 2_000L, 1_000L, diagnosticsEnabled = false)
        assertTrue(decision.isNew)
        assertFalse(decision.sendToSentry)
    }

    @Test
    fun `normal exits are new but not sent`() {
        val decision = ProcessExitReasonPolicy.decide(userRequested, foreground, 2_000L, 0L, diagnosticsEnabled = true)
        assertTrue(decision.isNew)
        assertFalse(decision.sendToSentry)
    }

    @Test
    fun `already reported exits are neither new nor sent`() {
        listOf(1_000L, 999L).forEach { timestamp ->
            val decision = ProcessExitReasonPolicy.decide(anr, foreground, timestamp, 1_000L, diagnosticsEnabled = true)
            assertFalse(decision.isNew)
            assertFalse(decision.sendToSentry)
        }
    }
}
